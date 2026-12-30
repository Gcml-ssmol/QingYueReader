package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Per-reader, serial text work. Only explicit, permission-checked requests can run OCR. */
final class PdfSelectionLoader {
    interface Callback {
        void loaded(PdfSelectionLayout layout,String error);
        default void progress(int percent){}
    }
    private static final class Request {
        final int page;
        final boolean scan;
        final OcrCancellation cancel=new OcrCancellation();
        Callback callback;
        boolean retain=true;
        Future<?> task;
        Request(int page,boolean scan,Callback callback){this.page=page;this.scan=scan;this.callback=callback;}
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Context context;
    private final File file;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"QingYue-Selection"));
    private final LinkedHashMap<Integer,PdfSelectionLayout> cache=new LinkedHashMap<>(4,.75f,true);
    private Request current;
    private boolean closed;
    private int count;

    PdfSelectionLoader(Context context,File file){
        this.context=context.getApplicationContext();this.file=file;
    }
    void trim(){cache.clear();count=0;}
    void cancel(){
        Request r=current;
        if(r!=null){
            current=null;r.callback=null;r.cancel.cancel();r.task.cancel(true);
        }
    }
    void close(){closed=true;cancel();trim();worker.shutdownNow();main.removeCallbacksAndMessages(null);}
    void read(int page,Callback callback){
        if(closed)return;
        if(current!=null&&current.page==page&&!current.scan){
            if(callback!=null)current.callback=callback;
            return;
        }
        PdfSelectionLayout ready=cache.get(page);
        if(ready!=null){
            if(callback!=null){cancel();callback.loaded(ready,null);}
            return;
        }
        start(new Request(page,false,callback));
    }
    void recognize(PdfSelectionLayout source,Callback callback){
        // A successful, unrestricted text-layer read is required even on an image-only page.
        if(closed||source.scan)return;
        Request request=new Request(source.page.page,true,callback);
        // Keep the real text layer for future visits to a mixed image/text page.
        request.retain=source.size()==0;
        start(request);
    }
    private void start(Request request){
        cancel();current=request;
        request.task=worker.submit(()->{
            try{
                PdfTextSearch.PageText text;
                if(request.scan)text=scan(request);
                else try(PdfTextSearch search=new PdfTextSearch(context)){
                    text=search.extractPage(file,request.page);
                }
                request.cancel.throwIfCancelled();
                if(text.tokens.size()>PdfSelectionRange.MAX_GLYPHS){
                    complete(request,null,"本页文字过多，无法选取");return;
                }
                PdfSelectionLayout layout=new PdfSelectionLayout(text,request.scan);
                if(request.scan&&layout.size()==0)complete(request,null,"未识别到文字，可以换一页再试");
                else complete(request,layout,null);
            }catch(PdfTextSearch.CopyRestricted restricted){
                complete(request,null,"此 PDF 不允许复制文字");
            }catch(OutOfMemoryError lowMemory){
                complete(request,null,"内存不足，请稍后再试");
            }catch(Exception|LinkageError error){
                if(!request.cancel.isCancelled())complete(request,null,request.scan?"本页识别失败，请重试":"无法读取此页文字");
            }
        });
    }
    private PdfTextSearch.PageText scan(Request r)throws Exception{
        Bitmap bitmap=OcrImageLoader.renderPdfPage(file,r.page,r.cancel).bitmap;
        int[] previous={-1};
        try{
            OcrEngine.Result result=OcrEngine.recognize(context,bitmap,r.page,
                    OcrEngine.Language.MIXED,OcrEngine.Layout.BODY,r.cancel,(percent,stage)->{
                int progress=Math.max(0,Math.min(99,percent));
                if(progress<previous[0]+2)return;
                previous[0]=progress;
                main.post(()->{if(current==r&&r.callback!=null)r.callback.progress(progress);});
            });
            r.cancel.throwIfCancelled();
            return PdfTextFlow.fromScan(r.page,OcrHocr.parse(result.hocr));
        }finally{bitmap.recycle();}
    }
    private void complete(Request r,PdfSelectionLayout layout,String error){
        main.post(()->{
            if(closed||current!=r)return;
            current=null;
            if(r.retain&&layout!=null&&layout.size()<=32000){
                PdfSelectionLayout old=cache.put(r.page,layout);
                count+=layout.size()-(old==null?0:old.size());
                while(cache.size()>4||count>32000){
                    Integer oldest=cache.keySet().iterator().next();count-=cache.remove(oldest).size();
                }
            }
            if(r.callback!=null)r.callback.loaded(layout,error);
        });
    }
}
