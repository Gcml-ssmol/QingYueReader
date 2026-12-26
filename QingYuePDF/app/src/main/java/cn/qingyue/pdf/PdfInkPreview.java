package cn.qingyue.pdf;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** Transient display state for one freehand stroke, kept separate from PDF page history. */
final class PdfInkPreview {
    private final View view;
    private final InkPrediction prediction;
    private final float[] tail=new float[2*InkPrediction.MAX_POINTS];
    private final float slop;
    private final Runnable hold=this::correct;
    private boolean predict=true,shapes=true;
    private int count,color;
    private float width,holdX,holdY,scale,height;
    private InkStrokeRenderer.Live active;
    private InkPage.Stroke corrected;

    PdfInkPreview(View view){
        this.view=view;
        slop=5*view.getResources().getDisplayMetrics().density;
        prediction=new InkPrediction(view,()->{
            if(count>0){count=0;view.invalidate();}
        });
    }
    void configure(boolean predictive,boolean automatic){
        predict=predictive;
        shapes=automatic;
        if(!predict){prediction.reset();count=0;}
        if(!shapes)view.removeCallbacks(hold);
    }
    void begin(MotionEvent event,int index,InkStrokeRenderer.Live draft,int color,float width,
               float pageWidth,float pageHeight){
        reset();
        active=draft;
        this.color=color;
        this.width=width;
        scale=pageWidth;
        height=pageHeight;
        if(predict)prediction.begin(event,index);
        arm(event.getX(index),event.getY(index));
    }
    private void arm(float x,float y){
        if(!shapes)return;
        holdX=x;holdY=y;
        view.removeCallbacks(hold);
        view.postDelayed(hold,ShapeSnap.HOLD_MS);
    }
    void move(MotionEvent event,int index,boolean ending,float left,float top,float pageWidth){
        if(active==null||!(pageWidth>0))return;
        count=0;
        scale=pageWidth;
        float x=event.getX(index),y=event.getY(index);
        if(!NoteDocument.finite(x)||!NoteDocument.finite(y))return;
        if(corrected!=null){
            if(corrected.kind==InkPage.KIND_LINE){
                float x0=corrected.points[0],y0=corrected.points[1];
                float x1=Math.max(0,Math.min(1,(x-left)/scale));
                float y1=Math.max(0,Math.min(height,(y-top)/scale));
                if(Math.hypot(x1-x0,y1-y0)*scale>=2)
                    corrected=InkPage.shape(InkPage.KIND_LINE,color,width,x0,y0,x1,y1);
            }
            return;
        }
        if(ending||event.getActionMasked()!=MotionEvent.ACTION_MOVE)return;
        if(shapes&&Math.hypot(x-holdX,y-holdY)>slop)arm(x,y);
        if(!predict)return;
        prediction.record(event,index);
        count=prediction.predict(tail);
        for(int i=0;i<count*2;i+=2){
            tail[i]=Math.max(0,Math.min(1,(tail[i]-left)/scale));
            tail[i+1]=Math.max(0,Math.min(height,(tail[i+1]-top)/scale));
        }
    }
    private void correct(){
        if(!shapes||active==null||corrected!=null||active.size()<8||active.size()>ShapeSnap.MAX_SAMPLES||!(scale>0))return;
        double[] points=new double[active.size()*2];
        for(int i=0;i<active.size();i++){
            points[2*i]=active.x(i);points[2*i+1]=active.y(i);
        }
        ShapeSnap.Result shape=ShapeSnap.recognise(points,active.size(),1d/scale);
        if(shape==null)return;
        double[] p=shape.points;
        int kind=shape.type==ShapeSnap.LINE?InkPage.KIND_LINE:InkPage.KIND_ELLIPSE;
        corrected=InkPage.shape(kind,color,width,(float)p[0],(float)Math.max(0,Math.min(height,p[1])),
                (float)p[2],(float)Math.max(0,Math.min(height,p[3])));
        count=0;
        prediction.reset();
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        view.invalidate();
    }
    InkPage.Stroke shape(){return corrected;}
    void draw(InkStrokeRenderer.Live draft,android.graphics.Canvas canvas,android.graphics.Paint paint,
              int displayColor,float size){
        draft.draw(canvas,paint,displayColor,size,tail,count);
    }
    void reset(){
        if(active==null)return;
        view.removeCallbacks(hold);
        prediction.reset();
        active=null;
        corrected=null;
        count=0;
    }
}
