package cn.qingyue.pdf;

import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.util.List;
import cn.qingyue.pdf.ReaderDocument.Box;
import cn.qingyue.pdf.ReaderDocument.Photo;

/** All state here lives on the UI thread. A drag only stages metadata once, at pointer-up. */
final class PdfPhotoLayer {
    final PdfOverlayHistory history=new PdfOverlayHistory();
    private final NoteImageCache images;
    private final View view;
    private final float dp;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF dst=new RectF();
    private Photo selected,preview;
    private int pointer=-1;
    private float downX,downY;
    private boolean resize,left,top,pen;
    boolean directSelect;

    PdfPhotoLayer(View view,File directory){
        this.view=view;
        dp=view.getResources().getDisplayMetrics().density;
        images=NoteImageCache.forFolder(view,directory,false);
    }
    void bind(ReaderDocument document){
        if(history.bind(document))deselect();
    }
    Photo selection(){return selected;}
    boolean selected(){return selected!=null;}
    int page(){return selected==null?-1:selected.page;}
    boolean dragging(){return pointer!=-1;}
    void cancel(){
        pointer=-1;preview=null;view.invalidate();
    }
    boolean deselect(){
        if(selected==null)return false;
        selected=null;cancel();return true;
    }
    boolean insert(Photo photo,InkPage ink){
        if(!history.change(null,photo,ink))return false;
        selected=photo;cancel();return true;
    }
    boolean delete(InkPage ink){
        if(selected==null||!history.change(selected,null,ink))return false;
        return deselect();
    }
    void trim(){images.clear();}
    void beginFrame(){images.begin();}
    void endFrame(){images.end();}
    void draw(Canvas canvas,int page,float x,float y,float w,PdfObjectSelection moving,float dx,float dy){
        List<Photo> list=history.page(page);
        if(list.isEmpty())return;
        for(int index=0;index<list.size();index++){
            Photo item=list.get(index);
            boolean shifted=moving!=null&&moving.photos.get(index);
            Box b=(item==selected&&preview!=null?preview:item).bounds;
            float shiftX=shifted?dx:0,shiftY=shifted?dy:0;
            if(!b.intersects(-x/w-shiftX,-y/w-shiftY,(view.getWidth()-x)/w-shiftX,(view.getHeight()-y)/w-shiftY))continue;
            dst.set(b.left+shiftX,b.top+shiftY,b.right+shiftX,b.bottom+shiftY);
            Bitmap bitmap=images.request(item.file,Math.round(w*Math.max(dst.width(),dst.height())));
            if(bitmap!=null){
                paint.setColor(Color.WHITE);
                canvas.drawBitmap(bitmap,null,dst,paint);
            }else{
                paint.setStyle(Paint.Style.FILL);paint.setColor(0x30a69a88);canvas.drawRect(dst,paint);
                if(images.failed(item.file)){
                    paint.setColor(0xffb34d36);paint.setStrokeWidth(dp*2/w);
                    canvas.drawLine(dst.left,dst.top,dst.right,dst.bottom,paint);
                    canvas.drawLine(dst.right,dst.top,dst.left,dst.bottom,paint);
                }
            }
        }
    }
    void drawHandles(Canvas canvas,int page,float x,float y,float w){
        if(page!=page())return;
        Box b=(preview==null?selected:preview).bounds;
        float l=x+b.left*w,r=x+b.right*w,t=y+b.top*w,bottom=y+b.bottom*w;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3*dp);paint.setColor(Color.WHITE);canvas.drawRect(l,t,r,bottom,paint);
        paint.setStrokeWidth(1.6f*dp);paint.setColor(AppColors.ACCENT_DARK);canvas.drawRect(l,t,r,bottom,paint);
        paint.setStyle(Paint.Style.FILL);
        handle(canvas,l,t);handle(canvas,l,bottom);handle(canvas,r,t);handle(canvas,r,bottom);
    }
    private void handle(Canvas canvas,float x,float y){
        paint.setColor(AppColors.ACCENT_DARK);canvas.drawCircle(x,y,6*dp,paint);
        paint.setColor(Color.WHITE);canvas.drawCircle(x,y,4*dp,paint);
    }
    private Photo hit(int page,float x,float y){
        List<Photo> stack=history.page(page);
        for(int i=stack.size()-1;i>=0;i--){
            Photo p=stack.get(i);
            if(p.bounds.intersects(x,y,x,y))return p;
        }
        return null;
    }
    boolean select(int page,float x,float y){
        Photo item=hit(page,x,y);
        if(item==null)return false;
        selected=item;cancel();return true;
    }
    boolean start(MotionEvent e,int index,int page,float x,float y,float w){
        resize=false;
        if(selected!=null&&selected.page==page){
            Box b=selected.bounds;
            left=x<(b.left+b.right)*.5f;top=y<(b.top+b.bottom)*.5f;
            float dist=(float)Math.hypot(x-(left?b.left:b.right),y-(top?b.top:b.bottom))*w;
            // Preserve a centre drag area even for a stamp or a very thin image.
            float radius=Math.min(22*dp,.31f*Math.max(b.right-b.left,b.bottom-b.top)*w);
            resize=dist<Math.max(5*dp,radius);
        }
        if(!resize){
            Photo hit=hit(page,x,y);
            if(hit==null||(!directSelect&&hit!=selected))return false;
            selected=hit;
        }
        pointer=e.getPointerId(index);pen=InkInput.isPen(e.getToolType(index));
        downX=e.getX(index);downY=e.getY(index);preview=null;
        view.invalidate();return true;
    }
    boolean move(MotionEvent e,float w,float height,InkPage ink){
        int action=e.getActionMasked(),index=e.findPointerIndex(pointer);
        if(!dragging()||index<0||action==MotionEvent.ACTION_CANCEL){
            cancel();return true;
        }
        if(!pen&&action==MotionEvent.ACTION_POINTER_DOWN){cancel();return false;}
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP&&index!=e.getActionIndex())return true;
        float dx=e.getX(index)-downX,dy=e.getY(index)-downY;
        if(preview!=null||Math.hypot(dx,dy)>=dp*2){
            preview=resize?selected.resized(left,top,dx/w,dy/w,28*dp/w,height):selected.moved(dx/w,dy/w,height);
            view.invalidate();
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP){
            if(preview!=null&&!unchanged(selected.bounds,preview.bounds)&&history.change(selected,preview,ink))selected=preview;
            cancel();
        }
        return true;
    }
    private boolean unchanged(Box a,Box b){
        return Math.abs(a.left-b.left)+Math.abs(a.top-b.top)+Math.abs(a.right-b.right)+Math.abs(a.bottom-b.bottom)<.000001f;
    }
}
