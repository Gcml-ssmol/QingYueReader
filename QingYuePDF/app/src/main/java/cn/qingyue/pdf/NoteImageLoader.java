package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.LruCache;
import java.io.File;
import java.io.IOException;

/** Shared bounded decoding for the canvas and page previews. Call decode on a worker. */
final class NoteImageLoader {
    private NoteImageLoader(){}

    static Bitmap decode(Context app,String noteId,String name,int edge){
        try{
            return decode(new File(NoteStore.imagesDirectory(app,noteId),name),edge);
        }catch(IOException|RuntimeException|OutOfMemoryError unavailable){return null;}
    }
    static Bitmap decode(File image,int edge){
        try{
            String path=image.getAbsolutePath();
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(path,options);
            if(options.outWidth<=0||options.outHeight<=0)return null;
            int dimension=Math.max(options.outWidth,options.outHeight);
            if(edge<=0||dimension>65536)return null;
            options.inJustDecodeBounds=false;
            options.inPreferredConfig=Bitmap.Config.ARGB_8888;
            options.inSampleSize=sample(dimension,edge,Runtime.getRuntime().maxMemory());
            try{return downscale(BitmapFactory.decodeFile(path,options),edge);}
            catch(OutOfMemoryError first){
                // Retry at a lower resolution without allocating any intermediate bitmap.
                options.inSampleSize=sample(dimension,Math.max(1,edge/2),0);
                return BitmapFactory.decodeFile(path,options);
            }
        }catch(RuntimeException|OutOfMemoryError unavailable){return null;}
    }

    // Subsampling a whole screenshot straight to a thumbnail can make one-pixel strokes
    // disappear. Filter intermediate pixels but cap the scratch image at 1 megapixel.
    static int sample(int dimension,int edge,long heap){
        if(edge<=0||dimension<=0||dimension>65536)throw new IllegalArgumentException("图片尺寸无效");
        int limit=heap>=96L*1024*1024?1024:heap>=48L*1024*1024?512:0;
        int initial=Math.max(edge,Math.min(limit,edge*4));
        int step=1;
        while(dimension>initial*(long)step)step*=2;
        return step;
    }

    static Bitmap downscale(Bitmap source,int edge){
        if(source==null)return null;
        if(edge<=0)throw new IllegalArgumentException("图片尺寸无效");
        Bitmap current=source;
        try{
            int w=source.getWidth(),h=source.getHeight(),extent=Math.max(w,h);
            int original=extent;
            while(extent>edge){
                extent=Math.max(edge,(extent+1)/2);
                int width=Math.max(1,Math.round(w*(extent/(float)original)));
                int height=Math.max(1,Math.round(h*(extent/(float)original)));
                Bitmap next=Bitmap.createScaledBitmap(current,width,height,true);
                if(next!=current)current.recycle();
                current=next;
            }
            Bitmap ready=current;current=null;return ready;
        }finally{if(current!=null)current.recycle();}
    }

    /** Avoid an I/O loop for a missing file. Opening a fresh note creates a fresh retry policy. */
    static final class Failures {
        private final LruCache<String,Long> until=new LruCache<>(128);
        void record(String key){until.put(key,SystemClock.uptimeMillis()+5000);}
        boolean blocked(String key){
            Long time=until.get(key);
            return time!=null&&time>SystemClock.uptimeMillis();
        }
    }
}
