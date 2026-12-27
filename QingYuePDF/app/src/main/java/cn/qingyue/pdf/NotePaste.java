package cn.qingyue.pdf;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.IOException;
import java.util.List;

/** Image validation and copies run off the input thread. Never paste into a newly selected page. */
final class NotePaste {
    private NotePaste(){}

    static void start(NoteCanvasView canvas,Runnable pasted){
        NoteClipboard clip=NoteClipboard.get();
        if(clip==null){toast(canvas.getContext(),"晴阅剪贴板为空");return;}
        if(!clip.images){if(canvas.pasteSelection())pasted.run();return;}
        if(canvas.pastePending){toast(canvas.getContext(),"正在复制图片");return;}
        canvas.finishGesture();
        String page=canvas.pasteTarget(),dest=canvas.noteId();
        if(page==null)return;
        canvas.pastePending=true;
        Context app=canvas.getContext().getApplicationContext();
        Handler main=new Handler(Looper.getMainLooper());
        NoteImageImport.runIO(()->{
            NoteClipboardFiles files=new NoteClipboardFiles();
            try{
                List<NoteDocument.Item> ready=files.prepare(app,app.getCacheDir(),clip,dest);
                main.post(()->{
                    canvas.pastePending=false;
                    boolean active=canvas.isShown()&&canvas.isAttachedToWindow()&&page.equals(canvas.pasteTarget());
                    if(active&&canvas.pasteItems(ready))pasted.run();
                    else {
                        NoteImageImport.runIO(files::rollback);
                        if(!active)toast(app,"页面已切换，未粘贴。请在目标页重新粘贴");
                    }
                });
            }catch(IOException|RuntimeException error){
                main.post(()->{
                    canvas.pastePending=false;
                    String detail=error.getMessage();
                    toast(app,detail!=null&&detail.startsWith("原")?detail:"图片粘贴失败，请检查剩余空间或分批粘贴");
                });
            }
        });
    }

    static void copy(NoteCanvasView canvas,boolean cut){
        boolean success=cut?canvas.cutSelection():canvas.copySelection();
        if(success)toast(canvas.getContext(),(cut?"已剪切":"已复制")+"，可在其他笔记粘贴");
    }
    private static void toast(Context context,String message){
        Toast.makeText(context,message,Toast.LENGTH_SHORT).show();
    }
}
