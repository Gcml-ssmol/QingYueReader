package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;
import android.view.View;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Only the current frame schedules work. At most one decode per editor can be
 * outstanding, so a fast fling cannot enqueue an entire album of stale requests.
 */
final class NoteImageCache {
    private static final int MB=1024*1024;
    private static final ExecutorService DECODER=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"Note images");t.setDaemon(true);return t;
    });
    private static final ExecutorService PREVIEWS=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"Note page previews");t.setDaemon(true);return t;
    });
    private static final class Entry {
        final Bitmap bitmap;
        final int requested;
        Entry(Bitmap bitmap,int requested){this.bitmap=bitmap;this.requested=requested;}
    }
    private final View view;
    private final String noteId;
    private final java.io.File imageFolder;
    private final LinkedHashMap<String,Integer> visible=new LinkedHashMap<>();
    private final NoteImageLoader.Failures failures=new NoteImageLoader.Failures();
    private final int limit;
    private final LruCache<String,Entry> bitmaps;
    private final ExecutorService worker;
    private boolean pending;
    private volatile int generation;

    NoteImageCache(View view,String noteId){this(view,noteId,false);}
    NoteImageCache(View view,String noteId,boolean thumbnail){this(view,noteId,null,thumbnail);}
    static NoteImageCache forFolder(View view,java.io.File folder,boolean thumbnail){
        return new NoteImageCache(view,null,folder,thumbnail);
    }
    private NoteImageCache(View view,String noteId,java.io.File folder,boolean thumbnail){
        this.view=view;this.noteId=noteId;this.imageFolder=folder;
        worker=thumbnail?PREVIEWS:DECODER;
        limit=thumbnail?320*1024:budget(Runtime.getRuntime().maxMemory());
        bitmaps=new LruCache<String,Entry>(limit){
            @Override protected int sizeOf(String key,Entry entry){return entry.bitmap.getAllocationByteCount();}
        };
    }
    static int budget(long heap){return (int)Math.max(4L*MB,Math.min(20L*MB,heap/12));}
    /** All RGB+A squares for one frame fit with room for decoder rounding. */
    static int maxEdge(int bytes,int count){
        int edge=2048;
        long pixels=bytes*9L/10/4/Math.max(1,count);
        while(edge>1&&edge*(long)edge>pixels)edge/=2;
        return edge;
    }
    static int bucket(int extent){
        int edge=128;
        while(edge<extent&&edge<2048)edge*=2;
        return edge;
    }
    void begin(){visible.clear();}
    Bitmap request(String file,int pixels){
        Integer prior=visible.get(file);
        if(prior==null||prior<pixels)visible.put(file,pixels);
        Entry entry=bitmaps.get(file);
        return entry==null?null:entry.bitmap;
    }
    boolean failed(String file){return failures.blocked(file);}
    void remember(String name,Bitmap bitmap,int edge){
        if(bitmap==null)failures.record(name);
        else bitmaps.put(name,new Entry(bitmap,edge));
    }

    void end(){
        if(pending||visible.isEmpty())return;
        int cap=maxEdge(limit,visible.size());
        String candidate=null;
        int edge=0,priority=0;
        for(Map.Entry<String,Integer> request:visible.entrySet()){
            String name=request.getKey();
            if(failed(name))continue;
            int wanted=Math.min(cap,bucket(request.getValue()));
            Entry cached=bitmaps.get(name);
            // First shed oversize entries, then fill gaps, finally refine existing images.
            int rank=cached==null?2:cached.requested>cap&&cached.bitmap.getAllocationByteCount()>cap*(long)cap*4?3:cached.requested<wanted?1:0;
            if(rank>priority){candidate=name;edge=wanted;priority=rank;}
            if(rank==3)break;
        }
        if(candidate!=null)decode(candidate,edge);
    }
    private void decode(String file,int edge){
        int ticket=generation;
        Context app=view.getContext().getApplicationContext();
        pending=true;
        worker.execute(()->{
            if(ticket!=generation)return;
            Bitmap bitmap=imageFolder==null?NoteImageLoader.decode(app,noteId,file,edge)
                    :NoteImageLoader.decode(new java.io.File(imageFolder,file),edge);
            if(ticket!=generation){if(bitmap!=null)bitmap.recycle();return;}
            view.post(()->{
                if(ticket!=generation){if(bitmap!=null)bitmap.recycle();return;}
                pending=false;
                if(!visible.containsKey(file)){
                    if(bitmap!=null)bitmap.recycle();
                }else remember(file,bitmap,edge);
                view.invalidate();
            });
        });
    }
    void clear(){
        generation++;pending=false;visible.clear();bitmaps.evictAll();
    }
}
