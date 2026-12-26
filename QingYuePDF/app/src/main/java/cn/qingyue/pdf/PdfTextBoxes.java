package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Shared layout for editable page text in reader and PNG export. */
final class PdfTextBoxes {
    private PdfTextBoxes(){}
    static float lineHeight(ReaderDocument.TextBox box){return box.size*1.25f;}
    static float estimatedWidth(ReaderDocument.TextBox box){return box.layoutWidth;}
    static ReaderDocument.TextBox move(ReaderDocument.TextBox box,float x,float y,float height){
        float maxX=Math.max(0,1-estimatedWidth(box));
        float maxY=Math.max(0,height-box.layoutHeight);
        return new ReaderDocument.TextBox(box.id,box.page,box.text,box.color,Math.max(0,Math.min(maxX,x)),
                Math.max(0,Math.min(maxY,y)),box.size,box.createdAt);
    }
    static void draw(Canvas canvas,Paint paint,ReaderDocument.TextBox box){
        draw(canvas,paint,box,box.color);
    }
    static void draw(Canvas canvas,Paint paint,ReaderDocument.TextBox box,int displayColor){
        paint.setStyle(Paint.Style.FILL);paint.setColor(displayColor);paint.setTypeface(android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.NORMAL));paint.setTextAlign(Paint.Align.LEFT);paint.setTextSize(box.size);
        int index=0;for(String line:box.lines){canvas.drawText(line,box.x,box.y+box.size+index*lineHeight(box),paint);index++;}
    }
    static boolean hit(ReaderDocument.TextBox box,float x,float y){
        return x>=box.x-.01f&&x<=box.x+estimatedWidth(box)+.02f&&y>=box.y-.01f&&y<=box.y+box.layoutHeight+.015f;
    }
}
