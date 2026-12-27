package cn.qingyue.pdf;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static cn.qingyue.pdf.NoteDialogs.*;

/** These settings affect new input only. The dialog also feeds a disposable test surface. */
final class InkOptions {
    private static final String CURVE="ink.curve",STEADY="ink.steady",NIB="ink.nib",PREDICT="ink.predict",
            SNAP="ink.snap",FILTER="ink.eraseFilter",RGB="ink.eraseRgb",RETURN="ink.returnPen";

    private InkOptions(){}
    static String filterTitle(SharedPreferences p){
        int mode=p.getInt(FILTER,0);
        return mode==1?"擦荧光":mode==2?"擦同色":null;
    }
    static boolean returnPen(SharedPreferences pref){return pref.getBoolean(RETURN,false);}
    static boolean pen(String tool){
        return "pen".equals(tool)||"pencil".equals(tool)||"ballpoint".equals(tool)||"marker".equals(tool);
    }
    static void bind(View view){
        SharedPreferences prefs=GesturePreferences.open(view.getContext());
        class Binding implements View.OnAttachStateChangeListener, SharedPreferences.OnSharedPreferenceChangeListener {
            public void onViewAttachedToWindow(View v){prefs.registerOnSharedPreferenceChangeListener(this);apply();}
            public void onViewDetachedFromWindow(View v){prefs.unregisterOnSharedPreferenceChangeListener(this);}
            public void onSharedPreferenceChanged(SharedPreferences p,String key){
                if(key==null||key.startsWith("ink."))apply();
            }
            void apply(){
                int curve=prefs.getInt(CURVE,0),level=prefs.getInt(STEADY,2),filter=prefs.getInt(FILTER,0);
                boolean tip=prefs.getBoolean(NIB,true);
                Integer rgb=filter==2?Integer.valueOf(prefs.getInt(RGB,ToolPreferences.BLACK)):null;
                if(view instanceof NoteCanvasView)
                    ((NoteCanvasView)view).tuneInk(curve,level,tip,prefs.getBoolean(PREDICT,true),
                            prefs.getBoolean(SNAP,true),filter==1,rgb);
                else ((PdfReaderView)view).tuneInk(curve,level,tip,filter==1,rgb);
            }
        }
        Binding observer=new Binding();view.addOnAttachStateChangeListener(observer);
        if(view.isAttachedToWindow())observer.onViewAttachedToWindow(view);else observer.apply();
    }

