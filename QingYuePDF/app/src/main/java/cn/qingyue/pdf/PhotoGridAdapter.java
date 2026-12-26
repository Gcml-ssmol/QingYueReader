package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import static cn.qingyue.pdf.UiMetrics.dp;

/** Decode only visible thumbnails. A recycled cell cannot display another photo's old result. */
final class PhotoGridAdapter extends BaseAdapter {
    private static final int MIB=1024*1024;
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,10,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    private final ArrayList<PhonePhotos.Entry> items=new ArrayList<>();
    private final LruCache<Long,Bitmap> cache=new LruCache<Long,Bitmap>(
            (int)Math.max(3*MIB,Math.min(14*MIB,Runtime.getRuntime().maxMemory()/24))){
        @Override protected int sizeOf(Long id,Bitmap image){return Math.max(1,image.getAllocationByteCount());}
    };
    private int generation;
    private final int side;

    PhotoGridAdapter(Context context){
        this.context=context.getApplicationContext();
        side=Math.min(384,Math.max(144,dp(context,148)));
        workers.allowCoreThreadTimeOut(true);
    }
    void clear(){
        generation++;
        items.clear();
        workers.getQueue().clear();
        cache.evictAll();
        notifyDataSetChanged();
    }
    void add(PhonePhotos.Page page){items.addAll(page.items);notifyDataSetChanged();}
    void trim(){cache.evictAll();}
    void close(){clear();workers.shutdownNow();main.removeCallbacksAndMessages(null);}
    @Override public int getCount(){return items.size();}
    @Override public PhonePhotos.Entry getItem(int i){return items.get(i);}
    @Override public long getItemId(int i){return items.get(i).id;}
    void recycle(View view){
        if(view instanceof Cell)((Cell)view).clear();
    }
    @Override public View getView(int i,View recycled,ViewGroup parent){
        Cell cell=recycled instanceof Cell?(Cell)recycled:new Cell(parent.getContext());
        PhonePhotos.Entry item=items.get(i);
        if(cell.bound==item)return cell;
        cell.clear();
        cell.bound=item;
        boolean album=item.bucket!=null;
        cell.title.setVisibility(album?View.VISIBLE:View.GONE);
        cell.count.setVisibility(album?View.VISIBLE:View.GONE);
        if(album){
            cell.title.setText(item.name);
            cell.count.setText(item.count+" 张");
        }
        cell.setContentDescription(album?item.name+"，"+item.count+" 张":"插入照片 "+(i+1));
        Bitmap cached=cache.get(item.id);
        if(cached!=null)cell.image.setImageBitmap(cached);
        else if(!workers.isShutdown()){
            cell.load=new Load(item,cell);
            workers.execute(cell.load);
        }
        return cell;
    }
    private final class Load implements Runnable {
        final PhonePhotos.Entry entry;
        final Cell cell;
        final CancellationSignal signal=new CancellationSignal();
        final int ticket=generation;
        Load(PhonePhotos.Entry entry,Cell cell){this.entry=entry;this.cell=cell;}
        @Override public void run(){
            if(signal.isCanceled())return;
            Bitmap decoded=null;
            try{
                decoded=PhonePhotos.thumb(context.getContentResolver(),entry,side,signal);
            }catch(IOException|RuntimeException|OutOfMemoryError ignore){/* The original can still be imported. */}
            if(signal.isCanceled()||workers.isShutdown())return;
            Bitmap bitmap=decoded;
            main.post(()->{
                if(signal.isCanceled() || ticket!=generation || cell.load!=this || cell.bound!=entry)return;
                cell.load=null;
                if(bitmap!=null){cache.put(entry.id,bitmap);cell.image.setImageBitmap(bitmap);}
                else cell.image.setImageDrawable(LineIcons.get(cell.getContext(),"image"));
            });
        }
    }
    private final class Cell extends LinearLayout {
        final ImageView image;
        final TextView title,count;
        PhonePhotos.Entry bound;
        Load load;
        Cell(Context c){
            super(c);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            image=new ImageView(c){
                @Override protected void onMeasure(int w,int h){super.onMeasure(w,w);}
            };
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable box=new GradientDrawable();
            box.setColor(AppColors.SOFT);
            box.setCornerRadius(dp(c,10));
            image.setBackground(box);
            image.setClipToOutline(true);
            addView(image,new LayoutParams(-1,-2));
            title=NoteDialogs.label(c,"",15,AppColors.INK);
            title.setTypeface(null,1);
            title.setSingleLine();
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(0,dp(c,8),0,0);
            title.setGravity(Gravity.CENTER);
            addView(title,new LayoutParams(-1,-2));
            count=NoteDialogs.label(c,"",12,AppColors.MUTED);
            count.setGravity(Gravity.CENTER);
            count.setPadding(0,dp(c,2),0,dp(c,8));
            addView(count,new LayoutParams(-1,-2));
            for(int i=0;i<getChildCount();i++)getChildAt(i).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void clear(){
            if(load!=null){load.signal.cancel();workers.remove(load);load=null;}
            bound=null;
            image.setImageDrawable(null);
        }
    }
}
