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
            String path=new File(NoteStore.imagesDirectory(app,noteId),name).getAbsolutePath();
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(path,options);
            if(options.outWidth<=0||options.outHeight<=0)return null;
            options.inSampleSize=1;
            int dimension=Math.max(options.outWidth,options.outHeight);
            if(edge<=0||dimension>65536)return null;
            while(dimension>(long)edge*options.inSampleSize)options.inSampleSize*=2;
            options.inJustDecodeBounds=false;
            options.inPreferredConfig=Bitmap.Config.ARGB_8888;
            try{return BitmapFactory.decodeFile(path,options);}
            catch(OutOfMemoryError first){
                options.inSampleSize*=2;
                return BitmapFactory.decodeFile(path,options);
            }
        }catch(IOException|RuntimeException|OutOfMemoryError unavailable){return null;}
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
