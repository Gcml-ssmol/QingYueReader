package cn.qingyue.pdf;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.*;

/** Calls production View dispatch and drawing. Android dependencies record commands only. */
public final class NoteViewQaTest {
    static int assertions;static long time=10000;
    static void check(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
    static void close(double actual,double expected,double tolerance,String message){check(Math.abs(actual-expected)<=tolerance,message+" actual="+actual+" expected="+expected);}
    static final class Host implements NoteCanvasView.Host {
        int changes,pages,settles;public void changed(){changes++;}public void error(String s){throw new AssertionError(s);}
        public void viewportPageChanged(int page){pages++;}public void viewportSettled(){settles++;}
    }
    static final class Fixture {
        final Context context=new Context();final NoteDocument doc;final Host host=new Host();final NoteCanvasView view;
        Fixture(int pages){this("A4",pages);}Fixture(String size,int pages){doc=NoteDocument.create("blank",size);while(doc.pageCount()<pages)doc.addPage();doc.selectPage(0);view=new NoteCanvasView(context,doc,"qa",host);view.layout(0,0,800,600);view.setTwoFingerUndoEnabled(false);}
    }
    static MotionEvent single(int action,int tool,float x,float y){return new MotionEvent(action,0,time+=40,new int[]{3},new int[]{tool},new float[]{x},new float[]{y});}
    static void stroke(Fixture f,float x,float y,float xx,float yy){time+=400;f.view.onTouchEvent(single(0,2,x,y));f.view.onTouchEvent(single(2,2,xx,yy));f.view.onTouchEvent(single(1,2,xx,yy));}
    static void drag(Fixture f,float x,float y,float xx,float yy){time+=400;f.view.onTouchEvent(single(0,1,x,y));f.view.onTouchEvent(single(2,1,x+(xx-x)*.05f,y+(yy-y)*.05f));f.view.onTouchEvent(single(2,1,xx,yy));f.view.onTouchEvent(single(1,1,xx,yy));}
    static double field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.getDouble(o);}
    static float screenY(Fixture f,int page,double local)throws Exception{return (float)(300+(page*(f.doc.height+24)+local-field(f.view,"cy"))*field(f.view,"zoom"));}
    static void pinch(Fixture f,float y)throws Exception {
        time+=400;f.view.onTouchEvent(single(0,1,300,y));
        f.view.onTouchEvent(new MotionEvent(5,1,time+=40,new int[]{3,4},new int[]{1,1},new float[]{300,500},new float[]{y,y}));
        f.view.onTouchEvent(new MotionEvent(2,0,time+=40,new int[]{3,4},new int[]{1,1},new float[]{280,520},new float[]{y,y}));
        f.view.onTouchEvent(new MotionEvent(2,0,time+=40,new int[]{3,4},new int[]{1,1},new float[]{260,540},new float[]{y,y}));
        f.view.onTouchEvent(new MotionEvent(6,1,time+=40,new int[]{3,4},new int[]{1,1},new float[]{260,540},new float[]{y,y}));
        f.view.onTouchEvent(single(1,1,260,y));
    }
    static void pinchAndRestore()throws Exception{
        Fixture f=new Fixture(3);f.view.selectPage(1);f.view.setTool("hand",0xff000000,2,true);
        double cy=field(f.view,"cy"),zoom=field(f.view,"zoom");pinch(f,300);
        check(f.doc.currentPage()==1&&f.view.visiblePage()==1,"pinch on second page stays on second page");
        close(field(f.view,"cy"),cy,.01,"pinch keeps global center");check(field(f.view,"zoom")>zoom,"real pinch still zooms");
        drag(f,400,550,400,-850);check(f.doc.currentPage()>=1,"continuous drag advances through pages");
        f.view.selectPage(0);check(f.view.visiblePage()==0,"explicit first-page jump returns first page");
        f.view.selectPage(1);check(f.view.visiblePage()==1,"explicit second-page jump returns second page");
        NoteDocument copy=f.view.snapshot();NoteCanvasView reopened=new NoteCanvasView(f.context,copy,"qa",new Host());reopened.layout(0,0,800,600);
        check(reopened.visiblePage()==1,"snapshot restores visible page");close(field(reopened,"cy"),field(f.view,"cy"),.001,"snapshot restores global center");
        double absolute=field(f.view,"zoom");f.view.setHorizontalPages(true);
        close(field(f.view,"zoom"),absolute,.001,"mode switch preserves actual scale");
        double expected=Math.min((800-32)/f.doc.width,(600-32)/f.doc.height);
        close(field(f.view,"baseZoom"),expected,.001,"horizontal mode recalculates fit scale");
        f.view.setHorizontalPages(false);check(f.view.visiblePage()==1,"return to vertical preserves selected page");
    }
    static void boundaryEditing()throws Exception {
        Fixture f=new Fixture(2);f.view.setTool("hand",0xff000000,2,true);
        drag(f,400,550,400,-300); // reveal the join while page 0 is still visible
        double join=screenY(f,1,0);check(join>0&&join<600,"fixture displays page join");
        f.view.setTool("pen",0xff123456,4,true);float y=(float)join+40;
        stroke(f,350,y,420,y+25);
        check(f.doc.pageItems(0).isEmpty(),"writing on lower visible page does not touch prior page");
        check(f.doc.pageItems(1).size()==1,"writing on lower visible page belongs to that page");
        NoteDocument.Item ink=f.doc.pageItems(1).get(0);check(ink.top()>=0&&ink.bottom()<100,"stored ink coordinates remain page-local");
        int n=f.doc.pageItems(1).size();float gap=(float)join-10;
        stroke(f,350,gap,430,y+20);check(f.doc.pageItems(1).size()==n,"stroke starting in gap is rejected");
        // A stroke crossing the join remains clamped to its originating page.
        f.view.selectPage(0);f.view.setTool("hand",0,2,true);drag(f,400,550,400,-300);
        float end=screenY(f,0,f.doc.height);
        f.view.setTool("pen",0xff112233,4,true);stroke(f,350,end-25,350,end+80);
        check(f.doc.pageItems(0).size()==1,"cross-page stroke stays on initial page");
        check(f.doc.pageItems(0).get(0).bottom()<=f.doc.height,"cross-page stroke is bounded by paper");
        check(f.doc.pageItems(1).size()==n,"cross-page stroke does not write neighbour");
        f.view.undo();check(f.doc.pageItems(0).isEmpty(),"undo removes the originating page stroke");
        check(f.doc.pageItems(1).size()==n,"undo never changes neighbour");
        f.view.selectPage(1);f.view.setTool("eraser",0,80,true);
        // SelectPage puts current page top at the viewport top.
        float ey=screenY(f,1,ink.top()+5);stroke(f,350,ey,420,ey+20);
        check(f.doc.pageItems(0).isEmpty(),"eraser does not modify prior page");
        check(f.doc.pageItems(1).isEmpty(),"eraser touches local lower-page stroke");
        f.view.undo();check(f.doc.pageItems(1).size()==1,"eraser undo restores correct page");
        f.view.putText("second-page",16,0xff445566);check(f.doc.pageItems(1).size()==2,"text insertion uses active visible page");
        NoteDocument.Item text=f.doc.items().get(1);check(text.top()>=0&&text.bottom()<=f.doc.height,"text remains local to current page");
        f.view.insertImage("picture.png",400,300);check(f.doc.pageItems(1).size()==3,"image inserted on current page");
        NoteDocument.Item image=f.doc.items().get(2);check(image.top()>=0&&image.bottom()<=f.doc.height,"image remains local to current page");
        f.view.deleteSelected();check(f.doc.pageItems(1).size()==2,"selected image deletes from correct page");f.view.undo();check(f.doc.pageItems(1).size()==3,"image undo restores correct page");
    }
    static void selectionAndAppend()throws Exception {
        for(int type:new int[]{NoteDocument.TEXT,NoteDocument.IMAGE}){
            Fixture f=new Fixture(2);
            f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0xff123456,3,new double[]{100,100,200,100},""));
            f.doc.selectPage(1);
            long id=f.doc.newId();
            f.doc.add(new NoteDocument.Item(id,type,0xff334455,16,new double[]{100,100,300,200},type==NoteDocument.IMAGE?"image.png":"",type==NoteDocument.TEXT?"text":""));
            f.doc.selectPage(0);f.view.setTool("hand",0,2,true);drag(f,400,550,400,-300);
            float x=(float)(400+(200-field(f.view,"cx"))*field(f.view,"zoom")),y=screenY(f,1,150);
            f.view.setTool("select",0,2,true);time+=400;
            f.view.onTouchEvent(single(0,2,x,y));f.view.onTouchEvent(single(2,2,x,-100));f.view.onTouchEvent(single(1,2,x,-100));
            check(f.doc.currentPage()==1,"selection on lower visible page changes edit target");
            check(f.doc.pageItems(0).size()==1,"selection drag never changes neighbouring items");
            check(f.doc.pageItems(1).size()==1&&f.doc.find(id)!=null,"cross-boundary selection remains on original page");
            close(f.doc.find(id).top(),0,.001,"selection clamps to its own page top");
            f.view.undo();close(f.doc.find(id).top(),100,.001,"selection drag undo restores local bounds");
        }
        Fixture f=new Fixture(2);f.view.setZoomPercent(180);double zoom=field(f.view,"zoom"),cx=field(f.view,"cx");
        f.view.addPage();check(f.doc.currentPage()==2&&f.doc.pageCount()==3,"append selects new connected page");
        close(field(f.view,"zoom"),zoom,.001,"append preserves scale");close(field(f.view,"cx"),cx,.001,"append preserves horizontal anchor");
        f.view.insertPage(1);check(f.doc.currentPage()==1&&f.doc.pageCount()==4,"insert selects requested page");
        close(field(f.view,"zoom"),zoom,.001,"insert preserves scale");
        f.view.setTool("hand",0,2,true);f.view.setZoomPercent(100);
        drag(f,400,550,400,-900);check(f.host.settles>0,"completed scroll emits settlement");
        f.view.save();NoteDocument snapshot=f.view.snapshot();NoteCanvasView restored=new NoteCanvasView(f.context,snapshot,"qa",new Host());restored.layout(0,0,800,600);
        check(restored.visiblePage()==f.view.visiblePage(),"settled viewport restores same page");
    }
    static void drawingIsolation()throws Exception {
        Fixture f=new Fixture(2);double y=f.doc.height-50;
        f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.TEXT,0xff111122,16,new double[]{100,y,300,y+30},"","upper-page"));
        f.doc.selectPage(1);f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.TEXT,0xff223344,16,new double[]{100,30,300,60},"","lower-page"));f.doc.selectPage(0);
        f.view.setTool("hand",0,2,true);drag(f,400,550,400,-300);
        Canvas canvas=new Canvas();f.view.draw(canvas);
        List<Canvas.Command> text=new ArrayList<>();for(Canvas.Command c:canvas.commands)if(c.kind.equals("text"))text.add(c);
        check(text.size()==2,"onDraw includes both visible pages");
        check(text.get(0).text.equals("upper-page")&&text.get(1).text.equals("lower-page"),"draw order preserves page order");
        close(text.get(1).y-text.get(0).y,104*field(f.view,"zoom"),.02,"text world-to-screen includes page offset");
        f.view.selectPage(0);canvas=new Canvas();f.view.draw(canvas);int offscreen=0;for(Canvas.Command c:canvas.commands)if(c.text.equals("lower-page"))offscreen++;
        check(offscreen==0,"offscreen page items are not traversed/drawn");
    }
    static void palmAndModes()throws Exception {
        Fixture f=new Fixture(3);f.view.selectPage(1);double before=field(f.view,"cy"),zoom=field(f.view,"zoom");
        time+=400;f.view.onTouchEvent(single(0,2,350,200));
        f.view.onTouchEvent(new MotionEvent(5,1,time+=40,new int[]{3,4},new int[]{2,1},new float[]{350,500},new float[]{200,400}));
        f.view.onTouchEvent(new MotionEvent(2,0,time+=40,new int[]{3,4},new int[]{2,1},new float[]{370,700},new float[]{220,550}));
        f.view.onTouchEvent(new MotionEvent(6,0,time+=40,new int[]{3,4},new int[]{2,1},new float[]{370,700},new float[]{220,550}));
        f.view.onTouchEvent(new MotionEvent(2,0,time+=40,new int[]{4},new int[]{1},new float[]{100},new float[]{100}));
        f.view.onTouchEvent(new MotionEvent(1,0,time+=40,new int[]{4},new int[]{1},new float[]{100},new float[]{100}));
        close(field(f.view,"cy"),before,.001,"pen plus palm cannot pan");close(field(f.view,"zoom"),zoom,.001,"pen plus palm cannot zoom");
        check(f.doc.pageItems(1).size()==1,"pen keeps writing during mixed input");check(f.doc.pageCount()==3,"writing never adds pages");
        f.view.setHorizontalPages(true);f.view.fit();f.view.setTool("hand",0,2,true);
        drag(f,700,300,300,300);check(f.doc.currentPage()==2,"horizontal edge flip remains functional");
        Fixture infinite=new Fixture("infinite",1);infinite.view.setTool("hand",0,2,true);double old=field(infinite.view,"cy");drag(infinite,400,500,400,100);
        check(field(infinite.view,"cy")>old,"infinite canvas still pans");stroke(infinite,100,100,150,150);check(infinite.doc.pageCount()==1,"infinite pan does not create pages");
        f.view.dispose();int count=f.doc.items().size();check(!f.view.onTouchEvent(single(0,2,100,100)),"disposed view rejects events");check(f.doc.items().size()==count,"disposed event cannot mutate");
    }
    static void walk(View v,List<View> rows){if(v.getContentDescription()!=null)rows.add(v);if(v instanceof ViewGroup)for(View c:((ViewGroup)v).children)walk(c,rows);}
    static void menu() {
        Context context=new Context();View anchor=new View(context);anchor.layout(0,0,40,40);anchor.screenY=20;
        String[] labels={"查看来源","导出 PDF","导出 PNG","追加空白页","笔记设置"};
        for(int index=0;index<5;index++){
            final int[] calls=new int[5];final Dialog[] holder=new Dialog[1];Runnable[] actions=new Runnable[5];
            for(int i=0;i<5;i++){final int n=i;actions[i]=()->{check(!holder[0].shown,"menu dismisses before action");calls[n]++;};}
            holder[0]=NoteActionMenu.show(context,anchor,2,3,actions[0],actions[1],actions[2],actions[3],actions[4]);
            check(holder[0].content instanceof ScrollView,"menu has scroll container");
            List<View> rows=new ArrayList<>();walk(holder[0].content,rows);check(rows.size()==5,"menu exposes five operations");
            for(int i=0;i<5;i++)check(rows.get(i).getContentDescription().toString().startsWith(labels[i]),"operation order and label "+i);
            check(rows.get(2).getContentDescription().toString().contains("第 2 页"),"PNG describes current page");
            rows.get(index).performClick();for(int i=0;i<5;i++)check(calls[i]==(i==index?1:0),"callback mapping "+index+"/"+i);
        }
        anchor.visible.set(0,0,220,180);context.getResources().getDisplayMetrics().scaledDensity=2;
        Runnable noop=()->{};Dialog small=NoteActionMenu.show(context,anchor,1,500,noop,noop,noop,noop,noop);
        check(small.getWindow().width<=188,"menu fits narrow split window");check(small.getWindow().height<=148,"menu fits short/keyboard window");
        ScrollView scroll=(ScrollView)small.content;check(scroll.children.get(0).getMeasuredHeight()>small.getWindow().height,"large-font menu content remains scrollable");
        anchor.visible.set(0,0,0,0);Dialog fallback=NoteActionMenu.show(context,anchor,1,1,noop,noop,noop,noop,noop);
        check(fallback.getWindow().width>0&&fallback.getWindow().width<=360,"zero-frame fallback uses display size");
    }
    public static void main(String[] args)throws Exception {
        try {pinchAndRestore();boundaryEditing();selectionAndAppend();drawingIsolation();palmAndModes();menu();System.out.println("PASS NoteViewQaTest "+assertions+" assertions (production Views, Android recording shims; not device rendering)");System.exit(0);}
        catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
