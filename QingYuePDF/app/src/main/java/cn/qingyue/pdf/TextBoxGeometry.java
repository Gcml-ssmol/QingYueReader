package cn.qingyue.pdf;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.StaticLayout;
import java.util.ArrayList;
import cn.qingyue.pdf.PdfTextSearch.Token;
import cn.qingyue.pdf.ReaderDocument.Box;

/** Use the editor's actual wrapping. Retain source offsets so soft wraps are never pasted as newlines. */
final class TextBoxGeometry {
    private TextBoxGeometry(){}
    static PdfSelectionLayout note(int page,NoteDocument.Item item){
        StaticLayout layout=NoteTextLayout.layout(item.text,item.width,item.color,item.right()-item.left());
        float unit=layout.getWidth();
        ArrayList<Token> out=new ArrayList<>();
        for(int line=0;line<layout.getLineCount();line++){
            int from=layout.getLineStart(line),end=layout.getLineVisibleEnd(line);
            if(from>=end)continue;
            float top=layout.getLineTop(line)/unit,bottom=layout.getLineBottom(line)/unit;
            add(out,item.text,from,end,layout.getLineLeft(line),top,bottom,unit,layout.getPaint(),layout);
        }
        return new PdfSelectionLayout(new PdfTextSearch.PageText(page,item.text,out),false,true);
    }
    static PdfSelectionLayout pdf(ReaderDocument.TextBox box){
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        // Measure at a larger scale to avoid integer hinting at PDF page-width units.
        float unit=10000;
        paint.setTextSize(box.size*unit);
        ArrayList<Token> out=new ArrayList<>();
        int start=0,row=0;
        for(String line:box.lines){
            int end=start+line.length();
            float top=box.y+row++*PdfTextBoxes.lineHeight(box);
            if(start<end)add(out,box.text,start,end,box.x*unit,top,top+PdfTextBoxes.lineHeight(box),unit,paint,null);
            start=end;if(start<box.text.length()&&box.text.charAt(start)=='\n')start++;
        }
        return new PdfSelectionLayout(new PdfTextSearch.PageText(box.page,box.text,out),false,true);
    }
    private static void add(ArrayList<Token> tokens,String raw,int from,int end,float x,float top,float bottom,
                            float unit,Paint paint,StaticLayout layout){
        float[] advances=new float[end-from];
        paint.getTextWidths(raw,from,end,advances);
        boolean bidi=layout!=null&&(layout.getParagraphDirection(layout.getLineForOffset(from))<0
                ||java.text.Bidi.requiresBidi(raw.substring(from,end).toCharArray(),0,end-from));
        for(int i=from;i<end;){
            int next=Math.min(end,PdfTextFlow.clusterEnd(raw,i));
            if(bidi)x=layout.getPrimaryHorizontal(i);
            float dx=0;for(int k=i;k<next;k++)dx+=advances[k-from];
            if(bidi&&layout.isRtlCharAt(i))dx=-dx;
            float left=Math.max(0,Math.min(x,x+dx)/unit),right=Math.min(1,Math.max(x,x+dx)/unit);
            int cp=raw.codePointAt(i);
            if(right>left&&!Character.isWhitespace(cp)&&!Character.isSpaceChar(cp)){
                tokens.add(new Token(raw.substring(i,next),new Box(left,top,right,bottom),i,next));
            }
            i=next;x+=dx;
        }
    }
}
