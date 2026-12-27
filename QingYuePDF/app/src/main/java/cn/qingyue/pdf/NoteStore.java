package cn.qingyue.pdf;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Atomic snapshots; queued old revisions cannot overwrite a newer save or resurrect deleted notes. */
public final class NoteStore {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    // Disk work still uses NoteStore.class for consistency with backup/deletion. UI enqueues
    // under STATE only. Never acquire the disk lock while holding STATE.
    private static final Object STATE=new Object();
    private static final Map<String,NoteDocument> pending=new HashMap<>();
    // A copy shares its session token. Weak keys retain the durable high-water mark while any
    // editor/pending snapshot exists, but transient thumbnail/search loads leave no permanent row.
    private static final WeakHashMap<Object,SavedRevision> saved=new WeakHashMap<>();
    private static final class SavedRevision {
        final String key;final long revision;
        SavedRevision(String key,long revision){this.key=key;this.revision=revision;}
    }
    private static final Map<String,Request> queued=new HashMap<>();
    private static final class Request {
        final NoteDocument snapshot;
        final Failure failure;
        final Runnable success;
        Request(NoteDocument snapshot,Failure failure,Runnable success){
            this.snapshot=snapshot;this.failure=failure;this.success=success;
        }
    }
    private static final Set<String> deleted=new HashSet<>();
    private static final class Version {
        final Object session;final long revision;
        Version(NoteDocument note){session=note.saveSession();revision=note.revision();}
    }
    private static boolean isSaved(String key,Version version){SavedRevision newest=saved.get(version.session);return newest!=null&&key.equals(newest.key)&&newest.revision>=version.revision;}
    private static void markSaved(String key,NoteDocument note){
        Object session=note.saveSession();SavedRevision old=saved.get(session);
        if(old==null||!key.equals(old.key)||note.revision()>old.revision)saved.put(session,new SavedRevision(key,note.revision()));
    }
    private static void forgetSaved(String key){Iterator<Map.Entry<Object,SavedRevision>> rows=saved.entrySet().iterator();while(rows.hasNext())if(key.equals(rows.next().getValue().key))rows.remove();}
    public interface Failure {void failed(String message);}
    private NoteStore(){}
    private static File directory(Context c,String id)throws IOException{if(id==null||!id.matches("[a-zA-Z0-9_-]{1,80}"))throw new IOException("无效的笔记编号");return new File(new File(c.getFilesDir(),"notes"),id);}
    private static String key(Context c,String id)throws IOException{return directory(c,id).getAbsolutePath();}
    private static File file(Context c,String id)throws IOException{return new File(directory(c,id),"document.qnote");}
    public static synchronized NoteDocument create(Context c,String id,String template,String size)throws IOException{
        NoteDocument d=NoteDocument.create(template,size);
        String k=key(c,id);
        if(exists(c,id))throw new IOException("笔记编号已存在");
        synchronized(STATE){deleted.remove(k);}
        try{save(c,id,d);return d;}
        catch(IOException|RuntimeException failure){
            synchronized(STATE){pending.remove(k);queued.remove(k);}
            throw failure;
        }
    }
    public static synchronized boolean exists(Context c,String id){
        try{
            String k=key(c,id);
            synchronized(STATE){if(deleted.contains(k))return false;if(pending.containsKey(k))return true;}
            File f=file(c,id);
            return f.exists()||new File(f+".bak").exists();
        }catch(IOException e){return false;}
    }
    public static synchronized NoteDocument load(Context c,String id)throws IOException{
        String k=key(c,id);
        NoteDocument waiting;
        synchronized(STATE){
            if(deleted.contains(k))throw new FileNotFoundException("笔记已移除");
            waiting=pending.get(k);
        }
        if(waiting!=null)return waiting.copy();
        NoteDocument loaded=readWithInk(file(c,id),true);
        // A preview v4 note is already usable. Queue its lossless v3 conversion for the next save/backup.
        synchronized(STATE){
            waiting=pending.get(k);
            if(waiting!=null)return waiting.copy();
            if(loaded.readFromPreviewV4)pending.put(k,loaded.copy());
            else markSaved(k,loaded);
        }
        return loaded;
    }
    private static boolean stagedName(String name){return name.matches("ink-[0-9a-f]{64}\\.qink(?:\\.bak|\\.new)?");}
    private static File[] stagedInk(File dir){return dir.listFiles((parent,name)->stagedName(name));}
    static NoteDocument readWithInk(File file,boolean recover)throws IOException{
        File dir=file.getParentFile(),ink=new File(dir,NoteInkFile.NAME);
        File[] staged=stagedInk(dir);
        boolean hasStaged=staged!=null&&staged.length!=0;
        MessageDigest hash=hasStaged?NoteInkFile.digest():null;
        NoteDocument doc;
        try(FileInputStream in=new AtomicFile(file).openRead()){
            doc=NoteDocument.read(hasStaged?new DigestInputStream(in,hash):in);
        }
        if(doc.readFromPreviewV4)return doc;
        File exact=hasStaged?new File(dir,NoteInkFile.pendingName(hash.digest())):null;
        boolean interrupted=exact!=null&&(exact.isFile()||new File(exact+".bak").isFile());
        File chosen=interrupted?exact:ink;
        if(chosen.isFile()||new File(chosen+".bak").isFile()){
            try(FileInputStream in=new AtomicFile(chosen).openRead()){NoteInkFile.read(in,doc);}
            catch(IOException damaged){return doc;} // All coordinates and content are independently present in v3.
            if(interrupted&&recover)promoteInk(dir,chosen);
        }
        return doc;
    }
    private static void writeInk(File file,NoteDocument doc,int count)throws IOException{
        AtomicFile atomic=new AtomicFile(file);FileOutputStream out=atomic.startWrite();
        try{NoteInkFile.write(out,doc,count);atomic.finishWrite(out);}
        catch(IOException|RuntimeException failure){atomic.failWrite(out);throw failure;}
        AtomicCommit.require(file);
    }
    private static void promoteInk(File dir,File prepared){
        if(!prepared.isFile())return;
        // Same-directory rename replaces atomically on Android. On filesystems that disallow
        // replacement the exact-hash file continues to work across an interrupted promotion.
        File canonical=new File(dir,NoteInkFile.NAME);
        // AtomicFile.openRead restores a legacy rollback ahead of its base. Keep the
        // hash-matched staging file authoritative until that rollback is superseded.
        File rollback=new File(canonical+".bak");
        if(rollback.exists()&&!rollback.delete())return;
        if(!prepared.renameTo(canonical)){
            if(!canonical.isFile()||!canonical.delete()||!prepared.renameTo(canonical))return;
        }
        File[] leftovers=stagedInk(dir);
        if(leftovers!=null)for(File leftover:leftovers)leftover.delete();
    }
    public static synchronized File imagesDirectory(Context c,String id)throws IOException{if(!exists(c,id))throw new FileNotFoundException("笔记已移除");File f=new File(directory(c,id),"images");if(!f.isDirectory()&&!f.mkdirs())throw new IOException("无法创建图片目录");return f;}
    /** Clipboard images may be reused only while the original file belongs to this note. */
    public static synchronized boolean imageExists(Context c,String id,String name){try{return exists(c,id)&&name!=null&&name.matches("[a-zA-Z0-9_-]+\\.(jpg|jpeg|png|webp)")&&new File(new File(directory(c,id),"images"),name).isFile();}catch(IOException error){return false;}}
    private static boolean newerPending(String k,Version version){
        NoteDocument waiting=pending.get(k);
        return waiting!=null&&waiting.saveSession()==version.session&&waiting.revision()>version.revision;
    }
    public static synchronized boolean save(Context c,String id,NoteDocument document)throws IOException{
        String k=key(c,id);
        NoteDocument snapshot;
        synchronized(STATE){
            Version version=new Version(document);
            if(deleted.contains(k)||newerPending(k,version))return false;
            if(isSaved(k,version))return true;
            snapshot=document.copy();
            pending.put(k,snapshot);
        }
        write(c,id,k,snapshot);
        return true;
    }
    public static void saveAsync(Context c,String id,NoteDocument document,Failure failure){
        saveAsync(c,id,document,failure,null);
    }
    /** One queued snapshot per note. A newer request also supersedes the previous listener. */
    static void saveAsync(Context c,String id,NoteDocument document,Failure failure,Runnable success){
        final Context app=c.getApplicationContext();
        final String k;
        boolean savedAlready;
        try{
            k=key(app,id);
            Version version=new Version(document);
            synchronized(STATE){
                if(deleted.contains(k))throw new IOException("笔记已移除");
                if(newerPending(k,version))return;
                savedAlready=isSaved(k,version);
                if(!savedAlready){
                    NoteDocument snapshot=document.copy();
                    pending.put(k,snapshot);
                    if(queued.put(k,new Request(snapshot,failure,success))!=null)return;
                }
            }
        }catch(IOException|RuntimeException e){if(failure!=null)failure.failed("笔记保存失败："+e.getMessage());return;}
        if(savedAlready){if(success!=null)success.run();return;}
        worker.execute(()->writeNext(app,id,k));
    }
    private static void writeNext(Context context,String id,String k){
        Request request;
        String error=null;
        synchronized(NoteStore.class){
            boolean needsWrite;
            synchronized(STATE){
                request=queued.remove(k);
                if(request==null||deleted.contains(k))return;
                needsWrite=!isSaved(k,new Version(request.snapshot));
                if(needsWrite&&pending.get(k)!=request.snapshot)return;
                // The same revision can be requested again while its first write is in flight.
                if(!needsWrite&&pending.get(k)==request.snapshot)pending.remove(k);
            }
            if(needsWrite){
                try{write(context,id,k,request.snapshot);}
                catch(IOException|RuntimeException e){error="笔记保存失败："+e.getMessage();}
            }
        }
        if(error!=null){if(request.failure!=null)request.failure.failed(error);}
        else if(request.success!=null)request.success.run();
    }
    private static void write(Context c,String id,String k,NoteDocument snapshot)throws IOException{
        File dir=directory(c,id);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("无法创建笔记目录");
        int count=NoteInkFile.count(snapshot);
        File[] staged=count==0?stagedInk(dir):null;
        File ink=new File(dir,NoteInkFile.NAME);
        boolean needsInk=count!=0||ink.exists()||new File(ink+".bak").exists()||(staged!=null&&staged.length!=0);
        MessageDigest hash=needsInk?NoteInkFile.digest():null;
        File primary=file(c,id);
        AtomicFile atomic=new AtomicFile(primary);FileOutputStream out=atomic.startWrite();
        File prepared=null;
        try{
            NoteDocument.write(needsInk?new DigestOutputStream(out,hash):out,snapshot);
            if(needsInk){
                prepared=new File(dir,NoteInkFile.pendingName(hash.digest()));
                writeInk(prepared,snapshot,count);
            }
            atomic.finishWrite(out);
        }catch(IOException|RuntimeException failure){atomic.failWrite(out);throw failure;}
        AtomicCommit.require(primary);
        if(prepared!=null)promoteInk(dir,prepared);
        synchronized(STATE){
            markSaved(k,snapshot);
            if(pending.get(k)==snapshot)pending.remove(k);
        }
    }
    public static boolean hasPending(Context c,String id)throws IOException{
        String k=key(c,id);
        synchronized(STATE){return pending.containsKey(k);}
    }
    /** Called under the library transaction lock before moving a note to durable delete staging. */
    static synchronized void flushPending(Context c,String id)throws IOException{
        String k=key(c,id);
        NoteDocument snapshot;
        synchronized(STATE){snapshot=deleted.contains(k)?null:pending.get(k);}
        if(snapshot!=null)write(c,id,k,snapshot);
    }
    static synchronized void invalidate(Context c,String id)throws IOException{
        String k=key(c,id);
        synchronized(STATE){pending.remove(k);queued.remove(k);forgetSaved(k);deleted.add(k);}
    }
    static synchronized void revive(Context c,String id)throws IOException{
        String k=key(c,id);
        synchronized(STATE){deleted.remove(k);forgetSaved(k);queued.remove(k);}
    }
    public static synchronized void delete(Context c,String id)throws IOException{
        File dir=directory(c,id);
        File trash=new File(dir.getParentFile(),id+".deleted-"+UUID.randomUUID());
        if(dir.exists()&&!dir.renameTo(trash))throw new IOException("无法移除笔记，请稍后重试");
        invalidate(c,id);
        try{deleteTree(trash);}catch(IOException cleanup){worker.execute(()->{try{deleteTree(trash);}catch(IOException ignored){}});}
    }
    private static void deleteTree(File f)throws IOException{if(!f.exists())return;if(f.isDirectory()){File[] children=f.listFiles();if(children==null)throw new IOException("无法读取笔记目录");for(File child:children)deleteTree(child);}if(!f.delete())throw new IOException("无法移除笔记文件");}
}
