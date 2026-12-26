package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import cn.qingyue.pdf.NotePenPresets.Preset;
import static cn.qingyue.pdf.UiMetrics.dp;

/** A tool on the shelf. A saved ink uses a paper swatch, never a hexadecimal caption. */
final class ToolTile extends LinearLayout {
    static final int NONE=0, ADD=1, MINUS=2, CHECK=3, REMOVE=4;
    final String key;
    final String label;
    final Preset preset;
    private final Glyph picture;
    private final int badge;

    ToolTile(Context c,String id,String caption,Preset pen,int badge,boolean horizontal) {
        super(c);
        key=id;
        label=caption;
        preset=pen;
        this.badge=badge;
        setOrientation(horizontal?HORIZONTAL:VERTICAL);
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        setMinimumHeight(dp(c,48));
        setMinimumWidth(dp(c,48));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        picture=new Glyph(c,id,pen,badge,horizontal);
        int icon=dp(c,horizontal?40:56);
        addView(picture,new LayoutParams(icon,icon));
        TextView captionView=NoteDialogs.label(c,caption,horizontal?14:13,
                badge==CHECK?AppColors.ACCENT_DARK:AppColors.INK);
        captionView.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        captionView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        captionView.setIncludeFontPadding(false);
        captionView.setGravity(Gravity.CENTER);
        captionView.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        if (horizontal) {
            setPadding(dp(c,6),dp(c,6),dp(c,8),dp(c,6));
            addView(captionView,new LayoutParams(-2,-2));
        } else {
            setPadding(dp(c,1),dp(c,1),dp(c,1),dp(c,7));
            addView(captionView,new LayoutParams(-1,-2));
        }
        if(pen!=null){
            TextView size=NoteDialogs.label(c,String.format(Locale.ROOT,"%.1f pt",pen.width),11,AppColors.MUTED);
            size.setGravity(Gravity.CENTER);
            size.setIncludeFontPadding(false);
            size.setPadding(0,dp(c,2),0,0);
            size.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(size,new LayoutParams(-1,-2));
        }
        setContentDescription(pen==null?caption:caption+"，"+pen.title());
        setSelected(badge==CHECK);
    }

    @Override public CharSequence getAccessibilityClassName(){ return "android.widget.Button"; }

    @Override protected void drawableStateChanged(){
        super.drawableStateChanged();
        if(picture!=null) picture.invalidate();
    }

    static String icon(String key){
        switch(key){
            case "image":return "gallery";
            case "browseFiles":return "folder";
            case "lassoActions":return "cutout";
            case "eraserActions":return "whole";
            case "header":return "heading";
            case "pageManager":return "sidebar";
            case "search":return "zoom";
            case "writing":return "inkfeel";
            case "eraseFilter":return "rubber_filter";
            default:return key;
        }
    }

    private static int pigment(String id){
        boolean dark=AppColors.isDark();
        switch(id){
            case "pen": case "pencil": case "stylus": case "read": case "header": return dark?0xffe2dbd1:0xff403933;
            case "image": case "ballpoint": case "select": case "fit": case "search": case "text":
                return dark?0xff99c4ff:0xff2e65ad;
            case "eraser": case "eraserActions": case "eraseFilter": case "trash":
                return dark?0xffffa6ac:0xffb34454;
            case "lasso": case "lassoActions": case "hand": case "paste": case "writing":
                return dark?0xff8fd6c8:0xff11766b;
            case "line": case "circle": case "rectangle": case "arrow": case "width":
                return dark?0xffc2b5fa:0xff7051ad;
            case "marker": case "browseFiles":return dark?0xffffcf76:0xff986309;
            default:return AppColors.ACCENT_DARK;
        }
    }

    private final class Glyph extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable drawable;
        private final int color;
        private final RectF rect=new RectF();
        private final Path mark=new Path();
        private final boolean compact;
        Glyph(Context c,String id,Preset pen,int badge,boolean horizontal) {
            super(c);
            compact=horizontal;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            color=badge==CHECK?AppColors.ACCENT_DARK:pigment(id);
            drawable=LineIcons.get(c,pen==null?icon(id):pen.tool);
            if(drawable!=null)drawable.setTint(pen==null?color:0xff48413c);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            float unit=getWidth()/(compact?40f:56f);
            canvas.scale(unit,unit);
            if(compact)canvas.translate(-8,-8);
            boolean pressed=ToolTile.this.isPressed()||ToolTile.this.isFocused();
            if(!compact){
                rect.set(5,5,51,51);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(preset!=null?0xfffffdf9:badge==MINUS?AppColors.SURFACE:color);
                if(preset==null && badge!=MINUS)paint.setAlpha(AppColors.isDark()?40:23);
                canvas.drawRoundRect(rect,14,14,paint);
                if(pressed || badge==CHECK || preset!=null || badge==MINUS){
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(pressed||badge==CHECK?1.7f:1);
                    paint.setColor(pressed||badge==CHECK?AppColors.ACCENT_DARK:preset!=null?0x24a07b53:0x27b87836);
                    canvas.drawRoundRect(rect,14,14,paint);
                }
            }
            if(pressed)canvas.scale(.92f,.92f,28,28);
            if(drawable!=null) {
                if(preset!=null)drawable.setBounds(18,9,38,29);
                else if(compact)drawable.setBounds(16,16,40,40);
                else drawable.setBounds(15,15,41,41);
                drawable.draw(canvas);
            }
            if(preset!=null)sample(canvas);
            if(badge!=NONE)badge(canvas);
            canvas.restore();
        }

        private void sample(Canvas canvas){
            boolean highlight="marker".equals(preset.tool);
            float thickness=highlight?Math.min(10,4+preset.width*.23f):Math.min(7,1.1f+preset.width*.62f);
            mark.reset();
            if(highlight){
                mark.moveTo(15,39);
                mark.quadTo(25,36,41,37);
            }else{
                mark.moveTo(13,40);
                mark.cubicTo(20,33,23,32,24.5f,37);
                mark.cubicTo(26,43,30,41,34,37);
                mark.quadTo(38.5f,33,43,38);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(highlight?Paint.Cap.SQUARE:Paint.Cap.ROUND);
            // The faint edge keeps white and pale inks visible on the swatch in either theme.
            int ink=preset.color;
            if(Color.red(ink)+Color.green(ink)+Color.blue(ink)>650){
                paint.setColor(0xffb8b1a8);
                paint.setStrokeWidth(thickness+1.7f);
                canvas.drawPath(mark,paint);
            }
            paint.setStrokeWidth(thickness);
            paint.setColor(ink);
            canvas.drawPath(mark,paint);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        private void badge(Canvas canvas) {
            boolean plus=badge==ADD,check=badge==CHECK;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(badge==MINUS?ToolPalette.warm():AppColors.SURFACE);
            canvas.drawCircle(47,9,9,paint);
            paint.setColor(plus?AppColors.SOFT:badge==REMOVE?0xffba3c39:AppColors.ACCENT);
            canvas.drawCircle(47,9,7.4f,paint);
            paint.setColor(plus?AppColors.MUTED:badge==REMOVE?Color.WHITE:AppColors.ON_ACCENT);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            if(check){
                mark.reset();mark.moveTo(43.7f,9);mark.lineTo(46,11.3f);mark.lineTo(50.1f,6.8f);
                canvas.drawPath(mark,paint);
            }else{
                canvas.drawLine(43.8f,9,50.2f,9,paint);
                if(plus)canvas.drawLine(47,5.8f,47,12.2f,paint);
            }
        }
    }
}
