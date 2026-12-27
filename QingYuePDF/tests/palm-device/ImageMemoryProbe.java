package cn.qingyue.palmcheck;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Debug;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.ContextThemeWrapper;
import android.view.Window;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import cn.qingyue.pdf.NoteCanvasView;
import cn.qingyue.pdf.NoteDocument;
import cn.qingyue.pdf.NoteStore;

/** Installs only in the isolated test APK. Its private generated fixture lives under cache/. */
public final class ImageMemoryProbe extends Instrumentation {
    private Dialog dialog;
    private NoteCanvasView canvas;
    private volatile String error;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private <T> T ui(Callable<T> action)throws Exception {
        FutureTask<T> task=new FutureTask<>(action);runOnMainSync(task);return task.get();
    }
    private static Object field(Object target,String name)throws Exception{
        Field value=target.getClass().getDeclaredField(name);value.setAccessible(true);return value.get(target);
    }
    private static LruCache<?,?> cache(NoteCanvasView view)throws Exception{
        try{return (LruCache<?,?>)field(field(view,"images"),"bitmaps");}
        catch(NoSuchFieldException old){return (LruCache<?,?>)field(view,"bitmaps");}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        final String id="images-"+UUID.randomUUID();
        File root=new File(getTargetContext().getCacheDir(),id);
        Context fixture=null;
        try{
            String target=getTargetContext().getPackageName();
            if(!root.mkdir())throw new AssertionError("No cache space");
            Activity host=startActivitySync(new Intent().setClassName(target,"cn.qingyue.pdf.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Context isolated=ui(()->new ContextThemeWrapper(host,android.R.style.Theme_Material_Light){
                @Override public File getFilesDir(){return root;}
                @Override public File getCacheDir(){return root;}
                @Override public Context getApplicationContext(){return this;}
            });
            fixture=isolated;
            NoteDocument doc=NoteStore.create(isolated,id,"blank","infinite");
            File folder=NoteStore.imagesDirectory(isolated,id);
            Bitmap picture=Bitmap.createBitmap(2048,1536,Bitmap.Config.ARGB_8888);
            try{
                Canvas graphics=new Canvas(picture);
                Paint paint=new Paint();paint.setStrokeWidth(12);paint.setColor(0xff151515);
                for(int i=0;i<6;i++){
                    String file="fixture-"+i+".png";
                    graphics.drawColor(0xff88bbe0+i*0x100100);
                    for(int n=0;n<24;n++)graphics.drawLine(20,35+n*57,1840-35*i,35+n*57,paint);
                    try(FileOutputStream out=new FileOutputStream(new File(folder,file))){
                        if(!picture.compress(Bitmap.CompressFormat.PNG,100,out))throw new AssertionError("PNG fixture");
                    }
                    double x=(i%3-1)*204-96,y=i/3*156-150;
                    doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.IMAGE,-1,1,new double[]{x,y,x+192,y+144},file));
                }
            }finally{picture.recycle();}
            ui(()->{
                canvas=new NoteCanvasView(isolated,doc,id,new NoteCanvasView.Host(){
                    public void changed(){}
                    public void error(String message){error=message;}
                });
                dialog=new Dialog(host);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                dialog.setContentView(canvas);dialog.show();dialog.getWindow().setLayout(920,576);
                return null;
            });
            LruCache<?,?> bitmaps=ui(()->cache(canvas));
            long peak=0;
            long started=SystemClock.elapsedRealtime(),allVisible=-1;
            int countAtOneSecond=-1;
            for(int n=0;n<26;n++){
                SystemClock.sleep(100);
                peak=Math.max(peak,Debug.getPss());
                if(bitmaps.snapshot().size()==6&&allVisible<0)allVisible=SystemClock.elapsedRealtime()-started;
                if(n==9)countAtOneSecond=bitmaps.putCount();
            }
            if(error!=null)throw new AssertionError(error);
            result.putString("fixture","6 PNG, 2048x1536, displayed as 192x144 on infinite paper");
            result.putInt("width",canvas.getWidth());result.putInt("height",canvas.getHeight());
            result.putInt("cacheBytes",bitmaps.size());result.putInt("residentImages",bitmaps.snapshot().size());
            result.putInt("puts",bitmaps.putCount());result.putInt("evictions",bitmaps.evictionCount());
            result.putInt("latePuts",bitmaps.putCount()-countAtOneSecond);
            result.putLong("allResidentMs",allVisible);result.putLong("peakSampledPssKiB",peak);
            result.putLong("sampledMs",SystemClock.elapsedRealtime()-started);
            try{
                Method trim=NoteCanvasView.class.getDeclaredMethod("trimMemory");
                if(bitmaps.snapshot().size()!=6||bitmaps.size()>2*1024*1024||bitmaps.putCount()-countAtOneSecond>6)
                    throw new AssertionError("cache failed to converge");
                trim.setAccessible(true);
                int after=ui(()->{trim.invoke(canvas);return bitmaps.size();});
                if(after!=0)throw new AssertionError("trim did not release bitmap references");
                result.putInt("afterTrimBytes",after);
                ui(()->{canvas.invalidate();return null;});
                for(int n=0;n<30&&bitmaps.snapshot().size()!=6;n++)SystemClock.sleep(100);
                if(bitmaps.snapshot().size()!=6)throw new AssertionError("visible images failed to reload");
                result.putInt("afterReload",bitmaps.snapshot().size());
            }catch(NoSuchMethodException legacy){result.putString("trim","not present in baseline");}
            code=Activity.RESULT_OK;
        }catch(Throwable failure){
            result.putString("failure",android.util.Log.getStackTraceString(failure));
        }finally{
            try{
                ui(()->{if(canvas!=null)canvas.dispose();if(dialog!=null)dialog.dismiss();return null;});
                if(fixture!=null&&NoteStore.exists(fixture,id))NoteStore.delete(fixture,id);
                new File(root,"notes").delete();root.delete();
            }catch(Exception e){code=0;result.putString("cleanup",e.toString());}
        }
        finish(code,result);
    }
}
