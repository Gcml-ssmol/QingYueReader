package cn.qingyue.pdf;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Window;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Compares window pixels of the cached and uncached paths. No user note is opened. API 29+. */
final class InkDisplayChecks {
    private final Instrumentation probe;
    private NoteCanvasView canvas;
    private Dialog dialog;
    private NoteDocument doc;
    InkDisplayChecks(Instrumentation probe){this.probe=probe;}
    private <T> T ui(Callable<T> task)throws Exception{
        FutureTask<T> work=new FutureTask<>(task);probe.runOnMainSync(work);return work.get();
    }
    private void paint(Runnable edit)throws Exception{
        java.util.concurrent.CountDownLatch committed=new java.util.concurrent.CountDownLatch(1);
        ui(()->{
            canvas.getViewTreeObserver().registerFrameCommitCallback(committed::countDown);
            edit.run();canvas.invalidate();return null;
        });
        if(!committed.await(8,TimeUnit.SECONDS))throw new AssertionError("no submitted frame");
    }
    private int[] pixels()throws Exception{
        probe.waitForIdleSync();
        Rect area=ui(()->{
            if(!canvas.isHardwareAccelerated())throw new AssertionError("hardware rendering required");
            int[] at=new int[2];canvas.getLocationInWindow(at);
            return new Rect(at[0]+8,at[1]+56,at[0]+canvas.getWidth()-8,at[1]+canvas.getHeight()-8);
        });
        Bitmap image=Bitmap.createBitmap(area.width(),area.height(),Bitmap.Config.ARGB_8888);
        try{
            java.util.concurrent.ArrayBlockingQueue<Integer> status=new java.util.concurrent.ArrayBlockingQueue<>(1);
            PixelCopy.request(dialog.getWindow(),area,image,status::offer,new Handler(Looper.getMainLooper()));
            if(!Integer.valueOf(PixelCopy.SUCCESS).equals(status.poll(5,TimeUnit.SECONDS)))throw new AssertionError("window read failed");
            int[] data=new int[image.getWidth()*image.getHeight()];
            image.getPixels(data,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());return data;
        }finally{image.recycle();}
    }
    private int[] check(String name,Runnable edit)throws Exception{
        paint(edit);
        int[] first=pixels();
        paint(()->{});
        int[] reused=pixels();
        paint(canvas::trimMemory);
        int[] fresh=pixels();
        int a=0,b=0,c=0,low=Integer.MAX_VALUE,high=0;
        for(int i=0;i<first.length;i++){
            if(first[i]!=reused[i])a++;
            if(reused[i]!=fresh[i])b++;
            if(first[i]!=fresh[i])c++;
            if(first[i]!=fresh[i]||reused[i]!=fresh[i]){low=Math.min(low,i);high=i;}
        }
        if(a+b+c>0)throw new AssertionError(name+" diff first/stable "+a+", stable/forced "+b+", first/forced "+c+
            ", range "+low+".."+high+" of "+first.length+" first/stable/fresh "+
            Integer.toHexString(first[low])+" "+Integer.toHexString(reused[low])+" "+Integer.toHexString(fresh[low]));
        System.out.println("PASS "+name+" matches after forced cache release, "+first.length+" interior pixels, hash "+Arrays.hashCode(first));
        paint(()->{});
        return first;
    }
    private void equal(String label,int[] a,int[] b){
        int w=canvas.getWidth()-16,count=0,left=w,right=0,top=100000,bottom=0,first=0;
        for(int i=0;i<a.length;i++)if(a[i]!=b[i]){
            if(count++==0)first=i;
            left=Math.min(left,i%w);right=Math.max(right,i%w);
            top=Math.min(top,i/w);bottom=Math.max(bottom,i/w);
        }
        if(count>0)throw new AssertionError(label+" "+count+" pixels from "+left+","+top+" to "+right+","+bottom+
            ": "+Integer.toHexString(a[first])+" -> "+Integer.toHexString(b[first]));
    }
    void run()throws Exception{
        Activity host=probe.startActivitySync(new Intent().setClassName(probe.getTargetContext().getPackageName(),
            "cn.qingyue.pdf.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            ui(()->{
                doc=NoteDocument.create("blank","A4");
                // A non-terminal page has no timed "swipe to add" overlay to obscure ink pixels.
                doc.addPage();doc.selectPage(0);
                canvas=NoteCanvasView.scratchpad(host,doc,new NoteBenchmark.Host());
                canvas.setHorizontalPages(true);canvas.setMotionEnabled(false);
                dialog=new Dialog(host);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                dialog.setContentView(canvas);dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.WHITE));
                dialog.show();dialog.getWindow().setLayout(720,582);
                return null;
            });
            SystemClock.sleep(420);
            ui(()->{
                canvas.fit();canvas.setTool("pen",0xffee2666,14,true);InkOptions.bind(canvas);
                NibCheck.run(canvas,(condition,name)->{
                    if(!condition)throw new AssertionError(name);
                    System.out.println("PASS "+name);
                },
                        canvas.getWidth()*.53f,canvas.getHeight()*.46f);
                if(!doc.items().isEmpty())throw new AssertionError("Nib fixture must leave a blank page");
                // Run erasure on a blank page before filling this same viewport with the benchmark strokes.
                for(int i=0;i<328;i++)NoteBenchmark.ink(doc,i);
                return null;
            });
            int[] original=check("pressure ink",()->canvas.fit());
            int[] added=check("appended line",()->doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.STROKE,
                    0xffda3026,6,new double[]{100,149,492,171},"")));
            int[] marker=check("marker below ink",()->doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.STROKE,
                    0x55ffcf19,22,new double[]{95,152,510,175},"")));
            if(Arrays.equals(original,added)||Arrays.equals(added,marker))throw new AssertionError("new strokes invisible");
            int[] undo=check("undo",()->doc.undo());
            equal("undo",added,undo);
            int[] redo=check("redo",()->doc.redo());
            equal("redo",marker,redo);
            int[] night=check("dark ink",()->canvas.setNightPageDisplay(true));
            int[] zoom=check("zoom",()->canvas.setZoomPercent(150));
            int[] cleared=check("clear",()->doc.clearPage());
            if(Arrays.equals(marker,night)||Arrays.equals(night,zoom)||Arrays.equals(zoom,cleared))
                throw new AssertionError("cache hid a viewport or content change");
            ui(()->{
                canvas.dispose();
                doc=NoteDocument.create("blank","infinite");
                canvas=NoteCanvasView.scratchpad(host,doc,new NoteBenchmark.Host());
                dialog.setContentView(canvas);
                canvas.setMotionEnabled(false);
                InkOptions.bind(canvas);
                return null;
            });
            probe.waitForIdleSync();
            ui(()->{
                if(canvas.getWidth()==0)throw new AssertionError("Infinite canvas not laid out");
                canvas.setTool("pen",0xff4422bb,10,true);
                NibCheck.run(canvas,(ok,name)->{
                    if(!ok)throw new AssertionError("Infinite "+name);
                    System.out.println("PASS infinite "+name);
                },canvas.getWidth()*.48f,canvas.getHeight()*.45f);
                return null;
            });
        }finally{
            ui(()->{if(canvas!=null)canvas.dispose();if(dialog!=null)dialog.dismiss();return null;});
        }
    }
}