    private interface Choice {void pick(int index);}
    private static Runnable choices(CardDialog card,String title,String[] labels,String key,int fallback,Choice callback){
        Activity a=card.owner;
        SharedPreferences prefs=GesturePreferences.open(a);
        gap(card.body,12);card.body.addView(label(a,title,14,AppColors.INK));gap(card.body,6);
        boolean wrap=a.getResources().getConfiguration().fontScale>1.35f||a.getResources().getConfiguration().screenWidthDp<350;
        TextView[] values=new TextView[labels.length];
        Runnable refresh=()->{
            int active=prefs.getInt(key,fallback);
            for(int i=0;i<values.length;i++){
                selected(values[i],active==i);
                values[i].setTextColor(active==i?AppColors.ACCENT_DARK:AppColors.INK);
            }
        };
        LinearLayout line=null;
        for(int i=0;i<labels.length;i++){
            if(line==null||wrap&&i==2){
                if(line!=null)gap(card.body,6);
                line=row(a);card.body.addView(line,new LinearLayout.LayoutParams(-1,-2));
            }
            if(line.getChildCount()>0)line.addView(new View(a),new LinearLayout.LayoutParams(dp(a,6),1));
            final int choice=i;
            TextView text=label(a,labels[i],14,AppColors.INK);values[i]=text;
            text.setGravity(Gravity.CENTER);text.setMinHeight(dp(a,48));text.setContentDescription(title+"，"+labels[i]);
            text.setOnClickListener(v->{prefs.edit().putInt(key,choice).apply();refresh.run();callback.pick(choice);});
            line.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        }
        refresh.run();return refresh;
    }
    private static void done(CardDialog card){
        Button button=button(card.owner,"完成",true);button.setOnClickListener(v->card.dismiss());
        gap(card.body,12);card.body.addView(button,new LinearLayout.LayoutParams(-1,-2));card.show();
    }
    static CardDialog writing(Activity a){
        SharedPreferences prefs=GesturePreferences.open(a);
        CardDialog card=new CardDialog(a,452,24);
        header(card,"书写手感","所有笔记与 PDF 共用，已有笔迹保持原样","pen");
        TextView hint=label(a,"",13,AppColors.MUTED);
        String[] tips={"保留原有压感，轻重随落笔力度变化。","轻轻落笔就能写出较粗的笔画。","需要用力才会变粗，方便写小字。","不随按压力度变化，仍保留笔型特征。"};
        choices(card,"压感",new String[]{"标准","轻触","重按","关闭"},CURVE,0,i->hint.setText(tips[i]));
        hint.setText(tips[Math.max(0,Math.min(3,prefs.getInt(CURVE,0)))]);gap(card.body,5);card.body.addView(hint);
        choices(card,"防抖",new String[]{"关闭","轻微","标准","加强"},STEADY,2,i->{});
        LinearLayout title=row(a);
        title.addView(label(a,"试写区 · 退出后清空",13,AppColors.MUTED),new LinearLayout.LayoutParams(0,-2,1));
        TextView clear=label(a,"清空",14,AppColors.ACCENT_DARK);clear.setGravity(Gravity.CENTER);
        title.addView(clear,new LinearLayout.LayoutParams(dp(a,62),dp(a,48)));card.body.addView(title);
        NoteCanvasView sample=NoteCanvasView.scratchpad(a,NoteDocument.create("grid","infinite"),new NoteCanvasView.Host(){
            public void changed(){}
            public void error(String message){Toast.makeText(a,message,Toast.LENGTH_SHORT).show();}
        });
        sample.setContentDescription("临时试写区，支持手写笔或手指");
        sample.setNightPageDisplay(UiDisplayMode.nightPage(a));
        sample.setTool("pen",ToolPreferences.BLACK,3f,false);
        bind(sample);
        sample.setOnTouchListener((v,event)->{
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN)v.getParent().requestDisallowInterceptTouchEvent(true);
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)v.getParent().requestDisallowInterceptTouchEvent(false);
            return false;
        });
        sample.setBackground(shape(a,AppColors.BACKGROUND,12));sample.setClipToOutline(true);
        card.body.addView(sample,new LinearLayout.LayoutParams(-1,dp(a,136)));
        clear.setOnClickListener(v->sample.clearPage());gap(card.body,10);
        toggle(card,"悬停笔尖","支持悬停的设备上预览笔尖大小",prefs.getBoolean(NIB,true),v->prefs.edit().putBoolean(NIB,v).apply());
        gap(card.body,6);
        toggle(card,"笔迹预测","笔记中预览下一小段笔迹，只保存真实采样",prefs.getBoolean(PREDICT,true),v->prefs.edit().putBoolean(PREDICT,v).apply());
        gap(card.body,6);
        toggle(card,"停笔修正图形","笔记中画完线条或圆形，停顿后自动修正",prefs.getBoolean(SNAP,true),v->prefs.edit().putBoolean(SNAP,v).apply());
        done(card);return card;
    }

    static int[] colors(List<NoteDocument.Item> items,List<InkPage.Stroke> pdf){
        LinkedHashSet<Integer> result=new LinkedHashSet<>();
        if(items!=null)for(int i=items.size()-1;i>=0&&result.size()<16;i--){
            NoteDocument.Item item=items.get(i);
            if(item.type!=NoteDocument.IMAGE&&item.type!=NoteDocument.TEXT)result.add(item.color|0xff000000);
        }
        if(pdf!=null)for(int i=pdf.size()-1;i>=0&&result.size()<16;i--)result.add(pdf.get(i).color|0xff000000);
        int[] colors=new int[result.size()];int index=0;for(Integer color:result)colors[index++]=color;
        return colors;
    }
    static CardDialog eraser(Activity a,int[] pageColors){
        SharedPreferences prefs=GesturePreferences.open(a);
        CardDialog card=new CardDialog(a,436,24);
        header(card,"橡皮筛选","局部擦和整笔擦均适用，图片和文字不会被擦掉","eraser");
        LinearLayout colors=column(a);
        TextView hint=label(a,"",13,AppColors.MUTED);
        ArrayList<ColorSwatch> swatches=new ArrayList<>();
        LinkedHashSet<Integer> inks=new LinkedHashSet<>();
        for(int color:pageColors)inks.add(color);
        int[] common={ToolPreferences.BLACK,0xffd43c32,0xff2464d6,0xffffd633,0xff16805b,0xff8e44ad};
        for(int color:common)inks.add(color);
        int first=inks.iterator().next();inks.add(prefs.getInt(RGB,first));
        Runnable refresh=()->{
            int picked=prefs.getInt(RGB,first);
            int mode=prefs.getInt(FILTER,0);
            colors.setVisibility(mode==2?View.VISIBLE:View.GONE);
            int index=0;for(int color:inks)swatches.get(index++).setActive(picked==color);
            hint.setText(mode==0?"可以擦除笔迹、荧光笔与图形。":mode==1?"仅擦除荧光笔，保留其他笔迹和图形。":
                String.format(java.util.Locale.ROOT,"仅擦除 #%06X · 优先显示本页最近用过的颜色",picked&0xffffff));
        };
        choices(card,"擦除对象",new String[]{"全部笔迹","仅荧光笔","指定颜色"},FILTER,0,i->{
            if(i==2&&!prefs.contains(RGB))prefs.edit().putInt(RGB,first).apply();
            refresh.run();
        });
        gap(card.body,9);card.body.addView(hint);card.body.addView(colors);
        int cols=Math.max(3,Math.min(7,(a.getResources().getConfiguration().screenWidthDp-66)/48));
        LinearLayout line=null;
        for(int color:inks){
            if(swatches.size()%cols==0){line=row(a);colors.addView(line);}
            ColorSwatch swatch=new ColorSwatch(a,color,"仅擦除此颜色");
            swatch.setOnClickListener(v->{prefs.edit().putInt(RGB,color).apply();refresh.run();});
            line.addView(swatch);swatches.add(swatch);
        }
        refresh.run();gap(card.body,12);
        toggle(card,"擦完自动切回画笔","成功擦除后切回上一支笔。空白处划过时保持橡皮。",returnPen(prefs),
            v->prefs.edit().putBoolean(RETURN,v).apply());
        done(card);return card;
    }
}
