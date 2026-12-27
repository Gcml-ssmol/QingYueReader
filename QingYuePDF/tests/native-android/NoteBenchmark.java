package cn.qingyue.pdf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.res.Resources;

import android.os.Looper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Debug;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.Locale;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;

import java.util.UUID;


public final class NoteBenchmark {
    static File dir = new File("/data/local/tmp/qyperf");
    // This headless guest has no WindowManager. Supply the framework's documented resource override for the (absent) hardware menu key.
    static final class ScreenResources extends Resources {
        final int menu;
        ScreenResources(Resources system){super(system.getAssets(),system.getDisplayMetrics(),system.getConfiguration());menu=system.getIdentifier("config_overrideHasPermanentMenuKey","integer","android");}
        @Override public int getInteger(int id){return id==menu ? 2 : super.getInteger(id);}
    }
    static class TestContext extends ContextWrapper {
        final Resources res=new ScreenResources(Resources.getSystem());
        final Resources.Theme theme=res.newTheme();
        final ApplicationInfo info=new ApplicationInfo();
        TestContext(){super(null); info.targetSdkVersion=32;info.packageName="cn.qingyue.pdf";theme.applyStyle(android.R.style.Theme_Material_Light,true);}
        @Override public Context getApplicationContext(){return this;}
        @Override public Resources getResources(){return res;}
        @Override public Resources.Theme getTheme(){return theme;}
        @Override public android.content.res.AssetManager getAssets(){return res.getAssets();}
        @Override public ApplicationInfo getApplicationInfo(){return info;}
        @Override public String getPackageName(){return info.packageName;}
        @Override public String getOpPackageName(){return info.packageName;}
        @Override public Looper getMainLooper(){return Looper.getMainLooper();}
        @Override public Object getSystemService(String name){return null;}
        @Override public String getSystemServiceName(Class<?> type){return null;}
        @Override public int checkCallingOrSelfPermission(String permission){return android.content.pm.PackageManager.PERMISSION_DENIED;}
        @Override public int checkPermission(String permission,int pid,int uid){return android.content.pm.PackageManager.PERMISSION_DENIED;}
        public int getDisplayId(){return 0;}
        public int getUserId(){return 0;}
        @Override public ClassLoader getClassLoader(){return getClass().getClassLoader();}
        @Override public File getCacheDir(){return dir;}
        @Override public File getFilesDir(){return dir;}
        @Override public boolean isRestricted(){return false;}
        @Override public boolean isUiContext(){return true;}
        @Override public boolean isDeviceProtectedStorage(){return false;}
    }
    static long time=90000, down;

    static View inputTarget;
    static final int finger=MotionEvent.TOOL_TYPE_FINGER, pen=MotionEvent.TOOL_TYPE_STYLUS;
    static void event(int action,int tool,long delta,float y,float... xs){
        time+=delta; if(action==MotionEvent.ACTION_DOWN)down=time;
        MotionEvent.PointerProperties[] properties=new MotionEvent.PointerProperties[xs.length];
        MotionEvent.PointerCoords[] positions=new MotionEvent.PointerCoords[xs.length];
        for(int i=0;i<xs.length;i++){
            properties[i]=new MotionEvent.PointerProperties(); properties[i].id=2+i; properties[i].toolType=tool;
            positions[i]=new MotionEvent.PointerCoords();positions[i].x=xs[i];positions[i].y=y;positions[i].pressure=.7f;positions[i].touchMajor=8;positions[i].size=.12f;
        }
        MotionEvent e=MotionEvent.obtain(down,time,action,xs.length,properties,positions,0,0,1,1,0,0,tool==pen?InputDevice.SOURCE_STYLUS:InputDevice.SOURCE_TOUCHSCREEN,0);
        try {inputTarget.onTouchEvent(e);} finally { e.recycle(); }
    }

