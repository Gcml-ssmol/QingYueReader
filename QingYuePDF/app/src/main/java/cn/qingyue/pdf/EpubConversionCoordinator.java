package cn.qingyue.pdf;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Process-local conversion jobs. A recreated Activity attaches to the same immutable snapshot. */
public final class EpubConversionCoordinator {
    public enum State { RUNNING, COMPLETED, CANCELED, FAILED }
    public enum Kind { SAMPLE, FULL }
    public interface Listener { void changed(Session session, Snapshot snapshot); }
    public static final class Snapshot {
        public final String id;
        public final Kind kind;
        public final State state;
        public final long revision;
        public final int completed, total, pageIndex;
        public final String stage;
        public final boolean cancelRequested;
        public final File epub;
        public final PdfEpubExporter.Report report;
        public final Throwable error;
        Snapshot(String id, Kind kind, State state, long revision, int completed, int total,
                 int pageIndex, String stage, boolean cancelRequested, File epub,
                 PdfEpubExporter.Report report, Throwable error) {
            this.id=id; this.kind=kind; this.state=state; this.revision=revision;
            this.completed=completed; this.total=total; this.pageIndex=pageIndex;
            this.stage=stage; this.cancelRequested=cancelRequested;
            this.epub=epub; this.report=report; this.error=error;
        }
        public boolean terminal() { return state!=State.RUNNING; }
    }
    public static final class Session {
        private final Object lock=new Object();
        private final String id, documentId, title, author;
        private final int from, to;
        private final boolean coverFirstPage;
        private final Kind kind;
        private final Context app;
        private final OcrCancellation cancellation=new OcrCancellation();
        private final CopyOnWriteArrayList<WeakReference<Listener>> listeners=new CopyOnWriteArrayList<>();
        private volatile Snapshot snapshot;
        private boolean discardWhenFinished;
        private long revision;
        private Session(Context app, String documentId, String title, String author,
                        int from, int to, Kind kind, boolean coverFirstPage) {
            this.app=app.getApplicationContext(); this.documentId=documentId; this.title=title;
            this.author=author; this.from=from; this.to=to; this.kind=kind;
            this.coverFirstPage=coverFirstPage;
            id=UUID.randomUUID().toString();
            snapshot=next(State.RUNNING,0,to-from,-1,"准备原文档",false,null,null,null);
        }
        public String id() { return id; }
        public String title() { return title; }
        public Snapshot snapshot() { return snapshot; }
        public void attach(Listener listener) {
            if(listener==null)return;
            detach(listener);
            WeakReference<Listener> ref=new WeakReference<>(listener);
            listeners.add(ref); dispatch(ref,snapshot);
        }
        public void detach(Listener listener) {
            for(WeakReference<Listener> ref:listeners){Listener old=ref.get();if(old==null||old==listener)listeners.remove(ref);}
        }
        public boolean cancel() {
            Snapshot changed;
            synchronized(lock){if(snapshot.terminal()||snapshot.cancelRequested)return false;
                cancellation.cancel();
                changed=next(State.RUNNING,snapshot.completed,snapshot.total,snapshot.pageIndex,
                        "正在取消…",true,null,null,null);
            }
            publish(changed); return true;
        }
        private Snapshot next(State state,int completed,int total,int pageIndex,String stage,
                              boolean canceled,File epub,PdfEpubExporter.Report report,Throwable error){
            Snapshot value=new Snapshot(id,kind,state,++revision,completed,total,pageIndex,stage,
                    canceled,epub,report,error);snapshot=value;return value;
        }
        private void progress(int completed,int total,int pageIndex,String stage){
            Snapshot changed;
            synchronized(lock){if(snapshot.terminal()||snapshot.cancelRequested)return;
                changed=next(State.RUNNING,Math.max(0,completed),Math.max(1,total),pageIndex,
                        stage==null?"正在转换":stage,false,null,null,null);
            }
            publish(changed);
        }
        private void finish(State state,File epub,PdfEpubExporter.Report report,Throwable error){
            Snapshot changed;
            synchronized(lock){if(snapshot.terminal())return;
                if(state==State.COMPLETED&&cancellation.isCancelled()){
                    state=State.CANCELED;epub=null;report=null;
                }
                changed=next(state,snapshot.completed,snapshot.total,snapshot.pageIndex,
                        state==State.COMPLETED?"转换完成":state==State.CANCELED?"已取消":"转换失败",
                        snapshot.cancelRequested,epub,report,error);
            }
            publish(changed);
            synchronized(lock){if(discardWhenFinished)forget(id);}
        }
        private void publish(Snapshot value){for(WeakReference<Listener> ref:listeners)dispatch(ref,value);}
        private void dispatch(WeakReference<Listener> ref,Snapshot value){MAIN.post(()->{
            Listener listener=ref.get();if(listener==null){listeners.remove(ref);return;}
            if(listeners.contains(ref)&&value.revision>=snapshot.revision)listener.changed(this,value);
        });}
        private void run(){
            File jobDir=new File(new File(app.getCacheDir(),"epub-conversions"),id);
            File source=new File(jobDir,"source.pdf"), target=new File(jobDir,"book.epub");
            boolean success=false;
            try{
                if(!jobDir.mkdirs())throw new IOException("无法创建转换临时目录");
                LibraryItem item;
                // Import/insertion take TRANSACTION_LOCK. Permanent deletion takes TrashManager.class.
                // Keep both only for the short source copy, never during whole-book OCR.
                synchronized(BackupManager.TRANSACTION_LOCK){synchronized(TrashManager.class){
                    cancellation.throwIfCancelled();
                    item=null;
                    for(LibraryItem candidate:LibraryStore.load(app).items)
                        if(documentId.equals(candidate.id)&&!candidate.isNote()&&!candidate.isTrashed()){
                            item=candidate;break;
                        }
                    if(item==null||to>item.pages)throw new IOException("原 PDF 已移除或页数变化，请重新打开");
                    File original=new File(app.getFilesDir(),documentId+".pdf");
                    if(!original.isFile())throw new IOException("原 PDF 文件不存在");
                    try(DocumentEditLease lease=DocumentEditLease.acquire(app,documentId)){
                        copy(original,source,cancellation);
                    }
                }}
                cancellation.throwIfCancelled();
                PdfEpubExporter.Options options=new PdfEpubExporter.Options(title,author,from,to,
                        documentId,item.hash,coverFirstPage);
                PdfEpubExporter.Report report=PdfEpubExporter.convert(app,source,target,options,
                        cancellation,(done,total,page,stage)->progress(done,total,page,stage),null);
                cancellation.throwIfCancelled();
                if(!target.isFile()||target.length()==0)throw new IOException("转换未生成有效电子书");
                if(cancellation.isCancelled())throw new InterruptedIOException("转换已取消");
                finish(State.COMPLETED,target,report,null);
                success=snapshot.state==State.COMPLETED;
            }catch(Throwable failure){
                finish(cancellation.isCancelled()?State.CANCELED:State.FAILED,null,null,failure);
            }finally{
                if(source.exists())source.delete();
                if(!success){if(target.exists())target.delete();jobDir.delete();}
            }
        }
    }
    private static void copy(File source,File target,OcrCancellation cancellation)throws IOException{
        try(FileInputStream in=new FileInputStream(source);FileOutputStream out=new FileOutputStream(target)){
            byte[] buffer=new byte[65536];int n;
            while((n=in.read(buffer))!=-1){cancellation.throwIfCancelled();out.write(buffer,0,n);}
            out.getFD().sync();
        }catch(InterruptedIOException failure){target.delete();throw failure;}
    }
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"qingyue-epub");t.setPriority(Thread.NORM_PRIORITY-1);return t;
    });
    private static final ConcurrentHashMap<String,Session> SESSIONS=new ConcurrentHashMap<>();
    private EpubConversionCoordinator() { }
    public static synchronized Session start(Context app,String documentId,String title,String author,
                                int from,int to,Kind kind,boolean coverFirstPage){
        if(app==null||!LibraryItem.isUuid(documentId)||title==null||title.trim().isEmpty()
                ||from<0||to<=from||kind==null)throw new IllegalArgumentException("转换参数无效");
        for(Session old:SESSIONS.values())if(!old.snapshot().terminal())
            throw new IllegalStateException("已有电子书转换任务正在运行");
        cleanupOrphans(app);
        Session session=new Session(app,documentId,title.trim(),author==null?"":author.trim(),from,to,kind,coverFirstPage);
        SESSIONS.put(session.id(),session);WORKER.execute(session::run);return session;
    }
    public static Session find(String id){return id==null?null:SESSIONS.get(id);}
    public static List<Session> sessions(){return new ArrayList<>(SESSIONS.values());}
    public static synchronized boolean forget(String id){
        Session session=find(id);if(session==null||!session.snapshot().terminal())return false;
        if(!SESSIONS.remove(id,session))return false;
        File directory=new File(new File(session.app.getCacheDir(),"epub-conversions"),id);
        new File(directory,"source.pdf").delete();new File(directory,"book.epub").delete();directory.delete();
        return true;
    }
    public static void releaseWhenDone(String id){
        Session session=find(id);if(session==null)return;
        boolean terminal;
        synchronized(session.lock){session.discardWhenFinished=true;terminal=session.snapshot.terminal();}
        if(terminal)forget(id);
    }
    private static void cleanupOrphans(Context app){
        File root=new File(app.getCacheDir(),"epub-conversions");File[] dirs=root.listFiles();if(dirs==null)return;
        for(File dir:dirs)if(dir.isDirectory()&&LibraryItem.isUuid(dir.getName())&&!SESSIONS.containsKey(dir.getName())){
            new File(dir,"source.pdf").delete();new File(dir,"book.epub").delete();dir.delete();
        }
    }
    /** Prevent a returned SAF picker from writing a different or preview-only conversion. */
    public static boolean canSave(String pickerSessionId, Snapshot result){
        return pickerSessionId!=null&&result!=null&&pickerSessionId.equals(result.id)
                &&result.kind==Kind.FULL&&result.state==State.COMPLETED
                &&result.epub!=null&&result.epub.isFile();
    }
}
