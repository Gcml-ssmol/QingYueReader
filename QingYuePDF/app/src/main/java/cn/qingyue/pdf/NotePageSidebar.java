package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

/** Visible rows only; page tools never sit above the editor's toolbar. */
final class NotePageSidebar extends LinearLayout {
    interface Actions { void select(int page); void move(int from,int to); void add(); void close(); }
    private final NoteDocument document;
    private final ListView list;
    private final BaseAdapter adapter;
    private final TextView title;
    private final IconButton up,down;
    private int previousPage=-1,previousCount=-1;
    NotePageSidebar(Context context,NoteDocument document,String noteId,Actions actions){
        super(context);this.document=document;setOrientation(VERTICAL);setPadding(dp(6),0,dp(6),0);setBackgroundColor(AppColors.SURFACE);
        LinearLayout heading=new LinearLayout(context);heading.setGravity(Gravity.CENTER_VERTICAL);title=label("页面",12);heading.addView(title,new LayoutParams(0,dp(44),1));IconButton close=new IconButton(context,"close","收起页面栏");close.setOnClickListener(v->actions.close());heading.addView(close,new LayoutParams(dp(44),dp(44)));addView(heading);
        list=new ListView(context);list.setDivider(null);list.setDividerHeight(dp(8));list.setFastScrollEnabled(false);list.setPadding(0,dp(4),0,dp(4));
        adapter=new BaseAdapter(){public int getCount(){return document.pageCount();}public Object getItem(int p){return p;}public long getItemId(int p){return p;}
            public View getView(int page,View recycled,ViewGroup parent){
                LinearLayout card=new LinearLayout(getContext());card.setOrientation(VERTICAL);card.setPadding(dp(5),dp(5),dp(5),dp(3));boolean selected=page==document.currentPage();GradientDrawable border=new GradientDrawable();border.setColor(selected?AppColors.SOFT:AppColors.BACKGROUND);border.setCornerRadius(dp(9));border.setStroke(dp(selected?2:1),selected?AppColors.ACCENT:AppColors.BORDER);card.setBackground(border);
                int width=Math.max(72,getWidth()-dp(24));View preview=new NotePagePreviewView(getContext(),document,noteId,page);card.addView(preview,new LayoutParams(-1,Math.round(width*1.35f)));card.addView(label((selected?"● ":"")+(page+1)+" / "+document.pageCount(),12),new LayoutParams(-1,dp(30)));card.setContentDescription("第 "+(page+1)+" 页"+(selected?"，当前页":"，点击跳转"));card.setOnClickListener(v->actions.select(page));return card;
            }};list.setAdapter(adapter);addView(list,new LayoutParams(-1,0,1));
        LinearLayout ordering=new LinearLayout(context);ordering.setGravity(Gravity.CENTER);up=new IconButton(context,"up","将当前页上移");down=new IconButton(context,"down","将当前页下移");up.setOnClickListener(v->{int page=document.currentPage();if(page>0)actions.move(page,page-1);});down.setOnClickListener(v->{int page=document.currentPage();if(page+1<document.pageCount())actions.move(page,page+1);});ordering.addView(up,new LayoutParams(0,dp(44),1));ordering.addView(down,new LayoutParams(0,dp(44),1));addView(ordering);
        TextView add=label("＋ 新建页",12);add.setTextColor(AppColors.ACCENT_DARK);add.setOnClickListener(v->actions.add());addView(add,new LayoutParams(-1,dp(44)));refresh(true);
    }
    void refresh(boolean force){int page=document.currentPage(),count=document.pageCount();title.setText("页面 · "+count);up.setEnabled(page>0);down.setEnabled(page+1<count);if(force||page!=previousPage||count!=previousCount){adapter.notifyDataSetChanged();if(page!=previousPage&&(page<list.getFirstVisiblePosition()||page>list.getLastVisiblePosition()))list.setSelection(page);previousPage=page;previousCount=count;}else for(int i=0;i<list.getChildCount();i++){View row=list.getChildAt(i);if(row instanceof ViewGroup&&((ViewGroup)row).getChildCount()>0)((ViewGroup)row).getChildAt(0).invalidate();}}
    private TextView label(String value,int size){TextView label=new TextView(getContext());label.setText(value);label.setTextColor(AppColors.INK);label.setTextSize(size);label.setGravity(Gravity.CENTER);return label;}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
