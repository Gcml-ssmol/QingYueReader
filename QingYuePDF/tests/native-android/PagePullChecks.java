package cn.qingyue.pdf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.graphics.pdf.PdfDocument;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import java.util.concurrent.Executors;

public final class PagePullChecks {
    static File dir = new File("/data/local/tmp/qy176r38");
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
    static int failures;
    static void check(boolean result, String label) {
        if (!result) failures++;
        System.out.println((result ? "PASS " : "FAIL ") + label);
    }
    static class Fixture implements NoteCanvasView.Host {
        final NoteDocument doc;
        final NoteCanvasView view;
        final float density;
        final boolean horizontal;
        final String axis;
        int added;
        Fixture(boolean horizontal, String size) {
            this.horizontal=horizontal;
            axis=horizontal?"left":"up";
            doc=NoteDocument.create("blank",size);
            view=new NoteCanvasView(new TestContext(),doc,UUID.randomUUID().toString(),this);
            inputTarget=view;
            density=view.getResources().getDisplayMetrics().density;
            view.setMotionEnabled(false);
            view.setHorizontalPages(horizontal);
            view.layout(0,0,Math.round(440*density),Math.round(680*density));
            view.setTool("pen",0xff223344,2,true);
            view.fit();
        }
        public void changed() {} public void saveStateChanged(boolean saving,String error){if(error!=null)throw new AssertionError(error);} public void pageAdded(int page){added++;}
        public void pageAdded() { added++; }
        public void error(String message) { throw new AssertionError(message); }
        void at(int action,float travel,int tool) {
            float x=horizontal ? 340-travel : 220;
            float y=horizontal ? 340 : 450-travel;
            event(action,tool,action==0?1500:45,y*density,x*density);
        }
        void pull(float dp, int tool,int end) {
            at(0,0,tool);
            for (int i=1;i<=8;i++) at(2,dp*i/8,tool);
            at(end,dp,tool);
        }
        android.graphics.Bitmap draw() {
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(view.getWidth(),view.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
            view.draw(new android.graphics.Canvas(image));
            return image;
        }
        void saveFrame(android.graphics.Bitmap bmp, String state) throws Exception {
            try(FileOutputStream out=new FileOutputStream(new File(dir,axis+"-"+state+".png"))){
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
            }
        }
        int newPaper(android.graphics.Bitmap bmp) {
            int end=horizontal?bmp.getWidth():bmp.getHeight();
            int cross=Math.round((horizontal?180:86)*density);
            int paper=AppColors.PAPER;
            int i=end;
            while(i>0&&(horizontal?bmp.getPixel(i-1,cross):bmp.getPixel(cross,i-1))==paper)i--;
            return Math.round((end-i)/density);
        }
        int inkPos(android.graphics.Bitmap bmp) {
            int cross=Math.round((horizontal?340:220)*density);
            int end=horizontal?bmp.getWidth():bmp.getHeight();
            for(int i=0;i<end;i++) {
                int color=horizontal?bmp.getPixel(i,cross):bmp.getPixel(cross,i);
                if(android.graphics.Color.blue(color)<160&&android.graphics.Color.red(color)<100)return Math.round(i/density);
            }
            return -1;
        }
        void swipe(int action,float travel,int sign) {
            event(action,finger,action==0?1300:40,295*density,((sign>0 ? 350 : 90)-travel*sign)*density);
        }
        void stroke(float x, int color) {
            view.setTool("pen",color,8,true);
            event(0,pen,1500,220*density,x*density);
            for(int i=1;i<=8;i++)event(2,pen,15,(220+i*18)*density,x*density);
            event(1,pen,15,364*density,x*density);
        }
        int findInk(android.graphics.Bitmap b,boolean red){
            int y=Math.round(302*density);
            for (int x=0;x<b.getWidth();x++){
                int c=b.getPixel(x,y),r=android.graphics.Color.red(c),bl=android.graphics.Color.blue(c);
                if(red?r-bl>100:bl-r>100)return Math.round(x/density);
            }
            return -1;
        }
        void setupPair() {
            stroke(365,0xffcc1111);
            view.addPage();
            stroke(75,0xff1144cc);
            view.selectPage(0);
            view.setMotionEnabled(true);
            added=0;
        }
        void pairFrames(int sign) throws Exception {
            String mode=sign>0?"forward":"back";
            int start=sign>0?0:1;
            boolean fromRed=sign>0;
            android.graphics.Bitmap initial=draw();
            int home=findInk(initial,fromRed);
            check(home>=0 && findInk(initial,!fromRed)==-1,mode+" starts with only the current page ink");
            swipe(0,0,sign);swipe(2,115,sign);
            android.graphics.Bitmap early=draw();
            swipe(2,165,sign);
            android.graphics.Bitmap ready=draw();
            int a=findInk(early,!fromRed), b=findInk(ready,!fromRed);
            int src=findInk(ready,fromRed);
            check(a>=0&&b>=0,mode+" neighbor ink is rendered before release");
            check(Math.abs(a-b-sign*50)<=3,mode+" neighboring ink tracks additional 50dp");
            check(Math.abs(home-src-sign*158)<=4,mode+" original ink tracks the finger");
            check(doc.currentPage()==start&&doc.pageCount()==2&&added==0,mode+" preview keeps page selection and count");
            swipe(1,165,sign);
            android.graphics.Bitmap release=draw();
            int first=findInk(release,!fromRed), oldFirst=findInk(release,fromRed);
            check(first==b&&oldFirst==src,mode+" release frame is exactly aligned on both pages");
            android.os.SystemClock.sleep(55);
            android.graphics.Bitmap middle=draw();
            android.os.SystemClock.sleep(300);
            android.graphics.Bitmap settled=draw();
            int mid=findInk(middle,!fromRed), end=findInk(settled,!fromRed);
            System.out.println("TRACE "+mode+" from="+home+"/"+src+"/"+oldFirst+" incoming="+a+"/"+b+"/"+first+"/"+mid+"/"+end);
            check(mid>=0&&(first-mid)*sign>0&&(mid-end)*sign>0,mode+" incoming ink advances toward final resting position");
            check(Math.abs(end-(sign>0?75:365))<8&&findInk(settled,fromRed)<0,mode+" settles on the correct existing ink");
            check(doc.currentPage()==1-start&&doc.pageCount()==2&&added==0&&doc.pageItems(0).size()==1&&doc.pageItems(1).size()==1,mode+" moves one page without creation or ink loss");
            saveFrame(initial,mode+"-start");saveFrame(early,mode+"-drag");saveFrame(ready,mode+"-ready");
            saveFrame(release,mode+"-release");saveFrame(middle,mode+"-mid");saveFrame(settled,mode+"-done");
            initial.recycle();early.recycle();ready.recycle();release.recycle();middle.recycle();settled.recycle();
        }
        void savedZoom() throws Exception {
            stroke(365,0xffcc1111);
            view.addPage();
            view.setZoomPercent(220);
            stroke(75,0xff1144cc);
            view.selectPage(0);
            view.setMotionEnabled(true);
            swipe(0,0,1);swipe(2,160,1);
            android.graphics.Bitmap dragged=draw();
            int pre=findInk(dragged,false);
            check(pre>0&&doc.currentPage()==0&&view.zoomPercent()==100,"neighbor preview uses its saved magnification while the original keeps its own");
            swipe(1,160,1);
            android.graphics.Bitmap released=draw();
            check(pre==findInk(released,false),"asymmetric zoom does not cause a release jump");
            android.os.SystemClock.sleep(300);
            android.graphics.Bitmap done=draw();
            check(view.zoomPercent()==220&&Math.abs(findInk(done,false)-75)<8,"the target keeps both saved ink position and 220 percent zoom");
            dragged.recycle();released.recycle();done.recycle();
            view.dispose();
        }

        void pair() throws Exception {
            setupPair();
            pairFrames(1);
            pairFrames(-1);
            android.graphics.Bitmap before=draw();
            int origin=findInk(before,true);
            swipe(0,0,1);swipe(2,78,1);
            android.graphics.Bitmap shortDrag=draw();
            swipe(1,78,1);
            android.graphics.Bitmap released=draw();
            android.os.SystemClock.sleep(45);
            android.graphics.Bitmap returning=draw();
            android.os.SystemClock.sleep(300);
            android.graphics.Bitmap rest=draw();
            int begin=findInk(shortDrag,true), halfway=findInk(returning,true);
            check(begin<origin-40&&findInk(released,true)==begin,"short horizontal drag begins return at release frame");
            check(halfway>begin&&halfway<origin,"short drag has an intermediate rebound frame");
            check(findInk(rest,true)==origin&&doc.currentPage()==0,"short drag returns to the original page");
            before.recycle();shortDrag.recycle();released.recycle();returning.recycle();rest.recycle();
            swipe(0,0,1);swipe(2,169,1);swipe(2,47,1);swipe(1,47,1);
            draw().recycle();android.os.SystemClock.sleep(300);
            android.graphics.Bitmap reversed=draw();
            check(findInk(reversed,true)==origin&&doc.currentPage()==0,"retracting an armed turn cancels it");
            reversed.recycle();
            swipe(0,0,1);swipe(2,150,1);swipe(3,150,1);
            draw().recycle();android.os.SystemClock.sleep(300);
            android.graphics.Bitmap cancelled=draw();
            check(findInk(cancelled,true)==origin&&doc.currentPage()==0,"OS cancellation never changes pages");
            cancelled.recycle();
            view.setMotionEnabled(false);
            view.setZoomPercent(250);
            swipe(0,0,1);swipe(2,125,1);
            android.graphics.Bitmap zoom=draw();
            check(findInk(zoom,false)<0 && doc.currentPage()==0,"zoomed page consumes drag before revealing the neighbor");
            swipe(1,125,1);
            check(doc.currentPage()==0&&view.zoomPercent()==250,"ordinary zoomed pan does not turn");
            zoom.recycle();
            view.fit();
            view.setReadOnly(true);
            swipe(0,0,1);swipe(2,155,1);
            android.graphics.Bitmap ro=draw();
            check(findInk(ro,false)>0,"read-only navigation still previews real adjacent ink");
            swipe(1,155,1);
            android.graphics.Bitmap finalFrame=draw();
            check(doc.currentPage()==1&&findInk(finalFrame,false)>0&&findInk(finalFrame,true)<0,"disabled motion lands on the adjacent page immediately");
            check(added==0&&doc.pageCount()==2,"all regular horizontal navigation leaves the page count unchanged");
            ro.recycle();finalFrame.recycle();
            view.dispose();
        }

        void frames() throws Exception {
            view.setMotionEnabled(true);
            String original=doc.pageToken(0);
            draw().recycle();
            pull(145,pen,1);
            android.graphics.Bitmap base=draw();
            int origin=inkPos(base);saveFrame(base,"initial");
            check(origin>145&&doc.items().size()==1,axis+" original ink on page");
            at(0,0,finger);at(2,76,finger);
            android.graphics.Bitmap shortFrame=draw();
            at(1,76,finger);
            android.graphics.Bitmap bounceStart=draw();
            android.os.SystemClock.sleep(38);
            android.graphics.Bitmap bounceMid=draw();
            android.os.SystemClock.sleep(210);
            android.graphics.Bitmap bounceEnd=draw();
            int shortWidth=newPaper(shortFrame), bounceWidth=newPaper(bounceMid);
            System.out.println("TRACE "+axis+" short="+shortWidth+" release="+newPaper(bounceStart)+" rebound="+bounceWidth+" rest="+newPaper(bounceEnd));
            check(shortWidth>20,axis+" short pull shows part of blank paper");
            check(newPaper(bounceStart)==shortWidth&&inkPos(bounceStart)==inkPos(shortFrame),axis+" bounce begins from current frame");
            check(bounceWidth>0&&bounceWidth<shortWidth,axis+" short pull animates back");
            check(newPaper(bounceEnd)==0&&inkPos(bounceEnd)==origin&&doc.pageCount()==1&&added==0,axis+" bounce restores original without insertion");
            saveFrame(shortFrame,"short");saveFrame(bounceMid,"bounce");saveFrame(bounceEnd,"rest");
            shortFrame.recycle();bounceStart.recycle();bounceMid.recycle();bounceEnd.recycle();base.recycle();
            at(0,0,finger);at(2,45,finger);
            android.graphics.Bitmap early=draw();
            at(2,90,finger);
            android.graphics.Bitmap preview=draw();
            at(2,135,finger);
            android.graphics.Bitmap ready=draw();
            check(doc.pageCount()==1&&added==0,axis+" dragging does not mutate document");
            at(1,135,finger);
            android.graphics.Bitmap released=draw();
            android.os.SystemClock.sleep(50);
            android.graphics.Bitmap middle=draw();
            android.os.SystemClock.sleep(300);
            android.graphics.Bitmap settled=draw();
            int a=newPaper(early), b=newPaper(preview), c=newPaper(ready), d=newPaper(released), e=newPaper(middle);
            System.out.println("TRACE "+axis+" finger=45/90/135 newPaper="+a+"/"+b+"/"+c+" released="+d+" middle="+e+" oldInk="+origin+"/"+inkPos(early)+"/"+inkPos(preview)+"/"+inkPos(ready)+"/"+inkPos(released));
            check(a>0&&b>a&&c>b,axis+" new paper follows drag through three positions");
            check(Math.abs(b-a-45)<=2&&Math.abs(c-b-45)<=2,axis+" added visible distance matches finger delta");
            check(Math.abs(inkPos(ready)-origin+128)<=3,axis+" old paper moves with finger");
            check(c==d&&inkPos(ready)==inkPos(released),axis+" first released frame stays aligned with both pages");
            check(e>d&&e<(horizontal?440:680),axis+" intermediate frame advances toward new page");
            if(!view.save()) throw new AssertionError("durability"); check(doc.pageCount()==2&&added==1,axis+" release appends exactly once");
            check(doc.currentPage()==1&&view.visiblePage()==1&&doc.items().isEmpty(),axis+" new page is focused and blank");
            check(doc.pageToken(0).equals(original)&&doc.pageItems(0).size()==1,axis+" original page retains ink and identity");
            check(inkPos(settled)<0&&settled.getPixel(settled.getWidth()/2,settled.getHeight()/2)==AppColors.PAPER,axis+" old ink leaves the viewport on completion");
            saveFrame(early,"early");saveFrame(preview,"preview");saveFrame(ready,"ready");saveFrame(released,"released");saveFrame(middle,"middle");saveFrame(settled,"settled");
            early.recycle();preview.recycle();ready.recycle();released.recycle();middle.recycle();settled.recycle();
            view.dispose();
        }
        void noMotion() throws Exception {
            draw().recycle();
            pull(145,pen,1);
            at(0,0,finger);at(2,135,finger);
            android.graphics.Bitmap live=draw();
            check(newPaper(live)>0,axis+" direct manipulation still works with transitions disabled");
            at(1,135,finger);
            android.graphics.Bitmap first=draw();
            android.os.SystemClock.sleep(300);
            android.graphics.Bitmap after=draw();
            if(!view.save()) throw new AssertionError("durability"); check(first.sameAs(after)&&inkPos(first)<0&&doc.pageCount()==2&&added==1,axis+" disabled animations land immediately");
            live.recycle();first.recycle();after.recycle();view.dispose();
        }

        void run() throws Exception {
            String original=doc.pageToken(0);
            android.graphics.Bitmap start=draw();

            pull(35,finger,1);
            android.graphics.Bitmap cancelled=draw();
            check(!start.sameAs(cancelled),axis+" end-of-document hint is shown on arrival and dismisses on touch");
            start.recycle();cancelled.recycle();
            check(doc.pageCount()==1&&added==0,axis+" short pull cancels");
            pull(135,finger,3);
            check(doc.pageCount()==1&&added==0,axis+" ACTION_CANCEL abandons long pull");
            at(0,0,finger);at(2,60,finger);at(2,135,finger);at(2,18,finger);at(1,18,finger);
            check(doc.pageCount()==1&&added==0,axis+" reverse before release cancels addition");
            view.setReadOnly(true);
            pull(165,finger,1);
            check(doc.pageCount()==1&&added==0,axis+" read-only blocks appending");
            view.setReadOnly(false);
            at(0,0,finger);at(2,135,finger);
            float x=(horizontal?205:220)*density, y=(horizontal?340:315)*density;
            event(5|1<<8,finger,40,y,x,x+70*density);
            event(6|1<<8,finger,60,y,x,x+70*density);
            at(1,135,finger);
            check(doc.pageCount()==1&&added==0,axis+" second finger cancels a primed pull");
            pull(145,pen,1);
            check(doc.pageCount()==1&&doc.items().size()==1,axis+" stylus stroke is ink only");
            android.graphics.Bitmap base=draw();
            at(0,0,finger);
            at(2,22,finger);at(2,42,finger);
            android.graphics.Bitmap preview=draw();

            check(!base.sameAs(preview),axis+" visible directional hint during short pull");
            at(2,68,finger);at(2,90,finger);at(2,116,finger);at(2,135,finger);
            android.graphics.Bitmap ready=draw();

            check(!preview.sameAs(ready),axis+" hint changes when ready");
            base.recycle();preview.recycle();ready.recycle();
            check(doc.pageCount()==1&&added==0,axis+" no early insertion before finger release");
            at(1,135,finger);
            if(!view.save()) throw new AssertionError("durability"); check(doc.pageCount()==2&&added==1,axis+" 135dp finger pull appends exactly one page with pen tool selected");
            check(doc.currentPage()==1&&view.visiblePage()==1&&doc.items().isEmpty(),axis+" new page is blank and focused");
            check(doc.pageToken(0).equals(original)&&doc.pageItems(0).size()==1,axis+" ink and identity remain on original first page");
            if(doc.pageCount()==2){
                view.selectPage(0);
                pull(145,finger,1);
                if(!view.save()) throw new AssertionError("durability"); check(doc.pageCount()==2&&added==1,axis+" normal forward navigation does not append");
                view.selectPage(1);
                view.setTool("hand",0xff223344,2,true);
                pull(220,finger,1);
                if(!view.save()) throw new AssertionError("durability"); check(doc.pageCount()==3&&added==2&&doc.currentPage()==2,axis+" hand mode long pull only adds one further page");
            }
            view.dispose();
        }
    }
    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{e.printStackTrace();System.exit(1);});
        Looper.prepareMainLooper();
        if(android.graphics.Typeface.DEFAULT==null)android.graphics.Typeface.class.getMethod("loadPreinstalledSystemFontMap").invoke(null);
        runChecks();
        System.exit(failures==0?0:1);
    }
    static void runChecks() throws Exception {
        failures=0;
        new Fixture(true,"A4").pair();
        new Fixture(true,"A4").savedZoom();
        for(boolean horizontal:new boolean[]{false,true}) {
            new Fixture(horizontal,"A4").frames();
            new Fixture(horizontal,"A4").noMotion();
            new Fixture(horizontal,"A4").run();
            Fixture fingerDraw=new Fixture(horizontal,"A4");
            fingerDraw.view.setTool("pen",0xff223344,2,false);
            fingerDraw.pull(165,finger,1);
            check(fingerDraw.doc.pageCount()==1&&fingerDraw.doc.items().size()==1,fingerDraw.axis+" finger painting creates ink, not a new page");
            fingerDraw.view.dispose();
            Fixture infinite=new Fixture(horizontal,"infinite");
            infinite.pull(235,finger,1);
            check(infinite.doc.pageCount()==1&&infinite.added==0,infinite.axis+" infinite canvas stays continuous without new page");
            infinite.view.dispose();
        }
    }
}
