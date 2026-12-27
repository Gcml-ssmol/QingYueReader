package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;

/** A virtualized thumbnail rail below the tools. Each attachment owns its render queue. */
final class PdfPageSidebar extends LinearLayout implements AutoCloseable {
    interface Selection { void selected(int page); }
    private final File file;
    private final int pageCount;
    private final Selection selection;
    private final ListView list;
    private final BaseAdapter adapter;
    private PdfThumbnailProvider provider;
    private int currentPage, bindingGeneration;
    private boolean closed;

    PdfPageSidebar(Context context, File file, int pageCount, int currentPage,
                   Selection selection, Runnable navigate, Runnable collapse) {
        super(context); this.file=file; this.pageCount=pageCount; this.currentPage=currentPage; this.selection=selection;
        setOrientation(VERTICAL); setBackgroundColor(AppColors.SURFACE); setPadding(dp(6),0,dp(6),0);
        LinearLayout title=new LinearLayout(context);title.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=text("页面",12);title.addView(label,new LayoutParams(0,dp(44),1));
        IconButton close=new IconButton(context,"close","收起页面栏");close.setOnClickListener(v->collapse.run());title.addView(close,new LayoutParams(dp(44),dp(44)));addView(title);
        TextView index=text("目录 / 书签",12);index.setTextColor(AppColors.ACCENT_DARK);index.setOnClickListener(v->navigate.run());addView(index,new LayoutParams(-1,dp(44)));
        list=new ListView(context);list.setDivider(null);list.setDividerHeight(dp(8));list.setClipToPadding(false);list.setPadding(0,dp(4),0,dp(8));list.setFastScrollEnabled(false);
        adapter=new BaseAdapter(){
            public int getCount(){return pageCount;}public Object getItem(int p){return p;}public long getItemId(int p){return p;}
            public View getView(int page,View recycled,ViewGroup parent){
                LinearLayout card=new LinearLayout(getContext());card.setOrientation(VERTICAL);card.setPadding(dp(5),dp(5),dp(5),dp(3));
                GradientDrawable border=new GradientDrawable();border.setColor(page==PdfPageSidebar.this.currentPage?AppColors.SOFT:AppColors.BACKGROUND);border.setCornerRadius(dp(9));border.setStroke(dp(page==PdfPageSidebar.this.currentPage?2:1),page==PdfPageSidebar.this.currentPage?AppColors.ACCENT:AppColors.BORDER);card.setBackground(border);
                ImageView thumbnail=new ImageView(getContext());thumbnail.setBackgroundColor(Color.WHITE);thumbnail.setScaleType(ImageView.ScaleType.FIT_CENTER);thumbnail.setContentDescription("第 "+(page+1)+" 页缩略图");
                int width=Math.max(72,getWidth()-dp(24));card.addView(thumbnail,new LayoutParams(-1,Math.round(width*1.35f)));
                TextView number=text((page==PdfPageSidebar.this.currentPage?"● ":"")+(page+1)+" / "+pageCount,12);card.addView(number,new LayoutParams(-1,dp(30)));
                card.setContentDescription("第 "+(page+1)+" 页"+(page==PdfPageSidebar.this.currentPage?"，当前页":"，点击跳转"));card.setOnClickListener(v->{if(!closed)selection.selected(page);});
                final int token=bindingGeneration;PdfThumbnailProvider source=provider;
                if(source!=null)source.request(page,width,(ready,bitmap,error)->{if(!closed&&token==bindingGeneration&&provider==source&&bitmap!=null&&!bitmap.isRecycled())thumbnail.setImageBitmap(bitmap);});
                return card;
            }
        };list.setAdapter(adapter);list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScrollStateChanged(AbsListView view,int state){if(state==SCROLL_STATE_IDLE)refreshVisible();}public void onScroll(AbsListView view,int first,int visible,int total){if(provider!=null&&visible>0)provider.cancelOutside(first,first+visible-1);}});
        addView(list,new LayoutParams(-1,0,1));
    }
    void activate(){if(closed||provider!=null)return;bindingGeneration++;provider=new PdfThumbnailProvider(file);adapter.notifyDataSetChanged();list.post(()->{if(!closed&&provider!=null)list.setSelection(currentPage);});}
    void deactivate(){if(provider==null)return;bindingGeneration++;provider.close();provider=null;adapter.notifyDataSetChanged();}
    private void refreshVisible(){if(provider!=null&&!closed)adapter.notifyDataSetChanged();}
    void setCurrentPage(int page){if(closed||page<0||page>=pageCount||currentPage==page)return;currentPage=page;adapter.notifyDataSetChanged();if(provider!=null&&(page<list.getFirstVisiblePosition()||page>list.getLastVisiblePosition()))list.setSelection(page);}
    @Override public void close(){if(closed)return;closed=true;deactivate();list.setAdapter(null);}
    private TextView text(String value,int size){TextView label=new TextView(getContext());label.setText(value);label.setTextSize(size);label.setTextColor(AppColors.INK);label.setGravity(Gravity.CENTER);return label;}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
