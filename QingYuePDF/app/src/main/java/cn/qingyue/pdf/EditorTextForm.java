package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Locale;

/** One compact, scrollable text editor for standalone notes, split notes and PDF boxes. */
final class EditorTextForm extends ScrollView {
    final EditText content,size;
    final LinearLayout fields;
    private final EditText rgb;
    private final int min,max;
    private final int[] colors={0xff36302b,0xffb43532,0xff2464d6,0xff16805b,0xff7a55a3,0xffbd550c,0xffffffff};
    private final View[] swatches=new View[colors.length];
    private int chosen;
    private int d(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    EditorTextForm(Context context,String text,String points,int color,boolean pdf){
        super(context);
        min=pdf?6:8;max=pdf?96:72;
        fields=new LinearLayout(context);fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(d(20),d(8),d(20),d(6));addView(fields);
        content=input("输入文字，可换行");
        content.setMinLines(3);content.setMaxLines(8);content.setGravity(Gravity.TOP|Gravity.START);
        content.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        content.setFilters(new InputFilter[]{new InputFilter.LengthFilter(pdf?8192:16000)});
        content.setText(text);content.setSelection(content.length());
        fields.addView(content,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout row=new LinearLayout(context);
        row.setPadding(0,d(8),0,0);row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(context);
        title.setText("字号");title.setTextColor(AppColors.INK);title.setTextSize(14);title.setTypeface(null,Typeface.BOLD);
        row.addView(title);
        size=input("字号 "+min+"–"+max);
        size.setSingleLine();size.setInputType(InputType.TYPE_CLASS_NUMBER);size.setGravity(Gravity.CENTER);
        size.setText(points);size.setSelectAllOnFocus(true);
        row.addView(step(-1));row.addView(size,new LinearLayout.LayoutParams(d(68),-2));row.addView(step(1));
        TextView unit=new TextView(context);unit.setText("pt");unit.setTextColor(AppColors.MUTED);row.addView(unit);
        fields.addView(row);
        HorizontalScrollView strip=new HorizontalScrollView(context);strip.setHorizontalScrollBarEnabled(false);
        LinearLayout palette=new LinearLayout(context);strip.addView(palette);
        String[] labels={"墨色","红色","蓝色","绿色","紫色","橙色","白色"};
        for(int i=0;i<colors.length;i++){
            final int index=i;
            FrameLayout target=new FrameLayout(context);
            target.setContentDescription(labels[i]);target.setFocusable(true);
            target.setOnClickListener(v->color(colors[index]));
            swatches[i]=new View(context);
            target.addView(swatches[i],new FrameLayout.LayoutParams(d(33),d(33),Gravity.CENTER));
            palette.addView(target,new LinearLayout.LayoutParams(d(48),d(48)));
        }
        fields.addView(strip);
        rgb=input("自定义颜色 #RRGGBB");rgb.setSingleLine();rgb.setSelectAllOnFocus(true);
        rgb.setTextSize(14);rgb.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        rgb.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){
                String hex=s.toString();
                if(hex.matches("#?[a-fA-F0-9]{6}")){chosen=Color.parseColor(hex.startsWith("#")?hex:"#"+hex);render();}
            }
        });
        fields.addView(rgb,new LinearLayout.LayoutParams(-1,-2));color(color);
    }
    private EditText input(String label){
        EditText input=new EditText(getContext());input.setContentDescription(label);input.setHint(label);
        input.setTextSize(16);input.setTextColor(AppColors.INK);input.setHintTextColor(AppColors.MUTED);
        input.setPadding(d(12),d(10),d(12),d(10));input.setMinHeight(d(48));
        GradientDrawable field=new GradientDrawable();field.setCornerRadius(d(12));
        field.setColor(AppColors.BACKGROUND);field.setStroke(d(1),AppColors.BORDER);input.setBackground(field);
        return input;
    }
    private View step(int delta){
        TextView v=new TextView(getContext());v.setText(delta>0?"＋":"−");v.setTextSize(23);v.setTextColor(AppColors.ACCENT_DARK);
        v.setGravity(Gravity.CENTER);v.setMinWidth(d(48));v.setMinHeight(d(48));v.setFocusable(true);
        v.setContentDescription(delta>0?"增大字号":"减小字号");
        v.setOnClickListener(b->size.setText(String.valueOf(Math.min(max,Math.max(min,points()+delta)))));
        return v;
    }
    private void render(){
        for(int i=0;i<colors.length;i++){
            GradientDrawable dot=new GradientDrawable();dot.setShape(GradientDrawable.OVAL);dot.setColor(colors[i]);
            boolean on=chosen==colors[i];
            dot.setStroke(d(on?3:1),on?AppColors.ACCENT:AppColors.BORDER);swatches[i].setBackground(dot);
            ((View)swatches[i].getParent()).setSelected(on);
        }
        GradientDrawable chip=new GradientDrawable();chip.setColor(chosen);chip.setShape(GradientDrawable.OVAL);
        chip.setStroke(d(1),AppColors.BORDER);chip.setBounds(0,0,d(22),d(22));
        rgb.setCompoundDrawables(null,null,chip,null);
    }
    void color(int value){rgb.setText(String.format(Locale.ROOT,"#%06X",value&0xffffff));}
    int color(){return chosen;}
    int points(){
        try{return Math.min(max,Math.max(min,Integer.parseInt(size.getText().toString().trim())));}
        catch(NumberFormatException bad){return 20;}
    }
    boolean valid(){
        if(content.getText().toString().trim().isEmpty()){content.setError("请输入文字");return false;}
        if(!rgb.getText().toString().matches("#?[a-fA-F0-9]{6}")){rgb.setError("请输入六位颜色值，例如 #2464D6");return false;}
        if(size.length()==0||!String.valueOf(points()).equals(size.getText().toString().trim())){
            size.setError("请输入 "+min+"–"+max+" 的整数");return false;
        }
        return true;
    }
}
