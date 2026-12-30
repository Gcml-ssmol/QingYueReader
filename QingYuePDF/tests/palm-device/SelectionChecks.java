package cn.qingyue.pdf;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Runs in a framework process on throwaway PDF/notes, with real Views and multiple input tools. */
public final class SelectionChecks extends Instrumentation {
    private static final String TARGET="cn.qingyue.pdf.preview";
    private static final int DOWN=MotionEvent.ACTION_DOWN,MOVE=MotionEvent.ACTION_MOVE,UP=MotionEvent.ACTION_UP;
    private static final int PEN=MotionEvent.TOOL_TYPE_STYLUS,FINGER=MotionEvent.TOOL_TYPE_FINGER;
    private final StringBuilder checks=new StringBuilder();
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final String id=UUID.randomUUID().toString();
    private File dir,pdf;
    private Activity host;
    private Dialog dialog;
    private FrameLayout frame;
    private PdfReaderView reader;
    private ReaderActions actions;
    private ReaderSourceLink source;
    private NoteCanvasView note;
    private long down;
    private int count;
    private float density;

    private <T> T ui(Callable<T> action)throws Exception{
        FutureTask<T> task=new FutureTask<>(action);runOnMainSync(task);return task.get(12,TimeUnit.SECONDS);
    }
    private void ok(boolean yes,String message){
        if(!yes)throw new AssertionError(message);checks.append("PASS ").append(message).append('\n');count++;
    }
    private void until(Callable<Boolean> check,String description)throws Exception{
        long deadline=SystemClock.uptimeMillis()+18000;
        while(!ui(check)){
            if(SystemClock.uptimeMillis()>=deadline)throw new AssertionError("Timeout: "+description+" ("+ui(()->selected())+")");
            SystemClock.sleep(45);
        }
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            if(!TARGET.equals(getTargetContext().getPackageName()))throw new IllegalStateException("Preview required");
            dir=new File(getTargetContext().getCacheDir(),"selection-"+id);
            if(!dir.mkdir())throw new IOException("No fixture folder");
            density=getTargetContext().getResources().getDisplayMetrics().density;
            pdf=new File(dir,"selection.pdf");fixture(pdf);
            host=startActivitySync(new Intent().setClassName(TARGET,"cn.qingyue.pdf.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            ui(()->{
                frame=new FrameLayout(host);
                reader=new PdfReaderView(host,pdf,dir,id,4,0,io,new PdfReaderView.Host(){
                    public void changed(int page){}
                    public void readingScrolled(){}
                    public void colorPicked(int color){}
                    public void error(String message){Log.w("TextQA",message);}
                });
                frame.addView(reader,new FrameLayout.LayoutParams(-1,-1));
                dialog=new Dialog(host);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                dialog.setContentView(frame);dialog.show();dialog.getWindow().setLayout(dp(626),dp(605));
                actions=new ReaderActions(host,reader,pdf,dir,id,"Selection",4);
                actions.setSourceConsumer(link->source=link);
                return null;
            });
            until(()->reader.ready()&&actions.metadataWritable(),"document and metadata");
            pdfChecks();
            noteChecks(false);noteChecks(true);
            code=Activity.RESULT_OK;
        }catch(Throwable error){result.putString("failure",Log.getStackTraceString(error));}
        finally{
            try{
                ui(()->{
                    if(note!=null)note.releaseAfterSave();
                    if(actions!=null)actions.close();
                    if(reader!=null)reader.dispose();
                    if(dialog!=null)dialog.dismiss();
                    return null;
                });
                if(actions!=null)actions.awaitClosed();
                io.shutdown();
                if(io.awaitTermination(7,TimeUnit.SECONDS)&&dir!=null)clean(dir);
            }catch(Exception failure){result.putString("cleanup",failure.toString());code=Activity.RESULT_CANCELED;}
        }
        result.putString("checks",checks.toString());result.putInt("total",count);finish(code,result);
    }
    private void clean(File file)throws IOException{
        File[] children=file.listFiles();
        if(children!=null)for(File f:children){
            if(!f.getCanonicalPath().startsWith(dir.getCanonicalPath()+File.separator))throw new IOException("Fixture escaped");
            clean(f);
        }
        if(file.exists()&&!file.delete())throw new IOException("Could not delete fixture");
    }
    private int dp(float value){return Math.round(value*density);}
    private String selected(){return reader==null||reader.textSelection()==null?"":reader.textSelection().text;}
    private String clip()throws Exception{
        return ui(()->{
            ClipboardManager clipboard=(ClipboardManager)host.getSystemService(Context.CLIPBOARD_SERVICE);
            return clipboard.hasPrimaryClip()?String.valueOf(clipboard.getPrimaryClip().getItemAt(0).getText()):"";
        });
    }
    private View find(View root,String label){
        if(root instanceof TextView&&label.contentEquals(((TextView)root).getText()))return root;
        if(root instanceof ViewGroup){
            ViewGroup panel=(ViewGroup)root;
            for(int i=0;i<panel.getChildCount();i++){View child=find(panel.getChildAt(i),label);if(child!=null)return child;}
        }
        return null;
    }
    private void click(String title)throws Exception{
        until(()->find(frame,title)!=null,"Button "+title);
        ui(()->{if(!find(frame,title).performClick())throw new AssertionError(title);return null;});
    }
    private float x(float point){return reader.selectionLeft()+point*reader.selectionWidth()/600;}
    private float y(int page,float point){return reader.selectionTop(page)+point*reader.selectionWidth()/600;}
    private void send(View view,int a,int tool,float x,float y,boolean palm){
        long now=SystemClock.uptimeMillis();if(a==DOWN)down=now;
        MotionEvent.PointerProperties pp=new MotionEvent.PointerProperties();pp.id=7;pp.toolType=tool;
        MotionEvent.PointerCoords xy=new MotionEvent.PointerCoords();xy.x=x;xy.y=y;xy.pressure=1;
        xy.touchMajor=xy.touchMinor=palm?dp(69):dp(5);xy.size=palm?.91f:.04f;
        MotionEvent event=MotionEvent.obtain(down,now,a,1,new MotionEvent.PointerProperties[]{pp},
                new MotionEvent.PointerCoords[]{xy},0,0,1,1,8,0,tool==PEN?InputDevice.SOURCE_STYLUS:InputDevice.SOURCE_TOUCHSCREEN,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    private void pdf(int a,int tool,float x,int page,float y)throws Exception{
        ui(()->{send(reader,a,tool,x(x),y(page,y),false);return null;});
    }
    private void tap(int tool,float x,int page,float y)throws Exception{pdf(DOWN,tool,x,page,y);pdf(UP,tool,x,page,y);}
    private void rest(){SystemClock.sleep(ViewConfiguration.getLongPressTimeout()+110);}
    private void hold(int tool,float x,int page,float y)throws Exception{
        pdf(DOWN,tool,x,page,y);rest();pdf(UP,tool,x,page,y);
    }
    private void jump(int n)throws Exception{
        ui(()->{reader.jumpTo(n);return null;});until(()->reader.ready()&&reader.page()==n,"page "+n);
    }
    private void pdfChecks()throws Exception{
        tap(FINGER,135,0,146);rest();
        ok(!ui(()->reader.isSelectingText()),"a short tap does not select text");
        ui(()->{send(reader,DOWN,FINGER,x(136),y(0,146),true);return null;});rest();
        ui(()->{send(reader,UP,FINGER,x(136),y(0,146),true);return null;});
        ok(!ui(()->reader.isSelectingText()),"broad palm cannot start a selection");
        pdf(DOWN,FINGER,135,0,146);pdf(MOVE,FINGER,135,0,111);rest();pdf(UP,FINGER,135,0,111);
        ok(!ui(()->reader.isSelectingText()),"moving before the hold timeout keeps scrolling");
        jump(0);
        long start=SystemClock.uptimeMillis();
        hold(FINGER,131,0,144);
        until(()->!selected().isEmpty(),"first word");
        ok("library".equals(ui(()->selected())),"long finger hold selects a word and survives release during extraction: "+ui(()->selected()));
        checks.append("first hold including system timeout (ms) ").append(SystemClock.uptimeMillis()-start).append('\n');
        ok(ui(()->find(frame,"复制")!=null&&find(frame,"摘录")!=null),"contextual actions visible immediately");
        palmWithPen();
        panAndPinch();
        click("扩选");click("整句");
        ok("Quiet library time.".equals(ui(()->selected())),"sentence expansion stops at a full stop");
        click("复制");ok("Quiet library time.".equals(clip()),"clipboard gets the selected sentence");
        ok(!ui(()->reader.isSelectingText()),"copy dismisses the strip");
        hold(PEN,131,0,144);until(()->!selected().isEmpty(),"stylus hold");
        ok("library".equals(ui(()->selected())),"a pen in browse mode can select text");
        click("摘录");
        ok(source!=null&&"library".equals(source.quote)&&source.page==0&&source.y>0,"excerpt carries exact quote and source coordinates");
        ui(()->{reader.setZoomPercent(ZoomLimits.MAX_PERCENT);reader.jumpToSource(0,source);return null;});
        ok(ui(()->{
            float point=reader.selectionLeft()+source.x*reader.selectionWidth();
            return point>=0&&point<=reader.getWidth()&&reader.zoomPercent()==ZoomLimits.MAX_PERCENT&&!reader.isSelectingText()
                    &&actions.metadata().markups(0).isEmpty();
        }),"source jump reveals the quote at maximum PDF zoom without editing or entering selection mode");
        ui(()->{reader.setZoomPercent(140);reader.scrollForText(0,dp(66));return null;});
        PdfReaderView.ViewportSnapshot initial=ui(()->reader.captureViewport());
        ui(()->{actions.beginTextSelection();return null;});
        until(()->find(frame,"全页")!=null,"manual selection hint");
        PdfReaderView.ViewportSnapshot after=ui(()->reader.captureViewport());
        ok(initial.zoom==after.zoom&&initial.anchorY==after.anchorY&&initial.anchorX==after.anchorX,"manual selection does not jump or change zoom");
        key(android.view.KeyEvent.KEYCODE_A,true);
        ok(ui(()->selected().endsWith("Last words.")),"Ctrl+A also works before the first word is selected");
        ui(()->{reader.cancelTextSelection();actions.beginTextSelection();return null;});
        until(()->find(frame,"全页")!=null,"whole page available");
        click("全页");
        ok(ui(()->selected().contains("Quiet library")&&selected().endsWith("Last words.")),"whole page includes text outside the viewport");
        ui(()->{actions.handleBack();reader.setZoomPercent(100);return null;});
        jump(0);
        hold(FINGER,530,0,330);
        ok(ui(()->selected().isEmpty()),"holding blank space never selects distant text");
        ui(()->{reader.cancelTextSelection();actions.beginTextSelection();return null;});
        until(()->find(frame,"全页")!=null,"text available");
        tap(FINGER,131,0,144);until(()->"library".equals(selected()),"tap to select");
        tap(FINGER,110,0,176);
        ok("Another".equals(ui(this::selected)),"manual mode changes words with one tap: "+ui(this::selected));
        tap(PEN,131,0,144);
        ok("library".equals(ui(this::selected)),"a pen can swap words without re-entering selection");
        key(android.view.KeyEvent.KEYCODE_C,true);
        ok("library".equals(clip())&&!ui(()->reader.isSelectingText()),"Ctrl+C copies and dismisses");
        hold(FINGER,131,0,144);key(android.view.KeyEvent.KEYCODE_ESCAPE,false);
        ok(!ui(()->reader.isSelectingText()),"Escape dismisses a range");
        hold(PEN,131,0,144);
        ui(()->{reader.scrollForText(0,reader.selectionWidth()*1.36f);return null;});
        hold(FINGER,82,1,112);
        until(()->"Next".equals(selected()),"hold on a newly visible page");
        ok(ui(()->reader.textSelection().page==1),"pan to another page then hold to replace the selection");
        jump(0);
        hold(FINGER,131,0,144);until(()->"library".equals(selected()),"return to first page");
        dragAndScroll();
        scanChecks();
        typedPdf();
    }

    private void palmAndPen(int action,int stylus){
        MotionEvent.PointerProperties[] pp=new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] xy=new MotionEvent.PointerCoords[2];
        for(int i=0;i<2;i++){
            boolean tip=i==stylus;
            pp[i]=new MotionEvent.PointerProperties();pp[i].id=i==0?7:9;pp[i].toolType=tip?PEN:FINGER;
            xy[i]=new MotionEvent.PointerCoords();xy[i].x=x(tip?131:240);xy[i].y=y(0,tip?144:210);
            xy[i].pressure=1;xy[i].size=tip?.03f:.93f;xy[i].touchMajor=xy[i].touchMinor=dp(tip?3:68);
        }
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,2,pp,xy,0,0,1,1,8,0,InputDevice.SOURCE_STYLUS,0);
        try{reader.onTouchEvent(event);}finally{event.recycle();}
    }
    private void palmWithPen()throws Exception{
        int added=MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        int lifted=MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        ui(()->{
            reader.cancelTextSelection();
            send(reader,DOWN,FINGER,x(240),y(0,210),true);palmAndPen(added,1);return null;
        });
        rest();
        ui(()->{palmAndPen(lifted,1);send(reader,UP,FINGER,x(240),y(0,210),true);return null;});
        ok(ui(()->"library".equals(selected())),"a pen can select at pointer index one while a palm rests");
        ui(()->{
            reader.cancelTextSelection();
            send(reader,DOWN,PEN,x(131),y(0,144),false);
            palmAndPen(added,0);palmAndPen(MOVE,0);return null;
        });
        rest();
        ui(()->{palmAndPen(lifted,0);send(reader,UP,PEN,x(131),y(0,144),false);return null;});
        ok(ui(()->"library".equals(selected())),"an arriving palm does not steal an existing pen hold");
    }
    private void pair(int action,float distance){
        MotionEvent.PointerProperties[] pp=new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] xy=new MotionEvent.PointerCoords[2];
        for(int i=0;i<2;i++){
            pp[i]=new MotionEvent.PointerProperties();pp[i].id=i==0?7:9;pp[i].toolType=FINGER;
            xy[i]=new MotionEvent.PointerCoords();xy[i].x=dp(205+distance*i);xy[i].y=dp(298);
            xy[i].pressure=1;xy[i].size=.04f;xy[i].touchMajor=xy[i].touchMinor=dp(5);
        }
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,2,pp,xy,0,0,1,1,8,0,InputDevice.SOURCE_TOUCHSCREEN,0);
        try{reader.onTouchEvent(event);}finally{event.recycle();}
    }
    private void key(int code,boolean control)throws Exception{
        waitForIdleSync();
        ui(()->{
            long now=SystemClock.uptimeMillis();
            frame.dispatchKeyEvent(new android.view.KeyEvent(now,now,android.view.KeyEvent.ACTION_DOWN,
                    code,0,control?android.view.KeyEvent.META_CTRL_ON:0));
            return null;
        });
    }
    private void panAndPinch()throws Exception{
        float previous=ui(()->reader.selectionTop(0));
        ui(()->{
            send(reader,DOWN,FINGER,dp(201),dp(333),false);
            send(reader,MOVE,FINGER,dp(201),dp(273),false);
            send(reader,UP,FINGER,dp(201),dp(273),false);
            return null;
        });
        ok(ui(()->"library".equals(selected())&&reader.selectionTop(0)<previous-dp(30)),"pan away from the handles preserves selection");
        hold(PEN,110,0,176);
        ok(ui(()->"Another".equals(selected())),"holding another word retargets an existing selection: "+ui(()->selected()));
        hold(FINGER,132,0,143);
        ok(ui(()->"library".equals(selected())),"a new hold can move back to the original line");
        int initial=ui(()->reader.zoomPercent());
        ui(()->{
            send(reader,DOWN,FINGER,dp(205),dp(298),false);
            pair(MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),96);
            for(int i=1;i<=6;i++)pair(MOVE,96+12*i);
            pair(MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),168);
            send(reader,UP,FINGER,dp(205),dp(298),false);return null;
        });
        waitForIdleSync();
        ok(ui(()->"library".equals(selected())&&reader.zoomPercent()>initial+5&&!reader.canUndo()),"intentional pinch retains text and does not trigger undo");
        ok(ui(()->find(frame,"复制")!=null),"toolbar follows the pinch");
        key(android.view.KeyEvent.KEYCODE_A,true);
        ok(ui(()->selected().endsWith("Last words.")),"Ctrl+A selects all text on the page");
        ui(()->{reader.cancelTextSelection();reader.setZoomPercent(100);return null;});
        jump(0);
        hold(FINGER,131,0,144);until(()->"library".equals(selected()),"word after pinch");
    }
    private void dragAndScroll()throws Exception{
        ui(()->{
            ReaderDocument.Box box=reader.textSelection().boxes.get(0);
            float endX=reader.selectionLeft()+reader.selectionWidth()*box.right+dp(5);
            float endY=reader.selectionTop(0)+reader.selectionWidth()*box.bottom+dp(9);
            send(reader,DOWN,FINGER,endX,endY,false);
            send(reader,MOVE,FINGER,x(280),endY,false);
            send(reader,UP,FINGER,x(280),endY,false);
            return null;
        });
        ok("library time.".equals(ui(()->selected())),"handle follows offset from its actual knob");
        ui(()->{
            ReaderDocument.Box box=reader.textSelection().boxes.get(0);
            float startX=reader.selectionLeft()+reader.selectionWidth()*box.left-dp(5);
            float startY=reader.selectionTop(0)+reader.selectionWidth()*box.top-dp(9);
            send(reader,DOWN,FINGER,startX,startY,false);
            send(reader,MOVE,FINGER,x(85),y(0,180),false);
            send(reader,MotionEvent.ACTION_CANCEL,FINGER,x(85),y(0,180),false);return null;
        });
        ok("library time.".equals(ui(()->selected())),"cancel restores the previous handle range");
        tap(FINGER,444,0,245);
        ok(ui(()->!reader.isSelectingText()),"tap away dismisses the range without editing");
        ui(()->{reader.cancelTextSelection();return null;});
        float top=ui(()->reader.selectionTop(0));
        pdf(DOWN,FINGER,131,0,144);rest();
        ui(()->{send(reader,MOVE,FINGER,x(300),reader.getHeight()-1,false);return null;});
        SystemClock.sleep(230);
        ui(()->{send(reader,UP,FINGER,x(300),reader.getHeight()-1,false);return null;});
        float shifted=ui(()->reader.selectionTop(0));
        ok(shifted<top-dp(15),"dragging near the bottom scrolls continuously");
        SystemClock.sleep(190);
        ok(ui(()->reader.selectionTop(0))==shifted,"edge scrolling stops on release");
        ui(()->{reader.jumpTo(0,740/600f);return null;});
        waitForIdleSync();
        ok(ui(()->y(0,748)>0&&y(1,112)<reader.getHeight()),"two adjacent pages are visible");
        pdf(DOWN,FINGER,74,0,748);rest();
        pdf(MOVE,FINGER,400,1,112);pdf(UP,FINGER,400,1,112);
        until(()->reader.textSelection()!=null,"cross-page result");
        ok(ui(()->selected().contains("Last words.\nNext page starts.")),"release on the next page retains both ranges: "+ui(()->selected()));
        ok(ui(()->reader.textSelection().parts.size()==2&&reader.textSelection().page==0),"cross-page starts on the touched page");
        click("高亮");
        until(()->actions.metadata().markups().size()==2,"two markups");
        ok(ui(()->actions.metadata().markups(0).size()==1&&actions.metadata().markups(1).size()==1),"cross-page highlight is split per original page");
        ui(()->{reader.jumpTo(1);reader.setHorizontalPaging(true);return null;});
        until(()->reader.ready()&&reader.page()==1,"horizontal page");
        hold(PEN,85,1,112);until(()->!selected().isEmpty(),"horizontal word");
        ok("Next".equals(ui(()->selected())),"horizontal paging uses the displayed page coordinates");
        ui(()->{reader.setTool(PdfReaderView.TOOL_PEN,0xff222222,.006f,28,true);return null;});
        ok(!ui(()->reader.isSelectingText()),"switching tools clears selection immediately");
        hold(PEN,85,1,112);
        ok(ui(()->!reader.isSelectingText()&&reader.canUndo()),"a stationary writing pen still makes an undoable stroke");
        ui(()->{reader.setTool(PdfReaderView.TOOL_BROWSE,0xff222222,.006f,28,true);reader.setHorizontalPaging(false);return null;});
    }
    private void scanChecks()throws Exception{
        jump(2);
        ui(()->{actions.beginTextSelection();return null;});
        until(()->find(frame,"识别本页")!=null,"OCR prompt");
        ok(ui(()->selected().isEmpty()&&find(frame,"复制")==null),"scanned page asks before local recognition");
        click("识别本页");
        ui(()->{actions.handleBack();reader.jumpTo(3);return null;});
        SystemClock.sleep(330);
        ok(ui(()->!reader.isSelectingText()&&reader.page()==3&&find(frame,"复制")==null),"cancel and jump discard late OCR callbacks");
        jump(2);
        ui(()->{actions.beginTextSelection();return null;});
        click("识别本页");until(()->find(frame,"全页")!=null,"on-device OCR");
        tap(FINGER,98,2,142);
        until(()->!selected().isEmpty(),"OCR hit");
        ok(ui(()->selected().toLowerCase(Locale.ROOT).contains("river")),"OCR maps a printed word to the image: "+ui(()->selected()));
        click("复制");ok(clip().toLowerCase(Locale.ROOT).contains("river"),"recognized text reaches clipboard");
        jump(0);
        ui(()->{actions.beginTextSelection();reader.pause();return null;});
        SystemClock.sleep(190);
        ok(ui(()->!reader.isSelectingText()&&find(frame,"全页")==null),"pause removes UI and cancels pending work");
    }
    private void typedPdf()throws Exception{
        jump(0);
        String text="Example   phrase.\n第二行。";
        ui(()->{
            ReaderDocument data=actions.metadata();
            data.addTextBox(0,text,0xff242424,.1f,.40f,.035f);
            reader.setReaderDocument(data);return null;
        });
        hold(PEN,89,0,251);
        until(()->!selected().isEmpty(),"typed PDF word");
        ok(ui(()->"Example".equals(selected())),"long press on added PDF text selects within the box: "+ui(()->selected()));
        click("全选");click("复制");
        ok(text.equals(clip()),"PDF text box retains explicit newlines and spacing");
        ui(()->{actions.beginTextSelection();return null;});
        until(()->find(frame,"全页")!=null,"manual text on a mixed page");
        tap(FINGER,89,0,251);
        ok(ui(()->"Example".equals(selected())&&find(frame,"高亮")==null),"manual selection also accepts added text");
        tap(FINGER,131,0,144);until(()->"library".equals(selected()),"back to native text");
        ok(ui(()->find(frame,"高亮")!=null),"switching back to native text restores the PDF actions");
        tap(FINGER,89,0,251);
        ok(ui(()->"Example".equals(selected())),"tap from native text back to an inserted box");
        ui(()->{actions.close();reader.dispose();frame.removeAllViews();return null;});
        actions.awaitClosed();reader=null;actions=null;
        ReaderDocument saved=ReaderStore.load(dir,id);
        ok(saved.markups(0).size()==1&&saved.markups(1).size()==1,"both highlight records survive reopening storage");
    }

    private int copyButtonX()throws Exception{
        until(()->find(frame,"复制")!=null&&find(frame,"复制").getWidth()>0,"copy layout");
        return ui(()->{int[] location=new int[2];find(frame,"复制").getLocationInWindow(location);return location[0];});
    }
    private void noteChecks(boolean infinite)throws Exception{
        String title=infinite?"infinite":"paged",raw="Study   notes. Tap a word to start.\n第二行。";
        NoteDocument doc=NoteDocument.create("blank",infinite?"infinite":"A4");
        double x=infinite?-155:80,y=infinite?-64:135;
        double h=NoteTextLayout.height(raw,20,0xff121212,320);
        NoteDocument.Item item=new NoteDocument.Item(doc.newId(),NoteDocument.TEXT,0xff121212,20,
                new double[]{x,y,x+320,y+h},"",raw);
        doc.add(item);
        TextSelector[] selection=new TextSelector[1];
        ui(()->{
            note=new NoteCanvasView(host,doc,UUID.randomUUID().toString(),new NoteCanvasView.Host(){
                public void changed(){}
                public void error(String message){Log.w("TextQA",message);}
            });
            selection[0]=new TextSelector(note);note.readingInput(selection[0]);
            note.setTool("hand",0xff000000,2,true);
            frame.addView(note,new FrameLayout.LayoutParams(-1,-1));return null;
        });
        until(()->note.getWidth()>0,"note layout");
        float sx=ui(()->note.readingX(x+22)),sy=ui(()->note.readingY(0,y+11));
        ui(()->{send(note,DOWN,FINGER,sx,sy,false);return null;});rest();
        ui(()->{send(note,UP,FINGER,sx,sy,false);return null;});
        ok(ui(()->selection[0].result()!=null&&"Study".equals(selection[0].result().text)),title+" text box selects a word");
        int before=copyButtonX();
        click("整句");
        ok(before==copyButtonX(),title+" the Copy button stays in place after expanding");
        click("复制");ok("Study   notes.".equals(clip()),title+" typed sentence retains spaces");
        ui(()->{note.setReadOnly(true);send(note,DOWN,PEN,sx,sy,false);return null;});rest();
        ui(()->{send(note,UP,PEN,sx,sy,false);return null;});
        click("全选");click("复制");ok(raw.equals(clip()),title+" read-only copy keeps hard but not soft line breaks");
        ok(doc.items().size()==1&&doc.items().get(0)==item,title+" copy does not modify content");
        ui(()->{
            note.setReadOnly(false);note.setTool("select",0xff202020,2,true);
            send(note,DOWN,FINGER,sx,sy,false);send(note,MOVE,FINGER,sx+dp(20),sy,false);return null;
        });
        rest();
        ok(ui(()->!selection[0].active()),title+" moving a text frame suppresses hold");
        ui(()->{send(note,MotionEvent.ACTION_CANCEL,FINGER,sx+dp(20),sy,false);note.releaseAfterSave();frame.removeAllViews();return null;});
        note=null;
    }

    // One real PDF with two searchable pages, one raster-only page, and a blank final page.
    private static byte[] ascii(String value){return value.getBytes(StandardCharsets.US_ASCII);}
    private static byte[] stream(String dictionary,byte[] bytes)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(ascii("<< "+dictionary+" /Length "+bytes.length+" >>\nstream\n"));
        out.write(bytes);out.write(ascii("\nendstream"));return out.toByteArray();
    }
    private static void fixture(File file)throws IOException{
        ByteArrayOutputStream jpeg=new ByteArrayOutputStream();
        Bitmap bitmap=Bitmap.createBitmap(1200,1640,Bitmap.Config.ARGB_8888);
        try{
            Canvas c=new Canvas(bitmap);c.drawColor(0xffffffff);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xff080808);p.setTextSize(52);
            c.drawText("River notes for the morning.",120,300,p);
            c.drawText("A printed page for offline reading.",120,380,p);
            c.drawText("Every new day begins in the library.",120,460,p);
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,95,jpeg))throw new IOException("Raster fixture failed");
        }finally{bitmap.recycle();}
        String page="<</Type /Page /Parent 2 0 R /MediaBox [0 0 600 820] /Resources <</Font <</F1 3 0 R>> /XObject <</Im 12 0 R>>>> /Contents ";
        byte[][] objects={
            ascii("<</Type /Catalog /Pages 2 0 R>>"),
            ascii("<</Type /Pages /Kids [4 0 R 5 0 R 6 0 R 7 0 R] /Count 4>>"),
            ascii("<</Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding>>"),
            ascii(page+"8 0 R>>"),ascii(page+"9 0 R>>"),ascii(page+"10 0 R>>"),ascii(page+"11 0 R>>"),
            stream("",ascii("BT /F1 20 Tf 60 670 Td (Quiet library time.) Tj 0 -32 Td (Another line follows.) Tj 0 -573 Td (Last words.) Tj ET")),
            stream("",ascii("BT /F1 20 Tf 60 700 Td (Next page starts.) Tj ET")),
            stream("",ascii("q 600 0 0 820 0 0 cm /Im Do Q")),stream("",ascii("q Q")),
            stream("/Type /XObject /Subtype /Image /Width 1200 /Height 1640 /BitsPerComponent 8 /ColorSpace /DeviceRGB /Filter /DCTDecode",jpeg.toByteArray())
        };
        ByteArrayOutputStream all=new ByteArrayOutputStream();all.write(ascii("%PDF-1.4\n"));
        StringBuilder ref=new StringBuilder("xref\n0 "+(objects.length+1)+"\n0000000000 65535 f \n");
        for(int i=0;i<objects.length;i++){
            ref.append(String.format(Locale.US,"%010d 00000 n \n",all.size()));
            all.write(ascii((i+1)+" 0 obj\n"));all.write(objects[i]);all.write(ascii("\nendobj\n"));
        }
        int xref=all.size();
        all.write(ascii(ref+"trailer\n<</Size "+(objects.length+1)+" /Root 1 0 R>>\nstartxref\n"+xref+"\n%%EOF\n"));
        try(FileOutputStream out=new FileOutputStream(file)){all.writeTo(out);}
    }
}
