package cn.qingyue.pdf;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;

/** The same native pen controls dock on a tablet and open in a sheet in compact windows. */
final class StudioInspector {
    interface Ink {
        void use(String kind);
        void color(int color);
        void width(int progress);
        void options(View anchor);
    }
    static final String[] NIBS = {"pen","ballpoint","pencil","marker"};
    static final String[] LABELS = {"钢笔","圆珠笔","铅笔","荧光笔"};
    private static final int[] COLORS = {0xff292c2b,0xff377d99,0xffbd6159,0xffd1aa3f};
    private final Activity activity;
    private final Ink ink;
    private final LinearLayout host;
    private final ScrollView pane;
    private final boolean dock;
    private final IconButton[] pens = new IconButton[4];
    private final ArrayList<ColorSwatch> colors = new ArrayList<>();
    private final TextView parameter;
    private final SeekBar range;
    private final Sample sample;
    private final Button detail;
    private Dialog sheet;

    StudioInspector(Activity activity,LinearLayout host,Ink ink) {
        this.activity=activity;this.host=host;this.ink=ink;
        android.content.res.Configuration window=activity.getResources().getConfiguration();
        dock=window.screenWidthDp >= (window.fontScale > 1.3f ? 1040 : 840) && window.screenHeightDp >= 410;
        pane=new ScrollView(activity);pane.setFillViewport(false);pane.setBackgroundColor(AppColors.SURFACE);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12),dp(8),dp(12),dp(16));pane.addView(body);
        LinearLayout head=row();
        head.addView(text("笔具",18,true),new LinearLayout.LayoutParams(0,-2,1));
        IconButton hide=new IconButton(activity,"close","收起笔具");hide.setOnClickListener(v -> hide());
        head.addView(hide,new LinearLayout.LayoutParams(dp(48),dp(48)));body.addView(head);
        body.addView(text("笔型",12,false));
        HorizontalScrollView scroll=new HorizontalScrollView(activity);scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout nibs=row();
        for(int i=0;i<NIBS.length;i++) {
            final String kind=NIBS[i];
            IconButton b=new IconButton(activity,kind,LABELS[i]);
            b.setVisualLabel(LABELS[i]);b.setOnClickListener(v -> ink.use(kind));
            b.setOnLongClickListener(v -> {ink.use(kind);ink.options(v);return true;});
            nibs.addView(b,new LinearLayout.LayoutParams(-2,dp(65)));pens[i]=b;
        }
        scroll.addView(nibs);body.addView(scroll);
        sample=new Sample(activity);sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        body.addView(sample,new LinearLayout.LayoutParams(-1,dp(60)));
        body.addView(text("墨色",12,false));
        HorizontalScrollView colorScroll=new HorizontalScrollView(activity);colorScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout palette=row();
        for(int color : COLORS) {
            ColorSwatch b=new ColorSwatch(activity,color,"选择墨色");
            b.setOnClickListener(v -> ink.color(color));palette.addView(b,new LinearLayout.LayoutParams(dp(48),dp(48)));colors.add(b);
        }
        colorScroll.addView(palette);body.addView(colorScroll);
        parameter=text("",13,true);body.addView(parameter);
        range=new SeekBar(activity);range.setMax(100);range.setContentDescription("调节笔宽");
        range.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
            public void onProgressChanged(SeekBar b,int v,boolean user){if(user)ink.width(v);}
        });
        body.addView(range,new LinearLayout.LayoutParams(-1,dp(48)));
        detail=new Button(activity);detail.setAllCaps(false);detail.setText("笔尖与调色设置");
        detail.setTextSize(13);detail.setTextColor(AppColors.INK);
        GradientDrawable outline=new GradientDrawable();outline.setCornerRadius(dp(6));
        outline.setColor(AppColors.SOFT);outline.setStroke(dp(1),AppColors.BORDER);
        detail.setBackground(outline);detail.setMinimumHeight(dp(48));
        detail.setOnClickListener(v -> ink.options(v));body.addView(detail);
        if(dock) {
            host.addView(pane,new LinearLayout.LayoutParams(dp(window.fontScale > 1.3f ? 266 : 237),-1));
            pane.setVisibility(activity.getSharedPreferences("studio_workspace",0).getBoolean("inspector",true) ? View.VISIBLE : View.GONE);
        }
    }
    void update(String kind,int color,int progress,String display,boolean editing) {
        boolean pen=false;
        for(int i=0;i<pens.length;i++){
            boolean active=NIBS[i].equals(kind);pen|=active;
            pens[i].setActive(editing && active);pens[i].setEnabled(editing);
        }
        for(int i=0;i<colors.size();i++){
            ColorSwatch swatch=colors.get(i);
            swatch.setEnabled(editing && pen);
            swatch.setActive(pen && (color&0xffffff)==(COLORS[i]&0xffffff));
        }
        range.setEnabled(editing && pen);detail.setEnabled(editing && pen);
        String value=pen ? "笔宽　"+display : editing ? "选择笔型调节笔宽" : "只读浏览";
        if(!android.text.TextUtils.equals(parameter.getText(),value))parameter.setText(value);
        if(range.getProgress()!=progress)range.setProgress(progress);
        sample.update(color,progress,kind);
    }
    void toggle() {
        if(dock) {
            if(pane.getVisibility()==View.VISIBLE){hide();return;}
            activity.getSharedPreferences("studio_workspace",0).edit().putBoolean("inspector",true).apply();
            pane.setVisibility(View.VISIBLE);NoteMotion.enter(pane);return;
        }
        if(sheet!=null&&sheet.isShowing()){hide();return;}
        sheet=new Dialog(activity);sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet.setContentView(pane);sheet.setOnDismissListener(d -> {
            if(pane.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)pane.getParent()).removeView(pane);
            sheet=null;
        });
        sheet.show();
        android.graphics.Rect visible=UiMetrics.visibleFrame(host,activity.getWindow().getDecorView());
        Window w=sheet.getWindow();
        if(w!=null){w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(AppColors.SURFACE));
            w.setLayout(Math.min(dp(340),Math.max(1,visible.width()-dp(24))),Math.min(dp(485),Math.max(1,visible.height()-dp(28))));}
        NoteMotion.enter(pane);
    }
    private void hide() {
        if(sheet!=null){sheet.dismiss();return;}
        if(dock){
            activity.getSharedPreferences("studio_workspace",0).edit().putBoolean("inspector",false).apply();
            pane.setVisibility(View.GONE);
        }
    }
    void close(){if(sheet!=null)sheet.dismiss();}
    private LinearLayout row(){LinearLayout r=new LinearLayout(activity);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    private int dp(int v){return UiMetrics.dp(activity,v);}
    private TextView text(String s,int size,boolean bold){
        TextView v=new TextView(activity);v.setText(s);v.setTextSize(size);v.setTextColor(bold ? AppColors.INK : AppColors.MUTED);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);v.setPadding(0,dp(6),0,dp(3));return v;
    }
    private static final class Sample extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path=new Path();
        private int color,progress;
        private String kind="";
        Sample(Activity activity){super(activity);setBackgroundColor(0xfff6f4e9);}
        void update(int value,int width,String nib){
            if(color==value&&progress==width&&kind.equals(nib))return;
            color=value;progress=width;kind=nib;invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            float w=getWidth(),h=getHeight();path.reset();path.moveTo(.09f*w,.65f*h);
            path.cubicTo(.34f*w,-.20f*h,.16f*w,1.44f*h,.52f*w,.29f*h);
            path.cubicTo(.62f*w,-.06f*h,.43f*w,1.04f*h,.66f*w,.61f*h);
            path.quadTo(.87f*w,.19f*h,.92f*w,.43f*h);
            paint.setColor(color);paint.setAlpha("marker".equals(kind)?125:255);paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap("marker".equals(kind)?Paint.Cap.SQUARE:Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(1,h*(.015f+progress*.0009f)*("marker".equals(kind)?2:1)));
            canvas.drawPath(path,paint);
        }
    }
}
