package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import cn.qingyue.pdf.PdfSelectionRange.End;

/** Draws in screen coordinates: handles and the precision preview keep a stable physical size. */
final class PdfSelectionDecoration {
    private final TextSelectionSurface surface;
    private final android.view.View view;
    private final Paint tint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.PorterDuffXfermode light=new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DARKEN);
    private final android.graphics.PorterDuffXfermode dark=new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.LIGHTEN);
    private final float density,minimumText;
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint type=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF preview=new RectF();
    private final Paint fade=new Paint();
    private float fadeWidth;
    private End previous;
    private boolean previewingWord;
    private String before,focus,after;
    private float focusWidth,baseline;
    PdfSelectionDecoration(TextSelectionSurface surface){
        this.surface=surface;this.view=surface.view;
        android.util.DisplayMetrics m=view.getResources().getDisplayMetrics();
        density=m.density;
        minimumText=Math.min(dp(26),TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,20,m));
        type.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
    }
    private float dp(float value){return value*density;}
    void reset(){previous=null;before=focus=after=null;}
    private boolean atLeft(End end,boolean start){
        int turn=end.layout.turn;
        if(turn==90||turn==270)return turn==270?start:!start;
        return (start!=end.layout.rtl(end.index))!=(turn==180);
    }
    private boolean atTop(End end,boolean start){
        int turn=end.layout.turn;
        if(turn==0||turn==180)return turn==0?start:!start;
        return (start!=end.layout.rtl(end.index))!=(turn==270);
    }
    private float x(End e,boolean start){
        return surface.left()+(atLeft(e,start)?e.box().left:e.box().right)*surface.width();
    }
    float top(End e){return surface.top(e.page)+e.box().top*surface.width();}
    float bottom(End e){return surface.top(e.page)+e.box().bottom*surface.width();}
    float centerX(End e){return surface.left()+(e.box().left+e.box().right)*surface.width()*.5f;}
    private float knobY(End end,boolean start){
        float y=atTop(end,start)?top(end)-dp(9):bottom(end)+dp(9);
        return Math.min(view.getHeight()-dp(9),Math.max(dp(9),y));
    }
    private float knobX(End e,boolean start){
        float offset=(atLeft(e,start)?-1:1)*dp(5);
        return Math.min(view.getWidth()-dp(9),Math.max(dp(9),x(e,start)+offset));
    }
    private boolean visible(End e,boolean start){
        float x=x(e,start),y=atTop(e,start)?top(e):bottom(e);
        return x>=-dp(2)&&x<=view.getWidth()+dp(2)&&y>=-dp(2)&&y<=view.getHeight()+dp(2);
    }
    private double distance(float x,float y,End end,boolean start){
        return visible(end,start)?Math.hypot(x-knobX(end,start),y-knobY(end,start)):Double.MAX_VALUE;
    }
    int hitHandle(PdfSelectionRange range,float x,float y){
        double first=distance(x,y,range.first,true),last=distance(x,y,range.last,false);
        if(Math.min(first,last)>dp(25))return 0;
        return first<=last?-1:1;
    }
    private void handle(Canvas c,End end,boolean start){
        if(!visible(end,start))return;
        float x=x(end,start),y0=top(end),y1=bottom(end),kx=knobX(end,start),ky=knobY(end,start);
        int accent=surface.night()?0xffffbb72:0xffa9490f;
        brush.setColor(accent);brush.setStrokeWidth(dp(2));brush.setStyle(Paint.Style.STROKE);
        float y=atTop(end,start)?y0:y1;
        if(end.layout.turn%180==0)c.drawLine(x,y0,x,y1,brush);
        else c.drawLine(surface.left()+end.box().left*surface.width(),y,
                surface.left()+end.box().right*surface.width(),y,brush);
        c.drawLine(x,y,kx,ky,brush);
        brush.setStyle(Paint.Style.FILL);brush.setColor(AppColors.SURFACE);
        c.drawCircle(kx,ky,dp(8.1f),brush);brush.setColor(accent);c.drawCircle(kx,ky,dp(6.8f),brush);
    }
    void shade(Canvas canvas,java.util.List<ReaderDocument.Box> boxes,float unit){
        if(boxes.isEmpty())return;
        boolean night=surface.night();
        tint.setColor(night?0x72ffb65e:0x77ffb64d);
        // Keep dark print legible on paper and light print legible at night.
        tint.setXfermode(night?dark:light);
        float radius=dp(2.5f)/unit;
        for(int i=0;i<boxes.size();i++){
            ReaderDocument.Box b=boxes.get(i);
            float pad=Math.min(dp(6)/unit,(b.bottom-b.top)*.14f);
            canvas.drawRoundRect(b.left,b.top-pad,b.right,b.bottom+pad*.36f,radius,radius,tint);
        }
    }
    void draw(Canvas c,PdfSelectionRange range,boolean adjusting,boolean word,float x,float y){
        handle(c,range.first,true);handle(c,range.last,false);
        if(!adjusting)return;
        End end=range.focus;
        if(previous==null){
            // Keep one stable scale for the gesture, including a drag across different fonts.
            float glyphHeight=end.layout.turn%180==0?end.box().bottom-end.box().top:end.box().right-end.box().left;
            float size=Math.max(minimumText,Math.min(dp(34),glyphHeight*surface.width()*1.38f));
            type.setTextSize(size);
            baseline=-(type.ascent()+type.descent())*.5f;
        }
        float size=type.getTextSize();
        float w=Math.min(Math.max(dp(230),size*10.5f),view.getWidth()-dp(16));
        float chip=Math.max(dp(18),(type.descent()-type.ascent())*.5f+dp(3)),h=2*chip+dp(16);
        if(w<dp(48)||view.getHeight()<h+dp(60))return;
        if(previous==null||previous.compareTo(end)!=0||previous.layout!=end.layout||previewingWord!=word){
            previous=end;previewingWord=word;
            PdfSelectionLayout page=end.layout;
            int i=end.index;
            String raw=page.page.text;
            PdfTextSearch.Token active=page.page.tokens.get(i);
            int first=i;
            focus=active.text;
            if(word&&i-range.first.index<=30){
                String part=range.text();
                if(type.measureText(part)<w-dp(32)){first=range.first.index;focus=part;}
            }
            int start=page.page.tokens.get(first).start;
            int left=page.page.tokens.get(Math.max(first-18,page.rowStart(first))).start;
            int right=page.page.tokens.get(Math.min(i+18,page.rowEnd(i))).end;
            before=raw.substring(left,start);after=raw.substring(active.end,right);
            if(page.rtl(i)){String temp=before;before=after;after=temp;}
            focusWidth=Math.max(type.measureText(focus),dp(6));
        }
        float cx=Math.max(dp(8)+w/2,Math.min(view.getWidth()-dp(8)-w/2,x));
        float cy=Math.min(y-dp(76),top(end)-h/2-dp(22));
        if(cy-h/2<dp(6))cy=Math.max(y+dp(76),bottom(end)+h/2+dp(22));
        cy=Math.min(cy,view.getHeight()-h/2-dp(6));
        preview.set(cx-w/2,cy-h/2,cx+w/2,cy+h/2);
        brush.setColor(AppColors.SURFACE);brush.setStyle(Paint.Style.FILL);
        c.drawRoundRect(preview,dp(17),dp(17),brush);
        brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(dp(1.3f));brush.setColor(AppColors.ACCENT);
        c.drawRoundRect(preview,dp(17),dp(17),brush);
        c.save();c.clipRect(preview.left+dp(9),preview.top+dp(3),preview.right-dp(9),preview.bottom-dp(3));
        float a=cx-focusWidth*.5f,b=cx+focusWidth*.5f;
        brush.setStyle(Paint.Style.FILL);brush.setColor(AppColors.ACCENT);
        c.drawRoundRect(a-dp(4),cy-chip,b+dp(4),cy+chip,dp(7),dp(7),brush);
        type.setColor(AppColors.INK);type.setTextAlign(Paint.Align.RIGHT);c.drawText(before,a-dp(6),cy+baseline,type);
        type.setTextAlign(Paint.Align.LEFT);c.drawText(after,b+dp(6),cy+baseline,type);
        type.setColor(AppColors.ON_ACCENT);type.setTextAlign(Paint.Align.CENTER);c.drawText(focus,cx,cy+baseline,type);
        if(w>focusWidth+dp(75)){
            if(w!=fadeWidth){
                int solid=AppColors.SURFACE,clear=solid&0x00ffffff;
                float inset=dp(8)/w,stop=dp(26)/w;
                fade.setShader(new android.graphics.LinearGradient(0,0,w,0,
                        new int[]{solid,clear,clear,solid},new float[]{inset,stop,1-stop,1-inset},
                        android.graphics.Shader.TileMode.CLAMP));
                fadeWidth=w;
            }
            c.translate(preview.left,preview.top);c.drawRect(0,0,w,h,fade);
        }
        c.restore();
    }
}
