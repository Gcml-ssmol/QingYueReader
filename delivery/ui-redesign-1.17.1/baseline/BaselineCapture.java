package cn.qingyue.review.capture;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import cn.qingyue.pdf.*;
import java.io.*;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Separate instrumentation APK. Operates only on an isolated, preview-signed test installation. */
public final class BaselineCapture extends Instrumentation {
    private static final String TARGET="cn.qingyue.pdf.preview";
    private static final String PDF="80286c78-ec8f-475f-a412-a2a677ba0fac";
    private static final String NOTE="fbae956c-fd1c-4a4e-8944-6bbe343a6f31";
    private static final String DRAFT="c5a6627c-c77e-4cc5-a03c-149121f177ce";
    private Context app;
    private File directory;
    private Bundle arguments;
    private final JSONArray evidence=new JSONArray();
    private long delay;

    @Override public void onCreate(Bundle args) { super.onCreate(args); arguments=args; start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            app=getTargetContext();
            if(!TARGET.equals(app.getPackageName()))throw new IllegalStateException("Preview package required");
            String label=arguments.getString("group","demo");
            if(!label.matches("[A-Za-z0-9_-]+"))throw new IllegalArgumentException("Invalid group");
            directory=new File(app.getExternalFilesDir(null),"ui-baseline/"+label);
            if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Output directory");
            delay=Long.parseLong(arguments.getString("delay","420"));
            seed();
            capture();
            result.putString("capture","PASS "+evidence.length());
            finish(Activity.RESULT_OK,result);
        } catch(Throwable failure) {
            android.util.Log.e("QingYueBaseline","Capture failed",failure);
            StringWriter trace=new StringWriter(); failure.printStackTrace(new PrintWriter(trace));
            result.putString("failure",trace.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private LibraryItem item(String id,String title,boolean isNote,int pages) {
        LibraryItem item=new LibraryItem();
        item.id=id; item.name=title; item.originalName=title; item.type=isNote?"note":"pdf";
        item.format=isNote?"NOTE":"PDF"; item.pages=pages; item.created=item.modified=System.currentTimeMillis();
        item.opened=item.created; return item;
    }
    private void seed() throws Exception {
        for(LibraryItem saved:LibraryStore.load(app).items)if(PDF.equals(saved.id))return;
        File file=new File(app.getFilesDir(),PDF+".pdf");
        String[] headings={"潮汐观察手册","如何记录水位","对照观察结果"};
        PdfDocument pdf=new PdfDocument();
        try{
            for(int i=0;i<headings.length;i++){
                PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(500,707,i+1).create());
                Canvas c=page.getCanvas(); c.drawColor(Color.WHITE); Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(0xff334844); p.setTextSize(27); c.drawText(headings[i],38,95,p);
                p.setColor(0xff566760); p.setTextSize(15);
                c.drawText("观察日期与地点",40,158,p); c.drawText("在相同的岸边位置记录水面高度。",40,195,p);
                c.drawText("用以下三个时刻作为一天的参照。",40,228,p);
                p.setColor(0xffb9c8bc); c.drawLine(40,280,460,280,p);
                p.setColor(0xff334844); p.setTextSize(13);
                c.drawText("清晨   06:00",42,318,p); c.drawText("中午   12:00",196,318,p); c.drawText("傍晚   18:00",350,318,p);
                p.setColor(0xff6d8982); p.setStrokeWidth(2);
                float previous=410;
                for(int x=0;x<=410;x+=3){float y=(float)(410+28*Math.sin(x/48.0+i));c.drawLine(40+Math.max(0,x-3),previous,40+x,y,p);previous=y;}
                p.setTextSize(12); c.drawText(String.valueOf(i+1),240,661,p); pdf.finishPage(page);
            }
            try(FileOutputStream out=new FileOutputStream(file)){pdf.writeTo(out);}
        }finally{pdf.close();}
        LibraryItem pdfItem=item(PDF,headings[0],false,3); pdfItem.size=file.length(); pdfItem.favorite=true;
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)hash.update(bytes,0,n);}
        StringBuilder digest=new StringBuilder();for(byte b:hash.digest())digest.append(String.format(Locale.ROOT,"%02x",b&255));pdfItem.hash=digest.toString();
        for(String id:new String[]{NOTE,DRAFT}){
            boolean draft=id.equals(DRAFT);
            if(NoteStore.exists(app,id))continue;
            NoteDocument doc=NoteStore.create(app,id,draft?"blank":"grid",draft?"infinite":"A4");
            int x=draft?-65:45, y=draft?-40:90;
            doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.TEXT,0xff283832,21,new double[]{x,y,x+340,y+60},"",draft?"今天的观察":"潮汐观察记录"));
            doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.STROKE,0x65ffc34e,15,new double[]{x+3,y+19,x+67,y+20,x+110,y+20},"","",null,NoteDocument.STYLE_MARKER));
            doc.add(new NoteDocument.Item(doc.newId(),NoteDocument.STROKE,0xff375e51,3,new double[]{x,y+97,x+36,y+80,x+65,y+98,x+100,y+117,x+143,y+93},"","",new float[]{.5f,.8f,1.1f,.8f,.4f},NoteDocument.STYLE_PEN));
            if(!draft){doc.addPage();doc.selectPage(0);} NoteStore.save(app,id,doc);
        }
        LibraryItem note=item(NOTE,"野外观察笔记",true,2); note.template="grid";
        LibraryItem draft=item(DRAFT,"随手草稿",true,1); draft.paper="infinite";
        LibraryStore.mutate(app,items->{for(LibraryItem demo:Arrays.asList(pdfItem,note,draft)){boolean seen=false;for(LibraryItem old:items)if(old.id.equals(demo.id))seen=true;if(!seen)items.add(demo);}});
    }
    private Activity open(Class<? extends Activity> type,String id) {
        Intent intent=new Intent().setClassName(TARGET,type.getName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if(id!=null){intent.putExtra(type==NoteActivity.class?"id":"docId",id);intent.putExtra("page",0);}
        if(type==NoteActivity.class)intent.putExtra("name",NOTE.equals(id)?"野外观察笔记":"随手草稿");
        Activity a=startActivitySync(intent); waitForIdleSync(); return a;
    }
    private View find(View v,Class<?> type) {
        if(type.isInstance(v))return v;
        if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++){View hit=find(group.getChildAt(i),type);if(hit!=null)return hit;}}
        return null;
    }
    private View awaitView(Activity a,Class<?> type) {
        View[] ref={null}; long until=SystemClock.uptimeMillis()+10000;
        while(SystemClock.uptimeMillis()<until){
            runOnMainSync(()->ref[0]=find(a.getWindow().getDecorView(),type));
            if(ref[0]!=null&&ref[0].getWidth()>0)return ref[0]; SystemClock.sleep(80);
        }
        throw new AssertionError("Missing "+type.getSimpleName()+" on "+a.getClass().getSimpleName());
    }
    private void action(Activity a,String name,Class<?>[] types,Object... args) throws Exception {
        Method m=a.getClass().getDeclaredMethod(name,types);m.setAccessible(true);
        Throwable[] error={null};runOnMainSync(()->{try{m.invoke(a,args);}catch(Exception e){error[0]=e;}});
        if(error[0]!=null)throw new Exception(name,error[0]);waitForIdleSync();
    }
    private void action(Activity a,String name) throws Exception { action(a,name,new Class<?>[0]); }
    private void snap(Activity a,String name) throws Exception {
        waitForIdleSync(); SystemClock.sleep(delay);
        if(a.isFinishing()||a.isDestroyed())throw new AssertionError("Unexpected closure: "+name);
        Bitmap frame=getUiAutomation().takeScreenshot();
        if(frame==null)throw new IOException("Screenshot unavailable");
        Configuration c=a.getResources().getConfiguration();
        JSONObject row=new JSONObject().put("screen",name).put("activity",a.getClass().getSimpleName())
            .put("widthDp",c.screenWidthDp).put("heightDp",c.screenHeightDp).put("densityDpi",c.densityDpi)
            .put("fontScale",c.fontScale).put("night",(c.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES)
            .put("widthPx",frame.getWidth()).put("heightPx",frame.getHeight()).put("api",android.os.Build.VERSION.SDK_INT);
        try(FileOutputStream out=new FileOutputStream(new File(directory,name+".png"))){
            if(!frame.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG encoding");
        }finally{frame.recycle();}
        evidence.put(row);
        try(Writer w=new OutputStreamWriter(new FileOutputStream(new File(directory,"frames.json")),"UTF-8")){w.write(evidence.toString(2));}
    }
    private void capture() throws Exception {
        Activity a=open(MainActivity.class,null); awaitView(a,android.widget.ListView.class);snap(a,"library");
        action(a,"showLibraryTools");snap(a,"library-tools");
        a=open(MainActivity.class,null);awaitView(a,android.widget.ListView.class);action(a,"createNote");snap(a,"new-note");
        a=open(MainActivity.class,PDF);awaitView(a,PdfReaderView.class);
        action(a,"setPdfSidebarExpanded",new Class<?>[]{boolean.class},false);
        action(a,"setPdfToolsExpanded",new Class<?>[]{boolean.class},false);SystemClock.sleep(300);snap(a,"pdf-read");
        action(a,"setPdfToolsExpanded",new Class<?>[]{boolean.class},true);snap(a,"pdf-annotate");
        action(a,"togglePdfSidebar");snap(a,"pdf-pages");
        a=open(MainActivity.class,PDF);awaitView(a,PdfReaderView.class);
        action(a,"setPdfSidebarExpanded",new Class<?>[]{boolean.class},false);action(a,"readerMenu");snap(a,"pdf-menu");
        a=open(NoteActivity.class,NOTE);awaitView(a,NoteCanvasView.class);action(a,"collapsePageSidebar");snap(a,"note-edit");
        action(a,"showPages");snap(a,"note-pages");
        action(a,"collapsePageSidebar");action(a,"showPenBox");snap(a,"pen-box");
        a=open(NoteActivity.class,DRAFT);awaitView(a,NoteCanvasView.class);snap(a,"infinite-draft");
        a=open(AppearanceActivity.class,null);snap(a,"appearance");
        a=open(GlobalSearchActivity.class,null);awaitView(a,EditText.class);snap(a,"global-search");
        a=open(ExportCenterActivity.class,null);snap(a,"export-center");
        a=open(OcrActivity.class,PDF);snap(a,"ocr");
        a=open(PdfEpubActivity.class,PDF);snap(a,"pdf-to-epub");
    }
}
