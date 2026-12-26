package cn.qingyue.pdf;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One import per live editor session. Only the application and data job reach the worker. */
final class NoteImageImport {
    static final String LABEL="手机相册，从相册插入图片";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    static void runIO(Runnable work){IO.execute(work);}
    private static final Handler MAIN=new Handler(Looper.getMainLooper());

    private static boolean launch(Activity host, int code, Intent intent) {
        try {
            host.startActivityForResult(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),code);
            return true;
        } catch (ActivityNotFoundException | SecurityException | IllegalArgumentException unavailable) {
            return false;
        }
    }

    static boolean open(Activity host,int code,boolean files) {
        if(!files){
            return launch(host,code,new Intent(host,PhoneGalleryActivity.class))||systemPicker(host,code);
        }
        return files(host,code);
    }
    static boolean systemPicker(Activity host,int code) {
        if(Build.VERSION.SDK_INT>=30&&launch(host,code,new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")))return true;
        return launch(host,code,new Intent(Intent.ACTION_PICK)
                .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*"))||files(host,code);
    }
    private static boolean files(Activity host,int code) {
        return launch(host,code,new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE))
            || launch(host,code,new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE));
    }

    static Uri selected(Intent data){
        if(data==null)return null;
        Uri uri=data.getData();
        ClipData clip=data.getClipData();
        if(uri==null&&clip!=null&&clip.getItemCount()==1)uri=clip.getItemAt(0).getUri();
        return uri!=null&&"content".equals(uri.getScheme())?uri:null;
    }

    /** Shared image pipeline. Call on the editor's worker while it owns the document lease. */
    static abstract class ImageCopy {
        volatile boolean cancelled;
        String filename,error;
        int width,height;
        abstract void publish(Context app,File encoded,String basename)throws IOException;
        final void read(Context app,Uri uri){
            try{if(!cancelled)prepareImage(app,uri,this);}
            catch(OutOfMemoryError memory){error="图片太大，内存不足，请换一张较小的图片";}
            catch(SecurityException denied){error="无法读取这张照片，请在相册中重新选择或从文件插入";}
            catch(IOException|RuntimeException bad){error=bad instanceof IOException&&bad.getMessage()!=null
                    ?bad.getMessage():"图片读取失败，请重选图片或从文件插入";}
        }
    }
    private static final class Job extends ImageCopy {
        final String noteId,pageToken;
        boolean ready;
        Job(String noteId,String pageToken){this.noteId=noteId;this.pageToken=pageToken;}
        @Override void publish(Context app,File encoded,String basename)throws IOException {
            synchronized(NoteStore.class){
                if(cancelled)throw new IOException("图片导入已取消。");
                if(!NoteStore.exists(app,noteId))throw new IOException("这份笔记已被移除。");
                File target=new File(NoteStore.imagesDirectory(app,noteId),basename);
                if(!encoded.renameTo(target))throw new IOException("无法保存图片。");
            }
        }
    }
    interface Host {
        void progress(boolean loading);
        void inserted();
        void failed(String reason);
    }
    private final Context app;
    private final String note;
    private Job pending;
    private NoteCanvasView canvas;
    private Host host;
    private final android.view.View.OnLayoutChangeListener layout=(v,l,t,r,b,ol,ot,orr,ob)->consume();

    NoteImageImport(Context context,String note){
        app=context.getApplicationContext();this.note=note;
    }
    void attach(NoteCanvasView view,Host handler){
        if(view==null)return;
        if(canvas!=view){detach();canvas=view;view.addOnLayoutChangeListener(layout);}
        host=handler;host.progress(busy());consume();
    }
    void detach(){
        if(canvas!=null)canvas.removeOnLayoutChangeListener(layout);
        canvas=null;host=null;
    }
    boolean busy(){return pending!=null;}
    void start(Uri uri,String page){
        if(pending!=null||uri==null||page==null)return;
        Job job=new Job(note,page);
        pending=job;
        if(host!=null)host.progress(true);
        IO.execute(()->{
            job.read(app,uri);
            MAIN.post(()->{
                if(pending!=job){discard(job);return;}
                job.ready=true;
                consume();
            });
        });
    }
    void cancel(){
        detach();
        Job job=pending;pending=null;
        if(job!=null){job.cancelled=true;if(job.ready)discard(job);}
    }
    private void discard(Job job){
        if(job.filename!=null)IO.execute(()->discardImage(app,job));
    }
    private void consume(){
        Job job=pending;
        if(job==null||!job.ready||host==null||canvas==null||canvas.getWidth()<=0||canvas.getHeight()<=0)return;
        pending=null;host.progress(false);
        NoteDocument doc=canvas.document();
        int page=doc.pageIndex(job.pageToken);
        if(job.error!=null||page<0||canvas.isReadOnly()){
            discard(job);
            host.failed(job.error!=null?job.error:page<0?"原页面已变化，请重新选择图片":"已进入只读浏览，请返回编辑后重试");
            return;
        }
        if(doc.currentPage()!=page)canvas.selectPage(page);
        if(canvas.insertImage(job.filename,job.width,job.height))host.inserted();
        else {discard(job);host.failed("图片未能插入，请检查当前页面后重试");}
    }
    private static void prepareImage(Context context, Uri uri, ImageCopy job) throws IOException {
        File input = File.createTempFile("note-image-", ".tmp", context.getCacheDir());
        Bitmap bitmap = null; File output = null;
        try {
            try (InputStream source = context.getContentResolver().openInputStream(uri); FileOutputStream destination = new FileOutputStream(input)) {
                if (source == null) throw new IOException("无法打开所选图片。");
                byte[] buffer = new byte[32768]; int read; long total = 0;
                while ((read = source.read(buffer)) != -1) {if (job.cancelled) throw new IOException("图片导入已取消。"); total += read; if (total > 32L * 1024 * 1024) throw new IOException("单张图片请控制在 32 MB 以内。"); destination.write(buffer, 0, read);}
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true; BitmapFactory.decodeFile(input.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("无法识别这张图片，请使用 JPG、PNG 或设备支持的图片格式。");
            int sample = 1; while (Math.max(bounds.outWidth,bounds.outHeight) > 2048L * sample) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = sample; options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeFile(input.getAbsolutePath(), options);
            if (bitmap == null) throw new IOException("图片解码失败，请使用另一张图片。");
            Matrix rotation = new Matrix();
            try {
                ExifInterface exif = new ExifInterface(input.getAbsolutePath());
                int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                switch (orientation) {
                    case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: rotation.setScale(-1, 1); break;
                    case ExifInterface.ORIENTATION_ROTATE_180: rotation.setRotate(180); break;
                    case ExifInterface.ORIENTATION_FLIP_VERTICAL: rotation.setScale(1, -1); break;
                    case ExifInterface.ORIENTATION_TRANSPOSE: rotation.setRotate(90); rotation.postScale(-1, 1); break;
                    case ExifInterface.ORIENTATION_ROTATE_90: rotation.setRotate(90); break;
                    case ExifInterface.ORIENTATION_TRANSVERSE: rotation.setRotate(270); rotation.postScale(-1, 1); break;
                    case ExifInterface.ORIENTATION_ROTATE_270: rotation.setRotate(270); break;
                    default: break;
                }
            } catch (IOException ignored) { }
            if (!rotation.isIdentity()) {Bitmap corrected = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), rotation, true); if (corrected != bitmap) {bitmap.recycle(); bitmap = corrected;}}
            boolean alpha = bitmap.hasAlpha(); String basename = UUID.randomUUID().toString() + (alpha ? ".png" : ".jpg");
            output = File.createTempFile("note-image-ready-", ".tmp", context.getCacheDir());
            try (FileOutputStream destination = new FileOutputStream(output)) {if (!bitmap.compress(alpha ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 92, destination)) throw new IOException("无法保存图片。"); destination.getFD().sync();}
            if(job.cancelled)throw new IOException("图片导入已取消。");
            job.publish(context,output,basename);
            job.filename=basename;job.width=bitmap.getWidth();job.height=bitmap.getHeight();
        } finally {if (bitmap != null) bitmap.recycle(); input.delete(); if (output != null) output.delete();}
    }
    private static void discardImage(Context context, Job job) {
        synchronized (NoteStore.class) {
            String filename=job.filename;job.filename=null;
            if (filename == null || !NoteStore.exists(context, job.noteId)) return;
            try {new File(NoteStore.imagesDirectory(context, job.noteId), filename).delete();} catch (IOException ignored) { }
        }
    }
}
