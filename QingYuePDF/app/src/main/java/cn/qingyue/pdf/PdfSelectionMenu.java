package cn.qingyue.pdf;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import cn.qingyue.pdf.PdfSelectionLayout.Unit;

/** An in-canvas floating strip. It never changes the size of the PDF viewport. */
final class PdfSelectionMenu {
    enum Action { COPY, HIGHLIGHT, EXCERPT }
    private final View view;
    private final TextSelector selector;
    private final float density;
    private LinearLayout card;
    private TextView message;
    private View panel;
    private boolean expanded,previewOpen;
    private int keepX=-1,keepY=-1;

    PdfSelectionMenu(View view,TextSelector selector){
        this.view=view;this.selector=selector;
        density=view.getResources().getDisplayMetrics().density;
    }
    private int dp(float n){return Math.round(n*density);}
    private GradientDrawable surface(int color,int radius,boolean border){
        GradientDrawable d=new GradientDrawable();d.setCornerRadius(dp(radius));d.setColor(color);
        if(border)d.setStroke(Math.max(1,dp(.7f)),AppColors.BORDER);
        return d;
    }
    void hide(){
        if(panel!=null&&panel.getParent() instanceof ViewGroup)((ViewGroup)panel.getParent()).removeView(panel);
        panel=null;
        card=null;message=null;
    }
    void reset(){hide();expanded=false;previewOpen=false;keepX=keepY=-1;}
    void afterExpansion(){
        View prior=panel;reset();
        if(prior!=null&&prior.getLayoutParams() instanceof FrameLayout.LayoutParams){
            FrameLayout.LayoutParams old=(FrameLayout.LayoutParams)prior.getLayoutParams();
            keepX=old.leftMargin;keepY=old.topMargin;
        }
    }
    private boolean begin(){
        hide();
        if(!(view.getParent() instanceof FrameLayout)||view.getWidth()<1||view.getHeight()<1)return false;
        card=new LinearLayout(view.getContext());
        card.setOrientation(LinearLayout.HORIZONTAL);card.setGravity(Gravity.CENTER);
        card.setPadding(dp(5),dp(5),dp(5),dp(5));
        card.setBackground(surface(AppColors.SURFACE,19,true));
        card.setElevation(dp(8));card.setClickable(true);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        return true;
    }
    private TextView label(String title,int sp,int color){
        TextView text=new TextView(view.getContext());
        text.setText(title);text.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
        text.setTextColor(color);text.setGravity(Gravity.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        text.setIncludeFontPadding(false);
        return text;
    }
    private void button(String title,String description,String icon,boolean primary,int width,Runnable click){
        TextView text=label(title,15,primary?AppColors.ON_ACCENT:AppColors.INK);
        text.setContentDescription(description);text.setFocusable(true);
        text.setMaxLines(1);text.setGravity(Gravity.CENTER);
        int ink=primary?AppColors.ON_ACCENT:AppColors.INK;
        Drawable d=icon==null?null:LineIcons.get(view.getContext(),icon);
        if(d!=null){
            d.setTint(ink);d.setBounds(0,0,dp(19),dp(19));
            text.setCompoundDrawables(d,null,null,null);
            text.setCompoundDrawablePadding(title.isEmpty()?0:dp(5));
            int pad=Math.max(0,(width-dp(title.isEmpty()?19:24)-Math.round(text.getPaint().measureText(title)))/2);
            text.setPadding(pad,0,pad,0);
        }
        if(!title.isEmpty()&&text.getPaint().measureText(title)>width-dp(4)){
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX,(width-dp(4))*text.getTextSize()/text.getPaint().measureText(title));
        }
        text.setBackground(new RippleDrawable(ColorStateList.valueOf(primary?0x46ffffff:0x20a84d14),
                surface(primary?AppColors.ACCENT:0x00000000,14,false),surface(0xffffffff,14,false)));
        text.setOnClickListener(v->click.run());
        if(android.os.Build.VERSION.SDK_INT>=26)text.setTooltipText(description);
        card.addView(text,new LinearLayout.LayoutParams(width,dp(48)));
    }
    private void close(){button("","结束选字","close",false,dp(48),selector::cancel);}
    void actions(){
        if(!begin())return;
        int available=view.getWidth()-dp(26);
        boolean withClose=available>=dp(240);
        int w=Math.min(dp(94),Math.max(dp(48),(available-(withClose?dp(48):0))/4));
        boolean icons=w>=dp(78)&&view.getResources().getConfiguration().fontScale<=1.3f;
        if(!icons)w=Math.min(w,dp(72));
        if(selector.typed()){
            button("复制","复制选中文字",icons?"copy":null,true,w,()->selector.act(Action.COPY));
            button("整句","扩选整句",null,false,w,()->selector.expand(Unit.SENTENCE));
            button("整段","扩选整段",null,false,w,()->selector.expand(Unit.PARAGRAPH));
            button("全选","选择整个文本框",null,false,w,()->selector.expand(Unit.PAGE));
        }else if(expanded){
            button("整句","扩选整句",null,true,w,()->selector.expand(Unit.SENTENCE));
            button("整段","扩选整段",null,false,w,()->selector.expand(Unit.PARAGRAPH));
            button("全页","选中所跨整页",null,false,w,()->selector.expand(Unit.PAGE));
            button("返回","返回选字操作",null,false,w,()->{expanded=false;actions();});
        }else{
            button("复制","复制选中文字",icons?"copy":null,true,w,()->selector.act(Action.COPY));
            button("高亮","高亮选中文字",icons?"marker":null,false,w,()->selector.act(Action.HIGHLIGHT));
            button("摘录","摘录到笔记",icons?"book":null,false,w,()->selector.act(Action.EXCERPT));
            button("扩选","按句、段或整页扩选",icons?"expand_text":null,false,w,()->{expanded=true;actions();});
        }
        if(withClose)close();
        place(selector.anchorX(),selector.selectionTop(),selector.selectionBottom());
    }
    void hint(boolean empty,boolean recognized){
        if(!begin())return;
        int available=view.getWidth()-dp(26);
        boolean compact=available<dp(350);
        String help=empty?"本页无文字层":recognized?"已识别，点字选词":compact?"点字或拖选":"轻点选词，拖动选字";
        int w=empty?Math.min(dp(118),Math.max(dp(90),available/2)):dp(56);
        int buttons=dp(48)+w+(!empty&&!recognized?w:0);
        message=label(help,14,AppColors.MUTED);message.setMaxLines(2);
        if(message.getTextSize()>dp(20))message.setTextSize(TypedValue.COMPLEX_UNIT_PX,dp(20));
        message.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(message,new LinearLayout.LayoutParams(Math.max(dp(62),Math.min(dp(154),available-buttons)),dp(48)));
        if(!empty)button("全页","选择本页全部文字",null,true,w,()->selector.expand(Unit.PAGE));
        if(!recognized)button(empty?"识别本页":"识别","在本机识别本页图片中的文字",null,empty,w,selector::recognize);
        close();
        place(view.getWidth()/2f,Float.NaN,Float.NaN);
    }
    void status(String title){
        if(!begin())return;
        message=label(title,14,AppColors.MUTED);message.setMaxLines(2);
        card.addView(message,new LinearLayout.LayoutParams(Math.max(dp(110),Math.min(dp(200),view.getWidth()-dp(76))),dp(48)));
        close();
        place(view.getWidth()/2f,Float.NaN,Float.NaN);
    }
    void progress(int percent){if(message!=null)message.setText("本机识别中  "+percent+"%");}
    private View preview(int width){
        LinearLayout stack=new LinearLayout(view.getContext());
        stack.setClickable(true);
        stack.setOrientation(LinearLayout.VERTICAL);stack.setBackground(surface(AppColors.SURFACE,19,true));
        stack.setElevation(dp(8));
        String raw=selector.result().text;
        boolean scan=selector.scanned();
        int end=Math.min(previewOpen?4096:180,raw.length());
        if(end>0&&Character.isHighSurrogate(raw.charAt(end-1)))end--;
        String sample=raw.substring(0,end)+(end<raw.length()?"…":"");
        TextView text=label(previewOpen?sample:sample.replace('\n',' '),17,AppColors.INK);
        if(text.getTextSize()>dp(25))text.setTextSize(TypedValue.COMPLEX_UNIT_PX,dp(25));
        text.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        int room=width-dp(scan?84:30);
        boolean expandable=previewOpen||raw.length()>end||raw.indexOf('\n')>=0||text.getPaint().measureText(sample)>room;
        LinearLayout row=new LinearLayout(view.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13),dp(5),dp(13),0);row.setMinimumHeight(dp(48));
        if(scan){
            TextView badge=label("OCR",11,AppColors.ACCENT);
            badge.setBackground(surface(AppColors.SOFT,8,false));
            if(badge.getTextSize()>dp(14))badge.setTextSize(TypedValue.COMPLEX_UNIT_PX,dp(14));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(43),dp(26));p.rightMargin=dp(7);
            row.addView(badge,p);
        }
        if(expandable){
            text.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            row.setOnClickListener(v->{previewOpen=!previewOpen;actions();});
            row.setFocusable(true);
            row.setContentDescription((previewOpen?"收起选文预览，":"展开选文预览，")+sample);
        }
        if(previewOpen){
            int height=Math.min(dp(175),view.getHeight()/3);
            ScrollView scroll=new ScrollView(view.getContext());scroll.setFillViewport(false);
            text.setPadding(0,dp(6),0,dp(6));text.setLineSpacing(dp(4),1);
            text.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,room-dp(21)),View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED);
            height=Math.min(height,Math.max(dp(43),text.getMeasuredHeight()));
            scroll.addView(text,new ScrollView.LayoutParams(-1,-2));
            row.addView(scroll,new LinearLayout.LayoutParams(0,height,1));
        }else{
            text.setMaxLines(1);text.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(text,new LinearLayout.LayoutParams(0,dp(43),1));
        }
        if(expandable){
            ImageView arrow=new ImageView(view.getContext());
            Drawable d=LineIcons.get(view.getContext(),"next");
            if(d!=null)d.setTint(AppColors.MUTED);
            arrow.setImageDrawable(d);arrow.setRotation(previewOpen?270:90);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(19),dp(19));p.leftMargin=dp(6);
            row.addView(arrow,p);
        }
        stack.addView(row,new LinearLayout.LayoutParams(-1,-2));
        View divider=new View(view.getContext());divider.setBackgroundColor(AppColors.BORDER);
        LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,Math.max(1,dp(.7f)));
        line.leftMargin=line.rightMargin=dp(12);stack.addView(divider,line);
        card.setElevation(0);card.setBackground(null);
        stack.addView(card,new LinearLayout.LayoutParams(-1,-2));
        return stack;
    }
    private void place(float anchor,float top,float bottom){
        FrameLayout parent=(FrameLayout)view.getParent();
        int margin=dp(8),maxWidth=view.getWidth()-margin*2;
        card.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);
        int w=card.getMeasuredWidth(),h=card.getMeasuredHeight();
        View popup=card;
        if(w>maxWidth){
            HorizontalScrollView scroller=new HorizontalScrollView(view.getContext());
            scroller.setElevation(dp(8));scroller.setBackground(surface(AppColors.SURFACE,19,true));
            card.setElevation(0);scroller.addView(card);popup=scroller;w=Math.max(1,maxWidth);
        }
        if(popup==card&&!Float.isNaN(top)&&selector.needsPreview()&&view.getHeight()>=dp(248)){
            popup=preview(w);
            popup.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED);
            h=popup.getMeasuredHeight();
        }
        int floor=view.getHeight()-margin-h;
        if(AppColors.isClassic()&&floor>dp(112))floor-=dp(60);
        int x=Math.max(margin,Math.min(Math.round(anchor)-w/2,view.getWidth()-w-margin));
        if(keepX>=margin&&keepX+w<=view.getWidth()-margin)x=keepX;
        int y=margin;
        boolean fits=keepY>=margin&&keepY<=floor&&(keepY+h+dp(26)<=top||keepY>=bottom+dp(26));
        if(fits)y=keepY;
        else if(!Float.isNaN(top)){
            int above=Math.round(top)-h-dp(26),below=Math.round(bottom)+dp(26);
            if(above>=margin&&below<=floor){
                float upper=selector.coveredArea(x,above,w,h);
                float lower=selector.coveredArea(x,below,w,h);
                y=lower<upper*.70f?below:above;
            }else if(above>=margin)y=above;
            else if(below<=floor)y=below;
            else y=selector.vacantY(margin,floor,h);
        }
        keepX=keepY=-1;
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(w,h,Gravity.LEFT|Gravity.TOP);
        params.leftMargin=x;params.topMargin=Math.max(margin,Math.min(floor,y));
        panel=popup;parent.addView(popup,params);
        card.setFocusableInTouchMode(true);
        card.setOnKeyListener((v,code,event)->{
            if(event.getAction()!=KeyEvent.ACTION_DOWN||event.getRepeatCount()!=0)return false;
            if(code==KeyEvent.KEYCODE_ESCAPE){selector.cancel();return true;}
            if(selector.result()!=null&&(code==KeyEvent.KEYCODE_COPY||event.isCtrlPressed()&&code==KeyEvent.KEYCODE_C)){
                selector.act(Action.COPY);return true;
            }
            if(event.isCtrlPressed()&&code==KeyEvent.KEYCODE_A){selector.expand(Unit.PAGE);return true;}
            return false;
        });
        card.requestFocus();
    }
}