    static class Host implements NoteCanvasView.Host {
        public void changed(){}
        public void pageAdded(){}
        public void pageAdded(int index){}
        public void pageChanged(){}
        public void gestureUndone(){}
        public void viewportPageChanged(int page){}
        public void viewportSettled(){}
        public void readingScrolled(){}
        public void saveStateChanged(boolean saving,String error){if(error!=null)error(error);}
        public void error(String message){throw new AssertionError(message);}
    }
    interface Job {void run(int round)throws Exception;}
    static void measure(String name,int runs,Job job)throws Exception{
        long[] ns=new long[runs];
        for(int i=0;i<runs;i++){
            long start=System.nanoTime();job.run(i);ns[i]=System.nanoTime()-start;
        }
        Arrays.sort(ns);
        long sum=0;for(long ticks:ns)sum+=ticks;
        System.out.printf(Locale.US,"TIME %s n=%d p50_ms=%.4f p95_ms=%.4f max_ms=%.4f sum_ms=%.4f%n",
                name,runs,ns[(runs-1)/2]/1e6,ns[(int)Math.ceil(.95*runs)-1]/1e6,ns[runs-1]/1e6,sum/1e6);
    }
    static void memory(String name){
        Runtime rt=Runtime.getRuntime();
        System.out.println("MEM "+name+" java_kib="+(rt.totalMemory()-rt.freeMemory())/1024+
                " native_kib="+Debug.getNativeHeapAllocatedSize()/1024+" pss_kib="+Debug.getPss());
    }
    static void collect(){System.gc();SystemClock.sleep(60);System.gc();SystemClock.sleep(60);}
    static void require(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static void ink(NoteDocument doc,int n){
        double[] xy=new double[48];float[] factors=new float[24];
        for(int j=0;j<24;j++){
            xy[2*j]=20+(n%6)*92+j*3.6;
            xy[2*j+1]=20+(n/6)*13+Math.sin(j*.7)*4.5;
            factors[j]=(float)(.78+.12*Math.cos(j*.31));
        }
        doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.STROKE,0xff161617,1.8f,xy,"","",factors,NoteDocument.STYLE_PEN));
    }
    // Android's hardware display-list recording time, excluding GPU submission and presentation.
    static final class Recorder29 {
        static void run(NoteCanvasView view,int width,int height)throws Exception{
            android.graphics.RenderNode list=new android.graphics.RenderNode("Dense ink recording");
            list.setPosition(0,0,width,height);
            Job record=i->{
                Canvas target=list.beginRecording();
                try{view.draw(target);}finally{list.endRecording();}
                require(list.hasDisplayList(),"no display list");
            };
            try{
                for(int i=0;i<6;i++)record.run(i);
                measure("record328",80,record);
                time=SystemClock.uptimeMillis();
                event(0,pen,24,540,200);
                try{
                    measure("record328_with_live_input",32,i->{
                        event(2,pen,4,540+(float)Math.sin(i*.44)*26,200+i*12);
                        record.run(i);
                    });
                }finally{event(3,pen,4,540,572);}
            }finally{list.discardDisplayList();}
        }
    }
    static void run()throws Exception{
        TestContext context=new TestContext();
        String id="benchmark_"+UUID.randomUUID().toString();
        NoteDocument doc=NoteDocument.create("blank","A4");
        NoteCanvasView view=new NoteCanvasView(context,doc,id,new Host());
        inputTarget=view;
        view.setHorizontalPages(true);view.setMotionEnabled(false);view.setTool("pen",0xff191a1b,2,true);
        final int width=760,height=1080;
        view.layout(0,0,width,height);
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Canvas target=new Canvas(image);
        float density=context.getResources().getDisplayMetrics().density;
        System.out.println("DEVICE sdk="+android.os.Build.VERSION.SDK_INT+" abi="+android.os.Build.SUPPORTED_ABIS[0]+
                " density="+density+" java_limit_mib="+Runtime.getRuntime().maxMemory()/1048576);
        System.out.println("FIXTURE 500 pages, 8 pressure strokes/page, 320 extra on first, 24 points/stroke, 103680 points, 760x1080 software bitmap");
        collect();memory("empty");
        for(int i=0;i<500;i++){
            if(i>0)doc.addPage();
            for(int j=0;j<(i==0?328:8);j++)ink(doc,j);
        }
        doc.selectPage(0);
        view.fit();
        view.draw(target);
        require(view.save(),"initial save");
        NoteStore.load(context,id);
        File noteDir=new File(new File(dir,"notes"),id);
        long bytes=0;for(File file:noteDir.listFiles())bytes+=file.length();
        System.out.println("DISK bytes="+bytes);
        collect();memory("loaded");
        measure("copy500",100,i->require(view.snapshot().pageCount()==500,"snapshot count"));
        measure("load500",5,i->{
            NoteDocument reopened=NoteStore.load(context,id);
            require(reopened.pageCount()==500&&reopened.pageItems(0).size()==328&&reopened.pageItems(499).size()==8,"load content");
            require(reopened.pageItems(0).get(0).pressures!=null,"pressure sidecar");
        });
        measure("sync_write500",5,i->{
            view.setZoomPercent(101+i);
            require(view.save(),"flush");
        });
        view.fit();view.save();
        for(int i=0;i<4;i++)view.draw(target);
        measure("dense_draw328",16,i->view.draw(target));
        if(android.os.Build.VERSION.SDK_INT>=29)Recorder29.run(view,width,height);
        require(doc.pageItems(0).size()==328,"cancelled preview changed note");
        collect();
        time=SystemClock.uptimeMillis();
        measure("pen_24_samples",12,i->{
            event(0,pen,24,540,200);
            for(int j=1;j<23;j++)event(2,pen,4,540+(float)Math.sin(j*.44+i)*26,200+j*13);
            event(1,pen,4,540,200+23*13);
        });
        measure("pen_barrier",1,i->require(view.save(),"pen flush"));
        require(NoteStore.load(context,id).pageItems(0).size()==340,"pen persisted");
        view.selectPage(1);view.fit();view.save();
        collect();
        long start=System.nanoTime();
        measure("swipe_existing",20,i->{
            event(0,finger,50,540,600);
            for(int j=1;j<=5;j++)event(2,finger,12,540,600-j*38*density);
            event(1,finger,12,540,600-190*density);
            require(doc.currentPage()==i+2,"swipe position "+doc.currentPage()+" expected "+(i+2));
        });
        measure("swipe_barrier",1,i->require(view.save(),"swipe flush"));
        System.out.printf(Locale.US,"TOTAL swipe_and_flush_ms=%.4f%n",(System.nanoTime()-start)/1e6);
        NoteDocument finalDoc=NoteStore.load(context,id);
        require(finalDoc.pageCount()==500&&finalDoc.currentPage()==21&&finalDoc.pageItems(0).size()==340,"final page and ink");
        memory("after_turns");collect();memory("settled");
        view.dispose();
        image.recycle();
        NoteStore.delete(context,id);
        System.out.println("PASS fixture validated, final page 22, 340 strokes on first page");
    }
    public static void main(String[] args){
        try{
            Looper.prepareMainLooper();
            if(android.graphics.Typeface.DEFAULT==null)android.graphics.Typeface.class.getMethod("loadPreinstalledSystemFontMap").invoke(null);
            run();
            System.exit(0);
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
