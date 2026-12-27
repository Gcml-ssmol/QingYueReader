package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Shared PDF preview, thumbnail and PNG stroke compositor. Alpha is applied once per stroke. */
public final class InkStrokeRenderer {
    private InkStrokeRenderer() { }
    public static void draw(Canvas canvas,Paint paint,InkPage.Stroke stroke) {
        paint.setColor(stroke.color);paint.setStrokeWidth(stroke.width);
        paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        float[] points=stroke.points;
        final Path path=new Path();
        if(stroke.pressures!=null){
            InkPage.outline(stroke,new InkPage.OutlineSink<RuntimeException>(){
                public void move(float x,float y){path.moveTo(x,y);}
                public void line(float x,float y){path.lineTo(x,y);}
                public void curve(float a,float b,float c,float d,float e,float f){path.cubicTo(a,b,c,d,e,f);}
                public void close(){path.close();}
            });paint.setStyle(Paint.Style.FILL);canvas.drawPath(path,paint);
        }else if(points.length==2){paint.setStyle(Paint.Style.FILL);canvas.drawCircle(points[0],points[1],stroke.width/2,paint);}
        else{paint.setStyle(Paint.Style.STROKE);path.moveTo(points[0],points[1]);for(int i=2;i<points.length;i+=2)path.lineTo(points[i],points[i+1]);canvas.drawPath(path,paint);}
    }
}
