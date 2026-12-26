package cn.qingyue.pdf;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import cn.qingyue.pdf.NoteDocument.Item;

/** Transfer the selected objects without sharing mutable image files between documents. */
final class PdfObjectTransfer {
    private final PdfReaderView view;
    private final Context context;
    private final String id;
    private final File folder;
    private final Executor io;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean active,closed;
    private static final String PREFIX="qy-clipboard-";
    private static boolean cleaned;
    PdfObjectTransfer(PdfReaderView view,String id,File files,Executor io){
        this.view=view;this.context=view.getContext().getApplicationContext();this.id=id;this.io=io;
        folder=ReaderStore.photoDirectory(files,id);
        if(!cleaned){cleaned=true;io.execute(()->clearAbandoned(context.getCacheDir()));}
    }
    private static void clearAbandoned(File cache){
        File[] folders=cache.listFiles(f->f.getName().startsWith(PREFIX)&&f.isDirectory());
        if(folders==null)return;
        for(File old:folders){
            // A different reader may have just copied an image while this worker was starting.
            if(System.currentTimeMillis()-old.lastModified()<86_400_000L)continue;
            File[] files=old.listFiles(f->ReaderDocument.Photo.validName(f.getName()));
            if(files!=null)for(File f:files)f.delete();
            old.delete();
        }
    }
    void close(){closed=true;}
    boolean busy(){return active;}
    private boolean canStart(){
        if(closed)return false;
        if(active){message("正在处理选区图片，请稍候");return false;}
        return true;
    }
    void copy(boolean cut){
        if(!canStart())return;
        view.finishGesture();
        PdfObjectSelection selection=view.copyTarget();
        if(selection==null){message("请先圈选对象或选中图片");return;}
        NoteClipboard clip;
        try{clip=NoteClipboard.pdf(id,PdfClipboard.copy(selection),folder,null);}
        catch(IllegalArgumentException problem){message(problem.getMessage());return;}
        catch(OutOfMemoryError memory){message("选区过大，请分批复制");return;}
        if(!clip.images){publish(selection,clip,cut);return;}
        active=true;NoteClipboard previous=NoteClipboard.get();
        io.execute(()->{
            File cache=context.getCacheDir();
            File work=new File(cache,PREFIX+UUID.randomUUID());
            NoteClipboardFiles files=new NoteClipboardFiles();
            Runnable discard=()->{files.rollback();work.delete();};
            try{
                List<Item> objects=files.preparePdf(context,cache,clip,work);
                NoteClipboard cached=NoteClipboard.pdf(id,objects,work,()->NoteImageImport.runIO(discard));
                main.post(()->{
                    active=false;
                    if(closed||previous!=NoteClipboard.get()){
                        NoteImageImport.runIO(discard);
                        if(!closed)message("剪贴板已变化，本次未剪切或覆盖");
                    }else publish(selection,cached,cut);
                });
            }catch(IOException|RuntimeException|OutOfMemoryError problem){
                discard.run();failed("图片复制失败，原内容已保留。请检查空间或分批复制");
            }
        });
    }
    private void publish(PdfObjectSelection selection,NoteClipboard clip,boolean cut){
        NoteClipboard.publish(clip);
        if(cut&&!view.cutIfUnchanged(selection)){message("页面已变化，只复制了选区，原内容仍保留");return;}
        message(cut?"已剪切，可在笔记或 PDF 中粘贴":"已复制，可在笔记或 PDF 中粘贴");
    }
    void paste(Runnable success){
        if(!canStart())return;
        NoteClipboard clip=NoteClipboard.get();
        if(clip==null){message("晴阅剪贴板为空");return;}
        if(!clip.images){if(view.pasteObjects(clip.items))success.run();return;}
        int page=view.page();active=true;
        io.execute(()->{
            NoteClipboardFiles files=new NoteClipboardFiles();
            try{
                List<Item> objects=files.preparePdf(context,context.getCacheDir(),clip,folder);
                main.post(()->{
                    active=false;
                    if(!closed&&view.isAttachedToWindow()&&page==view.page()&&view.pasteObjects(objects))success.run();
                    else{
                        NoteImageImport.runIO(files::rollback);
                        if(!closed&&page!=view.page())message("已切换页面，请在目标页重新粘贴");
                    }
                });
            }catch(IOException|RuntimeException|OutOfMemoryError problem){
                files.rollback();failed(problem instanceof IOException?problem.getMessage():"粘贴失败，请检查可用空间或分批粘贴");
            }
        });
    }
    private void failed(String reason){main.post(()->{active=false;if(!closed)message(reason);});}
    private void message(String text){Toast.makeText(context,text,Toast.LENGTH_SHORT).show();}
}
