package cn.qingyue.pdf;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.io.*;
import java.util.*;

/** Calls production View dispatch and drawing. Android dependencies record commands only. */
public final class NoteViewQaTest {
    static int assertions;static long time=10000;
    static void check(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
    static void close(double actual,double expected,double tolerance,String message){check(Math.abs(actual-expected)<=tolerance,message+" actual="+actual+" expected="+expected);}
    static final class Host implements NoteCanvasView.Host {
        int added,autoReturn;
        @Override public void eraserFinished(){autoReturn++;}
        int durableChanges,failures,saved;
        @Override public void pageChanged(){durableChanges++;}
        @Override public void saveStateChanged(boolean saving,String problem){
            if(!saving){if(problem==null)saved++;else failures++;}
        }
        public void pageAdded(){added++;}
        int changes,pages,settles,gestureUndos;
        boolean expectMissingImage;
        public void gestureUndone(){gestureUndos++;}
        public void changed(){changes++;}
        public void error(String s){if(!expectMissingImage||!s.contains("原图片已丢失"))throw new AssertionError(s);}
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
    static void halfFitFloor()throws Exception{
        for(String size:new String[]{"A4","infinite"}){
            Fixture f=new Fixture(size,1);
            f.view.setTool("hand",0xff000000,2,true);
            check(f.view.zoomPercent()==100,"new canvas opens at fit");
            f.view.setZoomPercent(35);
            check(f.view.zoomPercent()==50,"numeric input stops at half fit");
            f.view.setZoomPercent(75);
            check(f.view.zoomPercent()==75,"numeric input accepts values between half fit and fit");
            f.view.fit();
            check(f.view.zoomPercent()==100,"fit restores the original view");
            f.view.setZoomPercent(200);
            time+=400;
            f.view.onTouchEvent(single(0,1,100,300));
            for(int span:new int[]{600,510,220,120,168}){
                int action=span==600?MotionEvent.ACTION_POINTER_DOWN:MotionEvent.ACTION_MOVE;
                f.view.onTouchEvent(new MotionEvent(action,span==600?1:0,time+=40,new int[]{3,4},new int[]{1,1},
                        new float[]{400-span/2f,400+span/2f},new float[]{300,300}));
                if(span==120)check(f.view.zoomPercent()==50,"pinch stops at half fit");
            }
            check(f.view.zoomPercent()>50&&f.view.zoomPercent()<100,"reversing outward at the floor immediately enlarges the canvas");
            f.view.onTouchEvent(new MotionEvent(MotionEvent.ACTION_POINTER_UP,1,time+=40,new int[]{3,4},new int[]{1,1},
                    new float[]{316,484},new float[]{300,300}));
            f.view.onTouchEvent(single(1,1,316,300));
            NoteDocument legacy=f.view.snapshot();
            legacy.setViewport(225,275,field(f.view,"baseZoom")*.5,true);
            NoteCanvasView restored=new NoteCanvasView(f.context,legacy,"qa",new Host());
            restored.layout(0,0,800,600);
            check(restored.zoomPercent()==50,"saved half-fit viewport restores at 50%");
            restored.layout(0,0,1200,600);
            check(restored.zoomPercent()==50,"wider viewport recalculates its 50% minimum");
            if(legacy.infinite()){
                close(field(restored,"cx"),225,.001,"infinite canvas restores x anchor");
                close(field(restored,"cy"),275,.001,"infinite canvas restores y anchor");
            }else{
                restored.setHorizontalPages(true);restored.fit();
                check(restored.zoomPercent()==100,"single-page fit uses the entire paper");
                restored.setZoomPercent(20);
                check(restored.zoomPercent()==50,"single-page minimum is half the fitted paper size");
                restored.setHorizontalPages(false);
                check(restored.zoomPercent()==50,"returning to continuous fit-width respects its own minimum");
            }
            restored.fit();
            check(restored.zoomPercent()==100,"fit after resize restores the new baseline");
            restored.layout(0,0,390,760);
            check(restored.zoomPercent()==100,"narrow pane retains relative fit");
            restored.setZoomPercent(175);
            restored.layout(0,0,1050,700);
            check(restored.zoomPercent()==175,"dragging a divider keeps user magnification");
            NoteCanvasView rotated=new NoteCanvasView(f.context,restored.snapshot(),"qa",new Host());
            rotated.restoreMagnification(restored.magnification());
            rotated.layout(0,0,480,820);
            check(rotated.zoomPercent()==175,"activity rotation restores saved percentage");
        }
    }
    static void pinchAndRestore()throws Exception{
        halfFitFloor();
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
        close((image.right()-image.left())/(image.bottom()-image.top()),4.0/3,.0001,"image aspect");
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
        View host=new View(context);host.layout(0,0,800,600);anchor.rootView=host;
        String[] labels={"查看来源","导出 PDF","导出 PNG","只读浏览","缩放与定位","页面操作","笔记设置"};
        for(int index=0;index<labels.length;index++){
            final int[] calls=new int[labels.length];final Dialog[] holder=new Dialog[1];NoteActionMenu.Action[] actions=new NoteActionMenu.Action[labels.length];
            for(int i=0;i<labels.length;i++){final int n=i;actions[i]=new NoteActionMenu.Action("●",labels[i],
                    i==2?"导出当前第 2 页":i==5?"插入、复制、清空、删除与调序":"操作",()->{check(!holder[0].shown,"menu dismisses before action");calls[n]++;});}
            holder[0]=NoteActionMenu.showActions(context,anchor,"笔记操作",actions);
            check(holder[0].content instanceof ScrollView,"menu has scroll container");
            List<View> rows=new ArrayList<>();walk(holder[0].content,rows);check(rows.size()==labels.length,"menu exposes production operations");
            for(int i=0;i<labels.length;i++)check(rows.get(i).getContentDescription().toString().startsWith(labels[i]),"operation order and label "+i);
            check(rows.get(2).getContentDescription().toString().contains("第 2 页"),"PNG describes current page");
            rows.get(index).performClick();for(int i=0;i<labels.length;i++)check(calls[i]==(i==index?1:0),"callback mapping "+index+"/"+i);
        }
        anchor.visible.set(0,0,220,180);context.getResources().getDisplayMetrics().scaledDensity=2;
        NoteActionMenu.Action[] actions=new NoteActionMenu.Action[labels.length];for(int i=0;i<labels.length;i++)actions[i]=new NoteActionMenu.Action("●",labels[i],"操作",()->{});
        Dialog small=NoteActionMenu.showActions(context,anchor,"笔记操作",actions);
        check(small.getWindow().width<=188,"menu fits narrow split window");check(small.getWindow().height<=148,"menu fits short/keyboard window");
        ScrollView scroll=(ScrollView)small.content;check(scroll.children.get(0).getMeasuredHeight()>small.getWindow().height,"large-font menu content remains scrollable");
        host.layout(0,0,320,550);host.screenX=400;host.screenY=30;anchor.visible.set(0,0,0,0);
        Dialog fallback=NoteActionMenu.showActions(context,anchor,"笔记操作",actions);
        check(fallback.getWindow().width==288,"empty child frame falls back to the offset host window");
    }
    static void textDraftAndPageTarget()throws Exception {
        Fixture f=new Fixture(3);f.view.selectPage(1);
        long id=f.doc.newId();f.doc.add(new NoteDocument.Item(id,NoteDocument.TEXT,0xff2464d6,20,
                new double[]{80,80,300,130},"","before"));
        NoteTextDraft edit=new NoteTextDraft("after","20",0xff2464d6,f.doc.pageToken(1),1,id,
                NoteTextDraft.structure(f.doc),false);
        f.view.insertPage(0);check(edit.resolvePage(f.doc)==2,"draft follows target page after front insertion");
        f.view.selectPage(edit.resolvePage(f.doc));check(f.view.selectText(edit.itemId),"draft reselects original text item");
        int count=f.doc.items().size();check(f.view.putText(edit.text,20,edit.color),"edited draft saves successfully");
        check(f.doc.items().size()==count&&f.doc.find(id)!=null&&f.doc.find(id).color==0xff2464d6
                &&f.doc.find(id).text.equals("after"),"edit preserves item id, count and arbitrary color");
        ByteArrayOutputStream wire=new ByteArrayOutputStream();NoteDocument.write(wire,f.doc);
        NoteDocument reopened=NoteDocument.read(new ByteArrayInputStream(wire.toByteArray()));
        check(reopened.pageIndex(edit.pageToken)<0,"disk reopen renews transient page tokens");
        NoteTextDraft rotation=new NoteTextDraft("paused text","24",0xff2464d6,f.doc.pageToken(2),2,id,
                NoteTextDraft.structure(f.doc),true);
        check(rotation.resolvePage(reopened)==2,"rotation restores draft using unchanged page structure");
        NoteCanvasView restored=new NoteCanvasView(f.context,reopened,"qa",new Host());restored.layout(0,0,800,600);
        restored.selectPage(rotation.resolvePage(reopened));check(restored.selectText(id),"rotation reselects existing object");
        count=reopened.items().size();check(restored.putText(rotation.text,24,rotation.color),"restored edit saves");
        check(reopened.items().size()==count&&reopened.find(id).text.equals("paused text"),"rotation edit never inserts duplicate");
        NoteTextDraft insertion=new NoteTextDraft("new","16",0xff223344,reopened.pageToken(2),2,0,
                NoteTextDraft.structure(reopened),false);
        restored.insertPage(0);check(insertion.resolvePage(reopened)==3,"new text draft follows page after insertion");
        restored.selectPage(3);restored.deletePage();check(insertion.resolvePage(reopened)==-1,"deleted draft page is rejected");
        restored.setReadOnly(true);int before=reopened.items().size();
        check(!restored.putText("blocked",20,0xff123456)&&reopened.items().size()==before,"read-only cannot save restored draft");
    }
    static void delayedImageTarget()throws Exception {
        Fixture f=new Fixture(3);f.view.selectPage(1);String token=f.doc.pageToken(1);
        f.view.selectPage(2);f.view.insertPage(0);f.view.movePage(2,3);
        int target=f.doc.pageIndex(token);check(target==3,"image target follows insertion and reordering");
        f.view.selectPage(target);check(f.view.insertImage("photo.png",640,480),"delayed image inserts on captured page");
        check(f.doc.pageItems(3).size()==1&&f.doc.pageItems(2).isEmpty(),"delayed image never lands on formerly selected page");
        ByteArrayOutputStream wire=new ByteArrayOutputStream();NoteDocument.write(wire,f.doc);
        NoteDocument reopened=NoteDocument.read(new ByteArrayInputStream(wire.toByteArray()));
        check(reopened.pageIndex(token)==-1,"process restart invalidates an unrecognizable image target");
        f.view.dispose();
        NoteCanvasView recreated=new NoteCanvasView(f.context,f.doc,"qa",new Host());
        recreated.layout(0,0,800,600);
        check(recreated.document().pageIndex(token)==3,"a new canvas attached to the retained editor keeps the image target");
        recreated.undo();
        check(f.doc.pageItems(3).isEmpty()&&recreated.canRedo(),"undo after reattaching the canvas removes only the last insert");
        recreated.deletePage();check(f.doc.pageIndex(token)==-1,"deleted image target is invalidated");
    }
    static void delayedTextDismiss(){
        NoteTextDialogLifecycle lifecycle=new NoteTextDialogLifecycle();
        final boolean[] draftPresent={true};
        NoteTextDialogLifecycle.Session beforePause=lifecycle.open();
        Runnable oldCallback=()->{if(lifecycle.dismissed(beforePause))draftPresent[0]=false;};
        lifecycle.pause(beforePause);
        NoteTextDialogLifecycle.Session resumed=lifecycle.open();
        check(lifecycle.isActive(resumed)&&draftPresent[0],"resume opens a new editor with draft intact");
        oldCallback.run();
        check(lifecycle.isActive(resumed)&&draftPresent[0],"late pre-pause dismiss cannot clear resumed editor");
        check(lifecycle.cancel(resumed),"explicit cancel owns current editor");
        draftPresent[0]=false;
        NoteTextDialogLifecycle.Session next=lifecycle.open();
        check(!lifecycle.dismissed(resumed)&&lifecycle.isActive(next)&&!draftPresent[0],"late cancel dismiss cannot affect a later editor");
        check(lifecycle.dismissed(next),"ordinary back-dismiss discards current draft");
        check(!lifecycle.isActive(next),"dismissed editor is no longer active");
    }
    static float wxScreen(Fixture f,double x)throws Exception{return (float)(400+(x-field(f.view,"cx"))*field(f.view,"zoom"));}
    static float wyScreen(Fixture f,double y)throws Exception{return (float)(300+(y-field(f.view,"cy"))*field(f.view,"zoom"));}
    static void worldStroke(Fixture f,double x,double y,double xx,double yy)throws Exception{stroke(f,wxScreen(f,x),wyScreen(f,y),wxScreen(f,xx),wyScreen(f,yy));}
    static void selectBox(Fixture f)throws Exception{f.view.setTool("lasso",0,2,true);f.view.setLassoFreeform(false);worldStroke(f,-160,-160,190,110);}
    static void editOperations()throws Exception {
        Fixture paper=new Fixture(1);
        long edge=paper.doc.newId();
        paper.doc.add(new NoteDocument.Item(edge,NoteDocument.TEXT,0xff222222,16,new double[]{-5,60,55,120},"","edge"));
        check(paper.view.selectText(edge),"select a text box partly outside the paper");
        paper.view.scaleSelection(1.25f);
        close(paper.doc.find(edge).left(),-5,.001,"enlarging a selection at the paper edge must never shrink it");
        paper.view.scaleSelection(.8f);
        check(paper.doc.find(edge).left()>0,"explicit shrink can move the text box back onto the paper");
        Fixture f=new Fixture("infinite",1);
        long ink=f.doc.newId(),text=f.doc.newId(),image=f.doc.newId(),shape=f.doc.newId();
        f.doc.add(new NoteDocument.Item(ink,NoteDocument.STROKE,0x55ff3344,4,new double[]{-100,-100,-30,-100},""));
        f.doc.add(new NoteDocument.Item(text,NoteDocument.TEXT,0xff334455,16,new double[]{-100,0,-20,40},"","draft text"));
        f.doc.add(new NoteDocument.Item(image,NoteDocument.IMAGE,0xffffffff,1,new double[]{20,0,80,50},"image.png"));
        f.doc.add(new NoteDocument.Item(shape,NoteDocument.RECTANGLE,0xff556677,3,new double[]{80,-100,140,-20},""));
        f.view.setLassoFilter(NoteCanvasView.LASSO_ALL);selectBox(f);check(f.view.selectionCount()==4,"rectangle lasso selects four object kinds");
        worldStroke(f,0,-25,30,15);close(f.doc.find(ink).left(),-70,.01,"group drag moves ink");close(f.doc.find(text).top(),40,.01,"group drag moves text");close(f.doc.find(image).left(),50,.01,"group drag moves image");
        f.view.undo();close(f.doc.find(ink).left(),-100,.001,"one undo restores group drag");close(f.doc.find(image).left(),20,.001,"same undo restores image");
        selectBox(f);worldStroke(f,140,50,180,80);check(f.doc.find(ink).width>4,"corner-handle gesture scales the selected group");check(f.doc.find(image).right()-f.doc.find(image).left()>60,"corner-handle gesture scales images too");f.view.undo();close(f.doc.find(ink).width,4,.001,"handle scale is one undo");
        selectBox(f);f.view.scaleSelection(1.25f);close(f.doc.find(ink).width,5,.001,"selection scale adjusts width");check(f.doc.find(image).right()-f.doc.find(image).left()>60,"selection scale adjusts image bounds");f.view.undo();
        selectBox(f);f.view.recolorSelection(0xff2464d6);check(f.doc.find(ink).color==0x552464d6,"recolor preserves marker alpha");check(f.doc.find(image).color==-1,"recolor preserves image");f.view.undo();
        selectBox(f);f.view.copySelection();check(f.view.hasClipboard(),"copy populates local clipboard");f.view.pasteSelection();check(f.doc.items().size()==8,"paste copies all selected kinds");
        Set<Long> ids=new HashSet<>();for(NoteDocument.Item item:f.doc.items())check(ids.add(item.id),"pasted ids are independent");
        f.view.undo();check(f.doc.items().size()==4,"one undo removes entire pasted group");
        selectBox(f);f.view.cutSelection();check(f.doc.items().isEmpty(),"cut removes group");f.view.undo();check(f.doc.items().size()==4,"undo cut restores group");
        f.view.setLassoFilter(NoteCanvasView.LASSO_HANDWRITING);selectBox(f);check(f.view.selectionCount()==1,"lasso handwriting filter excludes text/images/shapes");
        f.view.bringSelectionForward();check(f.doc.items().get(3).id==ink,"bring forward places at top");f.view.sendSelectionBackward();check(f.doc.items().get(0).id==ink,"send backward places at bottom");
        f.view.setLassoFilter(NoteCanvasView.LASSO_ALL);f.view.setLassoFreeform(true);time+=400;
        double[][] polygon={{-160,-160},{190,-160},{190,110},{-160,110},{-160,-160}};
        f.view.onTouchEvent(single(0,2,wxScreen(f,polygon[0][0]),wyScreen(f,polygon[0][1])));
        for(int i=1;i<polygon.length;i++)f.view.onTouchEvent(single(2,2,wxScreen(f,polygon[i][0]),wyScreen(f,polygon[i][1])));
        f.view.onTouchEvent(single(1,2,wxScreen(f,-160),wyScreen(f,-160)));check(f.view.selectionCount()==4,"freeform production gesture selects group");
        f.view.deleteSelection();check(f.doc.items().isEmpty(),"delete selection removes all kinds");f.view.undo();check(f.doc.items().size()==4,"delete selection is one undo");
    }
    static void eraserPagesAndInfinite()throws Exception {
        Fixture f=new Fixture("infinite",1);
        f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0xff333333,4,new double[]{-100,0,100,0},""));
        f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0xff333333,4,new double[]{-100,120,100,120},""));
        f.view.setTool("eraser",0,20,true);f.view.setWholeStrokeEraser(true);worldStroke(f,0,-5,0,5);
        check(f.doc.items().size()==1&&f.doc.items().get(0).top()==120,"whole stroke eraser removes only touched full path");f.view.undo();check(f.doc.items().size()==2,"whole stroke erase is one undo");
        f.view.setWholeStrokeEraser(false);worldStroke(f,0,-5,0,5);check(f.doc.items().size()==3,"partial eraser still retains both sides");f.view.undo();
        f.view.setTool("hand",0,2,true);int count=f.doc.items().size();worldStroke(f,-100,-100,100,100);check(f.doc.items().size()==count,"hand mode stylus input is read-only");
        f.view.setZoomPercent(1000);check(f.view.zoomPercent()==1000,"infinite supports ten times zoom");
        f.view.resetOrigin();close(field(f.view,"cx"),0,.001,"reset origin x");close(field(f.view,"cy"),0,.001,"reset origin y");check(f.view.zoomPercent()==1000,"origin retains scale");
        NoteDocument copy=f.view.snapshot();NoteCanvasView restored=new NoteCanvasView(f.context,copy,"qa",new Host());restored.layout(0,0,800,600);check(restored.zoomPercent()==1000,"ten times zoom survives reopen");f.view.fit();check(f.view.zoomPercent()==100,"fit returns default scale");
        Fixture paper=new Fixture(2);stroke(paper,300,150,400,200);long original=paper.doc.items().get(0).id;
        paper.view.duplicatePage();check(paper.doc.pageCount()==3&&paper.doc.currentPage()==1,"duplicate page inserts independent page");check(paper.doc.items().get(0).id!=original,"duplicated items use fresh ids");
        paper.view.clearPage();check(paper.doc.items().isEmpty()&&paper.doc.pageItems(0).size()==1,"clear affects selected page only");paper.view.undo();check(paper.doc.items().size()==1,"clear page undo restores content");
        paper.view.deletePage();check(paper.doc.pageCount()==2&&paper.doc.pageItems(0).size()==1,"delete copied page preserves original");
        paper.view.setZoomPercent(1000);check(paper.view.zoomPercent()==300,"finite page retains 300 percent ceiling");
    }
    static void presetsAndDisabledMenus(){
        ArrayList<NotePenPresets.Preset> presets=NotePenPresets.read(null);check(presets.size()==3,"pen box defaults");
        String wire=NotePenPresets.write(presets);ArrayList<NotePenPresets.Preset> read=NotePenPresets.read(wire);
        check(read.size()==3&&read.get(2).width==18,"pen presets roundtrip");check(NotePenPresets.read("").isEmpty(),"intentionally emptied pen box stays empty");
        check(NotePenPresets.read("pen,ff000000,NaN;pen,ff000000,100;lasso,ff000000,2").isEmpty(),"invalid presets rejected");
        for(int i=0;i<20;i++)presets.add(new NotePenPresets.Preset("pen",0xff001000+i,2));check(NotePenPresets.read(NotePenPresets.write(presets)).size()==8,"pen box remains bounded");
        Context context=new Context();View anchor=new View(context);final int[] calls={0};
        Dialog menu=NoteActionMenu.showActions(context,anchor,"selection",new NoteActionMenu.Action("×","Disabled","No selection",null),new NoteActionMenu.Action("+","Enabled","Action",()->calls[0]++));
        List<View> rows=new ArrayList<>();walk(menu.content,rows);rows.get(0).performClick();check(calls[0]==0&&menu.shown,"unavailable action neither runs nor dismisses");
        rows.get(1).performClick();check(calls[0]==1&&!menu.shown,"enabled action works alongside disabled row");
    }

    static void longEdgePull(Fixture f){
        time+=400;f.view.onTouchEvent(single(0,1,700,300));f.view.onTouchEvent(single(2,1,650,300));time+=500;
        f.view.onTouchEvent(single(2,1,100,300));f.view.onTouchEvent(single(1,1,100,300));
    }
    static Fixture atLastEdge(boolean horizontal,int percent)throws Exception{
        Fixture f=new Fixture(1);
        f.view.setHorizontalPages(horizontal);
        f.view.setZoomPercent(percent);
        f.view.setTool("pen",0xff000000,2,true);
        double remaining=horizontal
                ? (f.doc.width-field(f.view,"cx"))*field(f.view,"zoom")-400
                : (f.doc.height-field(f.view,"cy"))*field(f.view,"zoom")-300;
        // Leave only a few pixels of overscroll after each ordinary pan.
        while(remaining>0){
            float distance=(float)Math.min(400,remaining)+8;
            if(horizontal)drag(f,600,300,600-distance,300);
            else drag(f,400,500,400,500-distance);
            remaining-=400;
        }
        check(f.doc.pageCount()==1,"moving through paper does not count towards the append threshold");
        return f;
    }
    static void pull(Fixture f,boolean horizontal,int action,float distance){
        float x=horizontal?600-distance:400;
        float y=horizontal?300:500-distance;
        f.view.onTouchEvent(single(action,MotionEvent.TOOL_TYPE_FINGER,x,y));
    }
    static boolean showsHint(Fixture f,String text){
        Canvas canvas=new Canvas();
        f.view.draw(canvas);
        for(Canvas.Command command:canvas.commands){
            if(command.text.contains(text))return true;
        }
        return false;
    }
    static void swipeToAppend()throws Exception{
        for(boolean horizontal:new boolean[]{false,true}){
            String direction=horizontal?"左滑添加页面":"上滑添加页面";
            for(int percent:new int[]{50,100,250}){
                Fixture f=atLastEdge(horizontal,percent);
                pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
                pull(f,horizontal,MotionEvent.ACTION_MOVE,36);
                check(showsHint(f,direction),"short edge pull displays "+direction);
                pull(f,horizontal,MotionEvent.ACTION_MOVE,130);
                check(showsHint(f,"松手添加页面"),"crossing the threshold shows the release hint");
                check(f.doc.pageCount()==1,"crossing the threshold waits for release");
                pull(f,horizontal,MotionEvent.ACTION_UP,130);
                check(f.doc.pageCount()==2&&f.doc.currentPage()==1&&f.host.added==1,
                        "finger with pen selected appends and focuses exactly one page at "+percent+"%");
                check(f.doc.pageItems(0).isEmpty()&&f.doc.items().isEmpty(),"navigation leaves no stroke on either page");
                check(!showsHint(f,"松手添加页面"),"release clears the armed hint");
            }
            Fixture f=atLastEdge(horizontal,100);
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,36);
            pull(f,horizontal,MotionEvent.ACTION_UP,36);
            check(f.doc.pageCount()==1,"short pull does not append");
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,150);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,20);
            check(!showsHint(f,"松手添加页面"),"reversing a pull disarms the hint");
            pull(f,horizontal,MotionEvent.ACTION_UP,20);
            check(f.doc.pageCount()==1,"retracting a pull cancels the append");
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,150);
            pull(f,horizontal,MotionEvent.ACTION_CANCEL,150);
            check(f.doc.pageCount()==1&&!showsHint(f,"松手添加页面"),"system cancellation clears a pending append");
            f.view.setReadOnly(true);
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,150);
            check(!showsHint(f,"添加页面"),"read-only mode has no append prompt");
            pull(f,horizontal,MotionEvent.ACTION_UP,150);
            check(f.doc.pageCount()==1,"read-only pull leaves the document intact");
            f.view.setReadOnly(false);
            f.view.setTool("hand",0,2,true);
            stroke(f,550,450,horizontal?350:550,horizontal?450:250);
            check(f.doc.pageCount()==1,"stylus panning cannot append");

            Fixture pinch=atLastEdge(horizontal,100);
            pull(pinch,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(pinch,horizontal,MotionEvent.ACTION_MOVE,150);
            float x=horizontal?450:400,y=horizontal?300:350;
            for(int action:new int[]{MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_POINTER_UP}){
                pinch.view.onTouchEvent(new MotionEvent(action,action==MotionEvent.ACTION_MOVE?0:1,time+=40,
                        new int[]{3,4},new int[]{1,1},new float[]{x,action==MotionEvent.ACTION_POINTER_DOWN?260:180},new float[]{y,y}));
            }
            pull(pinch,horizontal,MotionEvent.ACTION_UP,150);
            check(pinch.doc.pageCount()==1&&!showsHint(pinch,"松手添加页面"),"a second finger cancels the pending append");
            Fixture infinite=new Fixture("infinite",1);
            infinite.view.setHorizontalPages(horizontal);
            infinite.view.setTool("hand",0,2,true);
            pull(infinite,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(infinite,horizontal,MotionEvent.ACTION_MOVE,300);
            check(!showsHint(infinite,"添加页面"),"infinite canvas never suggests an edge");
            pull(infinite,horizontal,MotionEvent.ACTION_UP,300);
            check(infinite.doc.pageCount()==1,"infinite canvas only pans");
        }
        Fixture pages=new Fixture(2);
        pages.view.setHorizontalPages(true);
        pages.view.fit();
        pages.view.setTool("hand",0,2,true);
        longEdgePull(pages);
        check(pages.doc.pageCount()==2&&pages.doc.currentPage()==1&&pages.host.added==0,
                "a long swipe to an existing next page cannot also append");
    }
    static List<Double> paperEdges(Fixture f,boolean horizontal){
        Canvas canvas=new Canvas();
        f.view.draw(canvas);
        List<Double> edges=new ArrayList<>();
        for(Canvas.Command command:canvas.commands){
            if(command.kind.equals("rect")&&command.color==AppColors.PAPER){
                edges.add(horizontal?command.x:command.y);
            }
        }
        Collections.sort(edges);
        check(!edges.isEmpty(),"paper is drawn on every frame");
        return edges;
    }
    static double incomingEdge(Fixture f,boolean horizontal){
        List<Double> edges=paperEdges(f,horizontal);
        return edges.get(edges.size()-1);
    }
    static double focusedEdge(Fixture f,boolean horizontal)throws Exception{
        return horizontal?400-field(f.view,"cx")*field(f.view,"zoom"):screenY(f,f.doc.currentPage(),0);
    }
    static void appendAnimation()throws Exception{
        for(boolean horizontal:new boolean[]{false,true}){
            String axis=horizontal?"left":"up";
            for(int percent:new int[]{50,100,250}){
                Fixture f=atLastEdge(horizontal,percent);
                pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
                double rest=incomingEdge(f,horizontal);
                pull(f,horizontal,MotionEvent.ACTION_MOVE,130);
                List<Double> first=paperEdges(f,horizontal);
                check(first.size()==2&&first.get(0)<rest-20&&first.get(1)<(horizontal?800:600),
                        axis+" pull visibly reveals the blank page before release at "+percent+"%");
                pull(f,horizontal,MotionEvent.ACTION_MOVE,180);
                List<Double> second=paperEdges(f,horizontal);
                check(second.size()==2&&second.get(0)<first.get(0)-10&&second.get(1)<first.get(1)-10,
                        axis+" both sheets advance with the finger");
                check(f.doc.pageCount()==1&&f.host.added==0,"preview does not allocate a document page");
                pull(f,horizontal,MotionEvent.ACTION_UP,180);
                android.os.SystemClock.now+=45;
                List<Double> released=paperEdges(f,horizontal);
                check(released.size()==2,"first release frame keeps both sheets");
                close(released.get(0),second.get(0),1,axis+" outgoing page stays put across release");
                close(released.get(1),second.get(1),1,axis+" preview becomes the real page without a jump");
                double target=focusedEdge(f,horizontal);
                android.os.SystemClock.now+=60;
                double middle=incomingEdge(f,horizontal);
                check(middle<released.get(1)&&middle>target,axis+" settling frame lies between pull and target");
                android.os.SystemClock.now+=300;
                close(incomingEdge(f,horizontal),target,1,axis+" settled page reaches its saved viewport");
                check(f.doc.pageCount()==2&&f.doc.currentPage()==1&&f.host.added==1,"settling adds exactly once");
            }
            Fixture f=atLastEdge(horizontal,100);
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            double rest=incomingEdge(f,horizontal);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,85);
            double pulled=paperEdges(f,horizontal).get(0);
            pull(f,horizontal,MotionEvent.ACTION_UP,85);
            close(paperEdges(f,horizontal).get(0),pulled,1,axis+" short pull starts returning from its release point");
            android.os.SystemClock.now+=50;
            double returning=paperEdges(f,horizontal).get(0);
            check(pulled<returning&&returning<rest,axis+" short pull eases back");
            android.os.SystemClock.now+=300;
            close(incomingEdge(f,horizontal),rest,1,"short pull restores the original paper");
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,150);
            pull(f,horizontal,MotionEvent.ACTION_CANCEL,150);
            paperEdges(f,horizontal);
            android.os.SystemClock.now+=350;
            close(incomingEdge(f,horizontal),rest,1,"cancel removes the preview");
            check(f.doc.pageCount()==1&&f.host.added==0,"return and cancellation preserve the page count");
            f.view.setMotionEnabled(false);
            pull(f,horizontal,MotionEvent.ACTION_DOWN,0);
            pull(f,horizontal,MotionEvent.ACTION_MOVE,150);
            check(paperEdges(f,horizontal).size()==2,"direct dragging still tracks the finger without animations");
            pull(f,horizontal,MotionEvent.ACTION_UP,150);
            close(incomingEdge(f,horizontal),focusedEdge(f,horizontal),1,"disabled animation lands immediately");
            check(f.doc.pageCount()==2&&f.host.added==1,"disabled animation still adds one page");
        }
    }
    static void turnFinger(Fixture f,int direction,int action,float distance){
        f.view.onTouchEvent(single(action,MotionEvent.TOOL_TYPE_FINGER,400-direction*distance,300));
    }
    static Canvas.Command inkMark(Fixture f,int color){
        Canvas canvas=new Canvas();
        f.view.draw(canvas);
        for(Canvas.Command c:canvas.commands){
            if(c.kind.equals("circle")&&c.color==color)return c;
        }
        throw new AssertionError("missing ink from page "+Integer.toHexString(color));
    }
    static double inkX(Fixture f,int color){return inkMark(f,color).x;}
    static void zoomedNeighbor(int direction)throws Exception{
        Fixture f=new Fixture(3);
        int color=0xff0c3868;
        f.view.setMotionEnabled(false);
        f.view.setHorizontalPages(true);
        f.view.setTool("hand",0xff000000,2,true);
        f.view.selectPage(1+direction);
        f.view.fit();
        f.view.setZoomPercent(300);
        drag(f,400,300,400-direction*90,230);
        double zoom=field(f.view,"zoom"),cx=field(f.view,"cx"),cy=field(f.view,"cy");
        // Two dots near the visible leading edge distinguish saved zoom from a fitted preview.
        for(int i=0;i<2;i++){
            double x=cx-direction*(340-i*50)/zoom;
            f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,color+i,4,
                    new double[]{x,cy-70/zoom},""));
        }
        Canvas.Command saved=inkMark(f,color);
        double spacing=inkX(f,color+1)-saved.x;
        f.view.selectPage(1);
        f.view.fit();
        f.view.setMotionEnabled(true);
        turnFinger(f,direction,MotionEvent.ACTION_DOWN,0);
        turnFinger(f,direction,MotionEvent.ACTION_MOVE,210);
        Canvas.Command preview=inkMark(f,color);
        check(preview.x>0&&preview.x<800,"panned neighbor appears inside the viewport");
        close(inkX(f,color+1)-preview.x,spacing,1,"preview uses stored magnification");
        close(preview.y,saved.y,1,"preview preserves vertical pan");
        check(f.view.zoomPercent()==100,"neighbor preview does not alter current zoom");
        turnFinger(f,direction,MotionEvent.ACTION_UP,210);
        close(inkX(f,color),preview.x,1,"zoomed neighbor stays aligned at release");
        android.os.SystemClock.now+=300;
        Canvas.Command landed=inkMark(f,color);
        close(landed.x,saved.x,1,"landing restores saved horizontal pan");
        close(landed.y,saved.y,1,"landing restores saved vertical pan");
        check(f.view.zoomPercent()==300,"landing restores saved magnification");
    }
    static void horizontalTurnAnimation()throws Exception{
        for(int direction:new int[]{1,-1}){
            zoomedNeighbor(direction);
            Fixture f=new Fixture(3);
            int source=0xff113355,neighbor=0xff883344,target=1+direction;
            f.view.setMotionEnabled(false);
            f.view.setHorizontalPages(true);
            f.view.selectPage(target);
            f.view.fit();
            double x=direction==1?30:f.doc.width-30;
            f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,neighbor,4,
                    new double[]{x,f.doc.height/2},""));
            double landing=inkX(f,neighbor);
            f.view.selectPage(1);
            f.view.fit();
            f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,source,4,
                    new double[]{f.doc.width/2,f.doc.height/2},""));
            f.view.setTool("pen",0xff000000,2,true);
            f.view.setMotionEnabled(true);
            double origin=inkX(f,source);
            turnFinger(f,direction,MotionEvent.ACTION_DOWN,0);
            turnFinger(f,direction,MotionEvent.ACTION_MOVE,75);
            double shortPull=inkX(f,source);
            check((origin-shortPull)*direction>20,"short turn drags the current ink");
            turnFinger(f,direction,MotionEvent.ACTION_UP,75);
            close(inkX(f,source),shortPull,1,"short turn returns from its release position");
            android.os.SystemClock.now+=45;
            double bounce=inkX(f,source);
            check((bounce-shortPull)*direction>0&&(origin-bounce)*direction>0,"short turn eases back");
            android.os.SystemClock.now+=300;
            close(inkX(f,source),origin,1,"short turn restores current page");
            check(f.doc.currentPage()==1,"short turn does not switch pages");
            check(f.view.canUndo(),"short turn keeps the original undo stack");

            turnFinger(f,direction,MotionEvent.ACTION_DOWN,0);
            turnFinger(f,direction,MotionEvent.ACTION_MOVE,140);
            turnFinger(f,direction,MotionEvent.ACTION_CANCEL,140);
            paperEdges(f,true);
            android.os.SystemClock.now+=300;
            close(inkX(f,source),origin,1,"system cancellation releases both papers");
            check(f.doc.currentPage()==1,"cancelled turn preserves current page");

            turnFinger(f,direction,MotionEvent.ACTION_DOWN,0);
            turnFinger(f,direction,MotionEvent.ACTION_MOVE,130);
            double early=inkX(f,neighbor);
            turnFinger(f,direction,MotionEvent.ACTION_MOVE,180);
            double outgoing=inkX(f,source),incoming=inkX(f,neighbor);
            check(incoming>0&&incoming<800,"adjacent ink is visible before release");
            close((early-incoming)*direction,50,2,"adjacent ink follows finger motion");
            check(f.doc.currentPage()==1&&f.view.visiblePage()==1,"preview keeps original selected");
            check(f.view.canUndo(),"previewing adjacent ink preserves the source undo stack");
            turnFinger(f,direction,MotionEvent.ACTION_UP,180);
            android.os.SystemClock.now+=45;
            close(inkX(f,source),outgoing,1,"outgoing ink stays aligned across release");
            close(inkX(f,neighbor),incoming,1,"neighbor stays aligned across release");
            android.os.SystemClock.now+=60;
            double middle=inkX(f,neighbor);
            check((incoming-middle)*direction>0&&(middle-landing)*direction>0,"neighbor advances toward saved position");
            android.os.SystemClock.now+=300;
            close(inkX(f,neighbor),landing,1,"neighbor settles at saved position");
            check(f.doc.currentPage()==target&&f.view.visiblePage()==target,"one turn selects the adjacent page");
            check(f.doc.pageCount()==3&&f.host.added==0,"turn never appends");

            f.view.setMotionEnabled(false);
            turnFinger(f,-direction,MotionEvent.ACTION_DOWN,0);
            turnFinger(f,-direction,MotionEvent.ACTION_MOVE,160);
            check(paperEdges(f,true).size()==2,"direct manipulation works without system animations");
            turnFinger(f,-direction,MotionEvent.ACTION_UP,160);
            close(inkX(f,source),origin,1,"disabled animations land immediately");
            check(f.doc.currentPage()==1&&f.doc.pageCount()==3,"opposite turn returns to source");
        }
    }
    static void shapeInteriorSelection()throws Exception{
        Fixture f=new Fixture("infinite",1);f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.CIRCLE,0xff333333,2,new double[]{-100,-100,100,100},""));
        f.view.setTool("lasso",0,2,true);f.view.setLassoFreeform(false);worldStroke(f,-10,-10,10,10);check(f.view.selectionCount()==0,"rectangle lasso does not select empty circle interior");
        f.doc.clearPage();f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0xff333333,2,new double[]{-100,-100,100,100},""));
        worldStroke(f,-90,60,-60,90);check(f.view.selectionCount()==0,"lasso does not select empty diagonal bounding-box corner");
        worldStroke(f,-10,-10,10,10);check(f.view.selectionCount()==1,"lasso selects actual diagonal path crossing");
    }
    static void readOnlyAndLegacy()throws Exception{
        Fixture f=new Fixture(1);stroke(f,200,150,300,200);int objects=f.doc.items().size();
        f.view.setHorizontalPages(true);f.view.fit();f.view.setTool("hand",0,2,true);f.view.setReadOnly(true);
        longEdgePull(f);check(f.doc.pageCount()==1,"read-only edge pull cannot append a page");
        f.view.setTool("pen",0,2,false);stroke(f,200,150,300,200);check(f.doc.items().size()==objects,"read-only blocks stylus even if tool is pen");
        time+=400;f.view.onTouchEvent(single(0,4,200,150));f.view.onTouchEvent(single(1,4,300,200));check(f.doc.items().size()==objects,"read-only blocks hardware eraser");
        f.view.addPage();f.view.insertPage(0);f.view.duplicatePage();f.view.deletePage();f.view.clearPage();f.view.putText("blocked",16,0xff000000);f.view.insertImage("blocked.png",20,20);f.view.undo();f.view.redo();
        check(f.doc.pageCount()==1&&f.doc.items().size()==objects,"read-only rejects public mutation APIs");
        f.view.setReadOnly(false);f.view.setTool("hand",0,2,true);f.view.fit();longEdgePull(f);check(f.doc.pageCount()==2,"control gesture really appends in editable hand mode");
        Fixture legacy=new Fixture("infinite",3);
        check(NoteEditorPresentation.hasPageNavigation(legacy.doc),"legacy multi-canvas keeps navigation");
        check(NoteEditorPresentation.pdfScope(legacy.doc).contains("3 张独立画布"),"legacy PDF scope includes all canvases");
        for(int i=0;i<3;i++){legacy.view.selectPage(i);legacy.view.putText("canvas "+i,16,0xff123456);}
        for(int i=0;i<3;i++){legacy.view.selectPage(i);check(legacy.doc.items().get(0).text.equals("canvas "+i),"legacy canvas remains reachable");check(NoteEditorPresentation.pagePosition(legacy.doc).equals("画布 "+(i+1)+"/3"),"legacy position label follows selection");}
        Fixture single=new Fixture("infinite",1);check(!NoteEditorPresentation.hasPageNavigation(single.doc),"new single infinite has location UI");check(NoteEditorPresentation.pagePosition(single.doc).equals("无限草稿"),"single infinite label");
    }

    static void insertionChoiceThroughCanvas(){
        Fixture f=new Fixture(3);
        for(int page=0;page<3;page++){f.view.selectPage(page);f.view.putText("original " + page,16,0xff123456);}
        int before=PageInsertionPosition.index(1,f.doc.pageCount(),true);
        f.view.insertPage(before);
        check(f.doc.pageCount()==4&&f.doc.currentPage()==1,"before choice selects inserted page");
        check(f.doc.pageItems(1).isEmpty(),"before choice creates blank page");
        check("original 1".equals(f.doc.pageItems(2).get(0).text),"before choice preserves target content after blank");
        int after=PageInsertionPosition.index(2,f.doc.pageCount(),false);
        f.view.insertPage(after);
        check(f.doc.pageCount()==5&&f.doc.currentPage()==3,"after choice selects inserted page");
        check(f.doc.pageItems(3).isEmpty(),"after choice creates blank page");
        check("original 1".equals(f.doc.pageItems(2).get(0).text)&&"original 2".equals(f.doc.pageItems(4).get(0).text),"after choice preserves neighbours");
    }

    /** Two fingers down 40 ms apart, lifted 40 and 60 ms later, starting `gap` ms after the previous event. */
    static void twoFingerTap(Fixture f,long gap,float ax,float ay,float bx,float by){
        long t=time+=gap;
        f.view.onTouchEvent(new MotionEvent(0,0,t,new int[]{4},new int[]{1},new float[]{ax},new float[]{ay}));
        f.view.onTouchEvent(new MotionEvent(5,1,t+40,new int[]{4,9},new int[]{1,1},new float[]{ax,bx},new float[]{ay,by}));
        f.view.onTouchEvent(new MotionEvent(6,0,t+80,new int[]{4,9},new int[]{1,1},new float[]{ax,bx},new float[]{ay,by}));
        f.view.onTouchEvent(new MotionEvent(1,0,t+100,new int[]{9},new int[]{1},new float[]{bx},new float[]{by}));
        time=t+100;
    }
    static void hover(Fixture f,int action,float x,float y){f.view.onHoverEvent(new MotionEvent(action,0,time+=20,new int[]{3},new int[]{2},new float[]{x},new float[]{y}));}
    /** The writing hand near the nib must not undo; the other hand, or a hand long after the pen left, still does. */
    static void palmTwoFingerUndo(){
        // 160 dpi stub: 6.3 px per mm, so the 80 mm hand zone is about 504 px around the nib.
        Fixture f=new Fixture(1);f.view.setTwoFingerUndoEnabled(true);
        stroke(f,300,200,340,220);stroke(f,300,260,340,280);check(f.doc.items().size()==2,"pen strokes drawn");
        hover(f,9,340,282);hover(f,7,342,284);
        twoFingerTap(f,75,330,480,450,480);
        check(f.doc.items().size()==2&&f.host.gestureUndos==0,"palm tap below the hovering nib does not undo");
        hover(f,7,342,284);
        twoFingerTap(f,75,420,300,540,300);
        check(f.doc.items().size()==2&&f.host.gestureUndos==0,"side of the hand beside the nib does not undo");
        hover(f,7,342,284);
        twoFingerTap(f,600,-320,480,-200,480);
        check(f.doc.items().size()==1&&f.host.gestureUndos==1,"other hand far from the nib still undoes and reports it");
        hover(f,7,342,284);
        twoFingerTap(f,600,300,40,420,40);
        check(f.doc.items().isEmpty()&&f.host.gestureUndos==2,"a tap well above the writing line still undoes");
        f.view.redo();f.view.redo();check(f.doc.items().size()==2,"redo restores both strokes");
        hover(f,7,342,284);hover(f,10,342,284);
        twoFingerTap(f,1500,330,480,450,480);
        check(f.doc.items().size()==1&&f.host.gestureUndos==3,"two new fingertips below a departed pen can undo");
        f.view.redo();
        twoFingerTap(f,PalmGuard.PEN_NEAR_MS,330,480,450,480);
        check(f.doc.items().size()==1&&f.host.gestureUndos==4,"once the pen has been away, a tap near the old nib still undoes");
        // Optional second-tap rule (pen long gone, so only the repeat decides).
        f.view.redo();f.view.setTwoFingerUndoTwice(true);
        twoFingerTap(f,PalmGuard.PEN_NEAR_MS,330,480,450,480);check(f.doc.items().size()==2,"first tap of a pair only arms");
        twoFingerTap(f,200,334,484,454,484);check(f.doc.items().size()==1&&f.host.gestureUndos==5,"second tap within the gap undoes once");
        twoFingerTap(f,900,330,480,450,480);check(f.doc.items().size()==1,"a lone later tap only arms again");
        f.view.setTwoFingerUndoTwice(false);
    }

    static void scratchpadIsEphemeral() {
        int saves = NoteStore.saves;
        Context context = new Context();
        NoteDocument doc = NoteDocument.create("grid","infinite");
        Host host = new Host();
        NoteCanvasView pad = NoteCanvasView.scratchpad(context,doc,host);
        pad.layout(0,0,800,600);
        pad.setTool("ballpoint",0xff264fa2,2,false);
        for (int input : new int[]{1,2}) {
            time += 500;
            pad.onTouchEvent(single(0,input,120,180));
            pad.onTouchEvent(single(2,input,340,260));
            pad.onTouchEvent(single(1,input,390,265));
            check(pad.canUndo() && !doc.items().isEmpty(),"scratchpad supports finger and pen input");
            pad.undo();
            check(doc.items().isEmpty() && pad.canRedo(),"scratchpad undo");
            pad.redo();
            check(!doc.items().isEmpty(),"scratchpad redo");
            pad.clearPage();
        }
        pad.save();
        pad.dispose();
        check(host.changes>0 && NoteStore.saves==saves,"scratchpad must not enqueue saves or write library files");
    }

    static void saveReceiptAndRetry(){
        for(int op=0;op<3;op++){
            Fixture f=new Fixture(1);
            NoteStore.failSave=true;
            try{
                if(op==0)f.view.addPage();else if(op==1)f.view.insertPage(0);else f.view.duplicatePage();
                check(f.doc.pageCount()==2&&f.host.failures==1,"failed page remains editable in memory");
                check(f.host.added==0&&f.host.durableChanges==0&&f.view.pageChangePending(),"failed page is not announced or indexed");
                check(!f.view.save()&&f.view.pageChangePending(),"failed final barrier keeps editor open");
            }finally{NoteStore.failSave=false;}
            f.view.retrySave();
            check(f.doc.pageCount()==2&&f.host.added==1&&f.host.durableChanges==1&&!f.view.pageChangePending(),"retry acknowledges only one page");
            f.view.save();
            check(f.host.added==1&&f.host.durableChanges==1,"a second flush does not announce the page again");
        }
        NoteImageLoader.Failures failures=new NoteImageLoader.Failures();
        failures.record("missing.png");
        check(failures.blocked("missing.png"),"temporary failure suppresses a decode loop");
        android.os.SystemClock.now+=5100;
        check(!failures.blocked("missing.png"),"failure expires without restarting the app");
    }
    static void exitReceiptAndRotation(){
        Fixture f=new Fixture(1);
        NoteStore.defer=true;
        try{
            NoteStore.failSave=true;
            f.view.addPage();
            NoteStore.failSave=false;
            f.view.retrySave();
            check(!f.view.isCurrentSaved(),"a scheduled write does not release the editor");
            NoteStore.responses.remove().run();
            check(f.host.failures==0&&!f.view.isCurrentSaved(),"an older error cannot cancel a newer barrier");
            f.view.setZoomPercent(130);
            NoteStore.responses.remove().run();
            check(!f.view.isCurrentSaved()&&f.host.added==0,"a resized viewport must save before finishing");
            NoteStore.responses.remove().run();
            check(f.view.isCurrentSaved()&&f.host.added==1,"latest revision releases the editor");
            f.view.retrySave();
            int writes=NoteStore.saves,receipts=f.host.saved;
            f.view.releaseAfterSave();
            NoteStore.responses.remove().run();
            check(NoteStore.saves==writes&&f.host.saved==receipts,"rotation releases the old view without another synchronous write or stale UI update");
            Host nextHost=new Host();
            NoteCanvasView next=new NoteCanvasView(f.context,f.doc,"qa",nextHost);
            next.layout(0,0,800,600);next.retrySave();
            NoteStore.responses.remove().run();
            check(next.isCurrentSaved()&&nextHost.saved==1&&next.document()==f.doc,"retained editor confirms the current snapshot");
        }finally{NoteStore.defer=NoteStore.failSave=false;NoteStore.responses.clear();}
    }
    static void missingPaste()throws Exception{
        Fixture f=new Fixture("infinite",1);
        f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.IMAGE,-1,1,new double[]{20,0,80,50},"image.png"));
        selectBox(f);f.view.copySelection();
        f.view.setTool("pen",0xff222222,2,true);
        NoteStore.missingImage=f.host.expectMissingImage=true;
        try{check(!f.view.pasteSelection(),"missing image reports failed paste");}
        finally{NoteStore.missingImage=f.host.expectMissingImage=false;}
        stroke(f,200,210,300,260);
        check(f.doc.items().size()==2&&f.doc.items().get(1).type==NoteDocument.STROKE,"failed paste leaves the pen selected");
    }

    static void interruptedTurns()throws Exception{
        for(int direction:new int[]{1,-1}){
            Fixture f=new Fixture(3);
            f.view.setHorizontalPages(true);f.view.setMotionEnabled(false);
            f.view.selectPage(direction>0?0:2);f.view.fit();f.view.setMotionEnabled(true);
            f.view.setTool("hand",0,2,true);
            turnFinger(f,direction,MotionEvent.ACTION_DOWN,0);
            turnFinger(f,direction,MotionEvent.ACTION_MOVE,160);
            turnFinger(f,direction,MotionEvent.ACTION_UP,160);
            paperEdges(f,true);
            android.os.SystemClock.now+=32;
            List<Double> before=paperEdges(f,true);
            turnFinger(f,direction,MotionEvent.ACTION_DOWN,0);
            List<Double> after=paperEdges(f,true);
            check(before.size()==2&&after.size()==2,"re-grabbing preserves the two visible sheets");
            for(int i=0;i<2;i++)close(after.get(i),before.get(i),.5,"touch down must not snap an in-flight turn");
            turnFinger(f,direction,MotionEvent.ACTION_MOVE,135);
            turnFinger(f,direction,MotionEvent.ACTION_UP,135);
            paperEdges(f,true);
            android.os.SystemClock.now+=350;
            check(paperEdges(f,true).size()==1&&f.doc.currentPage()==1+direction&&f.doc.pageCount()==3,"two rapid swipes advance exactly twice");
        }
        Fixture page=new Fixture(2);page.view.setHorizontalPages(true);page.view.fit();
        turnFinger(page,1,MotionEvent.ACTION_DOWN,0);
        turnFinger(page,1,MotionEvent.ACTION_MOVE,60);
        turnFinger(page,1,MotionEvent.ACTION_UP,60);
        paperEdges(page,true);android.os.SystemClock.now+=30;
        double rebound=paperEdges(page,true).get(0);
        turnFinger(page,1,MotionEvent.ACTION_DOWN,0);
        close(paperEdges(page,true).get(0),rebound,.5,"short pull is re-grabbed at its rendered position");
        turnFinger(page,1,MotionEvent.ACTION_MOVE,120);
        turnFinger(page,1,MotionEvent.ACTION_UP,120);
        check(page.doc.currentPage()==1,"re-grabbed pull can continue and commit");
    }

    static void samplesAndViewport()throws Exception{
        Fixture f=new Fixture(2);
        f.view.setZoomPercent(185);
        drag(f,400,300,325,240);
        double x=field(f.view,"cx"),y=field(f.view,"cy"),z=field(f.view,"zoom");
        f.view.selectPage(1);f.view.setZoomPercent(115);f.view.selectPage(0);
        close(field(f.view,"cx"),x,.001,"continuous page restores settled X");
        close(field(f.view,"cy"),y,.001,"continuous page restores settled Y");
        close(field(f.view,"zoom"),z,.001,"continuous page restores settled zoom");
        int local=f.view.localInvalidations;
        f.view.onTouchEvent(single(MotionEvent.ACTION_DOWN,2,320,240));
        MotionEvent move=single(MotionEvent.ACTION_MOVE,2,400,320);
        move.tilt=Float.NaN;
        f.view.onTouchEvent(move);
        f.view.onTouchEvent(single(MotionEvent.ACTION_UP,2,440,350));
        check(f.view.localInvalidations>local&&f.doc.items().size()==1,"real pen samples use bounded redraw and tolerate invalid tilt");
        f.view.selectPage(1);f.view.selectPage(0);f.view.undo();
        check(f.doc.items().isEmpty()&&f.view.canRedo(),"active page undo works after navigation");
        f.view.selectPage(1);f.view.selectPage(0);f.view.redo();
        check(f.doc.items().size()==1&&f.doc.pageItems(1).isEmpty(),"redo cannot affect a different page");
    }

    static void editor120()throws Exception{
        check(InkInput.pressure(.25f,1)>.25f&&InkInput.pressure(.25f,2)<.25f,"light and firm pressure response");
        check(InkInput.pressure(.85f,3)==InkInput.pressure(.05f,3),"fixed pressure");
        check(InkInput.pressure(Float.NaN,1)==.5f&&InkInput.pressure(2f,0)==1,"invalid pressure fallback");
        OneEuroFilter raw=OneEuroFilter.forStrength(0),strong=OneEuroFilter.forStrength(3);
        raw.filter(1,0,0);strong.filter(1,0,0);raw.filter(9,.9,0);strong.filter(9,.9,0);
        check(raw.x()==.9&&strong.x()<raw.x(),"filter intensity observable on slow movement");
        for(long heap:new long[]{64L<<20,128L<<20,512L<<20}){
            int bytes=NoteImageCache.budget(heap);
            check(bytes<=heap/10&&bytes<=20*1024*1024,"bounded bitmap cache");
            for(int n:new int[]{1,2,4,35,500,10000}){
                int edge=NoteImageCache.maxEdge(bytes,n);
                check(edge>0&&edge<=2048&&4L*edge*edge*n<=bytes,"visible bitmap group fits heap "+heap+" "+n);
            }
        }
        check(NoteImageLoader.sample(1280,256,192L<<20)==2,"preserve fine lines before filtered reduction");
        check(NoteImageLoader.sample(1280,256,64L<<20)==4,"smaller preview scratch budget for compact heap");
        check(NoteImageLoader.sample(1280,256,0)==8,"low-memory fallback");
        Bitmap source=new Bitmap(640,400),preview=NoteImageLoader.downscale(source,256);
        check(source.isRecycled()&&!preview.isRecycled()&&preview.getWidth()==256&&preview.getHeight()==160,"bounded filtered thumbnail");
        Bitmap slim=NoteImageLoader.downscale(new Bitmap(1,923),16);
        check(slim.getWidth()==1&&slim.getHeight()==16,"preserve thin images");
        check(preview==NoteImageLoader.downscale(preview,512)&&!preview.isRecycled(),"never upsample a small original");
        check(NoteImageCache.bucket(89)==128&&NoteImageCache.bucket(511)==512&&NoteImageCache.bucket(1100)==2048,"decode in stable size steps");
        Fixture f=new Fixture("infinite",1);
        long pen=f.doc.newId(),marker=f.doc.newId(),other=f.doc.newId();
        f.doc.add(new NoteDocument.Item(pen,NoteDocument.STROKE,0xff123456,3,new double[]{-100,0,100,0},"","",new float[]{.3f,.8f},NoteDocument.STYLE_PEN));
        f.doc.add(new NoteDocument.Item(marker,NoteDocument.STROKE,0x55ffcc00,15,new double[]{-80,0,120,0},"","",null,NoteDocument.STYLE_MARKER));
        f.doc.add(new NoteDocument.Item(other,NoteDocument.LINE,0xffcc0000,2,new double[]{-90,8,130,8},""));
        f.view.setTool("eraser",0,32,true);f.view.setWholeStrokeEraser(true);
        f.view.tuneInk(0,2,true,true,true,true,null);
        worldStroke(f,0,-45,0,40);
        check(f.doc.find(marker)==null&&f.doc.find(pen)!=null&&f.doc.find(other)!=null,"note marker-only whole erasing leaves other objects");
        check(f.host.autoReturn==1,"successful eraser stroke notifies the host once");
        worldStroke(f,0,-45,0,40);check(f.host.autoReturn==1,"missed eraser stroke never signals a switch");
        f.view.undo();
        f.view.setWholeStrokeEraser(false);
        f.view.tuneInk(0,1,true,true,true,false,0xff123456);
        worldStroke(f,0,-45,0,40);
        check(f.doc.items().size()==4&&f.doc.find(marker)!=null&&f.doc.find(other)!=null,"only the matching color splits");
        check(f.host.autoReturn==2,"filtered partial erase signals one successful action");
        f.view.undo();selectBox(f);check(f.view.selectionCount()==3,"selected ink group");
        f.view.alignSelection(0);
        close(f.doc.find(marker).left(),-100,.001,"align left of mixed strokes");
        f.view.undo();selectBox(f);f.view.rotateSelection(true);
        check(f.doc.find(pen).pressures[1]==.8f,"rotation retains pressure");
        close(f.doc.find(pen).left(),f.doc.find(pen).right(),.001,"horizontal stroke becomes vertical");
        f.view.rotateSelection(false);close(f.doc.find(pen).top(),0,.001,"inverse rotation");
        check(f.view.copySelection(),"copy selected objects");
        Fixture destination=new Fixture("A4",2);
        NoteCanvasView otherNote=new NoteCanvasView(destination.context,destination.doc,"other-note",new Host());
        otherNote.layout(0,0,800,600);
        check(otherNote.pasteSelection()&&destination.doc.items().size()==3,"cross-note group paste as one operation");
        otherNote.undo();check(destination.doc.items().isEmpty(),"group paste is one undo");
        otherNote.redo();check(destination.doc.items().size()==3,"group paste redo");
        String original=destination.doc.pageToken(0);
        check(otherNote.changePages(NoteDocument.PageChange.MOVE,new int[]{0},1)&&destination.doc.pageToken(1).equals(original),"active page identity after reorder");
        check(destination.doc.canUndo(),"reorder preserves original history");
        otherNote.setReadOnly(true);
        check(!otherNote.changePages(NoteDocument.PageChange.DELETE,new int[]{0},0)&&destination.doc.pageCount()==2,"read-only prevents page changes");
        check(!otherNote.pasteSelection(),"read-only prevents shared paste");
        NoteCanvasView scratch=NoteCanvasView.scratchpad(destination.context,NoteDocument.create("grid","infinite"),new Host());
        check(!scratch.hasClipboard()&&!scratch.pasteSelection(),"scratchpad has no access to shared clipboard");
    }
    private static void insertedPhotoAtJoin()throws Exception{
        Fixture f=new Fixture(2);f.view.setTool("hand",0xff000000,2,true);
        drag(f,400,550,400,-300);
        float top=screenY(f,1,0);
        check(top>0&&top<500,"page join visible");
        f.view.setTool("pen",0xff123456,4,true);stroke(f,350,top+16,420,top+20);
        check(f.doc.currentPage()==1,"insert on second sheet");
        double z=field(f.view,"zoom");double oldY=field(f.view,"cy");
        check(f.view.insertImage("album.jpg",900,3200),"insert portrait photo");
        NoteDocument.Item portrait=f.doc.items().get(f.doc.items().size()-1);
        check(screenY(f,1,portrait.top())>top+4&&screenY(f,1,portrait.bottom())<596,"lower handles clipped offscreen at page break");
        close((portrait.right()-portrait.left())/(portrait.bottom()-portrait.top()),9.0/32,.0001,"portrait aspect");
        close(field(f.view,"zoom"),z,.0001,"image insertion changed zoom");
        close(field(f.view,"cy"),oldY,.0001,"image insertion jumped page");
    }
    private static List<String> renderFingerprint(Fixture f,boolean hardware){
        Canvas c=new Canvas();c.hardware=hardware;f.view.draw(c);
        ArrayList<String> result=new ArrayList<>();
        for(Canvas.Command cmd:c.commands)result.add(cmd.kind+"/"+cmd.color+"/"+cmd.x+"/"+cmd.y+"/"+cmd.text);
        return result;
    }
    private static void checkLayer(Fixture f,String step){
        check(renderFingerprint(f,false).equals(renderFingerprint(f,true)),"display list differs from vectors: "+step);
    }
    private static void denseLayer(){
        Fixture f=new Fixture(2);
        f.view.setHorizontalPages(true);f.view.fit();
        for(int i=0;i<340;i++){
            int y=30+i;
            f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0xff203040,2,new double[]{45,y,80,y+6,140,y},""));
        }
        int start=RenderNode.recordings;
        checkLayer(f,"initial");
        check(RenderNode.recordings==start,"moving viewport allocated layer");
        checkLayer(f,"record");checkLayer(f,"reuse");
        check(RenderNode.recordings==start+1,"did not reuse static strokes");
        f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0xffff4030,4,new double[]{150,100,170,120},""));
        checkLayer(f,"append");check(RenderNode.recordings==start+1,"ordinary new ink rebuilt entire page");
        f.doc.add(new NoteDocument.Item(f.doc.newId(),NoteDocument.STROKE,0x55ffcc00,16,new double[]{160,90,167,146},""));
        checkLayer(f,"marker behind ink");check(RenderNode.recordings==start+2,"marker did not refresh overlay");
        f.doc.undo();checkLayer(f,"undo");f.doc.redo();checkLayer(f,"redo");
        f.view.setZoomPercent(170);checkLayer(f,"zoom");checkLayer(f,"zoom settled");
        f.view.setNightPageDisplay(true);checkLayer(f,"night");checkLayer(f,"night settled");
        int discarded=RenderNode.discards;
        f.view.trimMemory();check(RenderNode.discards>discarded,"trim retained dense layer");
        checkLayer(f,"after trim");checkLayer(f,"rebuilt");
        f.view.selectPage(1);checkLayer(f,"other sheet");
        f.view.selectPage(0);checkLayer(f,"back");
        int before=RenderNode.recordings;
        android.os.Build.VERSION.SDK_INT=28;checkLayer(f,"pre-29");checkLayer(f,"pre-29 reuse");
        android.os.Build.VERSION.SDK_INT=30;
        check(before==RenderNode.recordings,"old platform recorded new API layer");
        f.doc.clearPage();checkLayer(f,"delete");
    }
    public static void main(String[] args)throws Exception {
        insertedPhotoAtJoin();
        denseLayer();
        editor120();
        scratchpadIsEphemeral();
        try {
            PalmInputDispatchTest.run();
            saveReceiptAndRetry();
            exitReceiptAndRotation();
            missingPaste();
            interruptedTurns();
            samplesAndViewport();
            swipeToAppend();
            appendAnimation();
            horizontalTurnAnimation();
            palmTwoFingerUndo();shapeInteriorSelection();readOnlyAndLegacy();insertionChoiceThroughCanvas();editOperations();eraserPagesAndInfinite();presetsAndDisabledMenus();pinchAndRestore();boundaryEditing();selectionAndAppend();drawingIsolation();palmAndModes();menu();textDraftAndPageTarget();delayedImageTarget();delayedTextDismiss();System.out.println("PASS NoteViewQaTest "+assertions+" assertions (production Views, Android recording shims; not device rendering)");System.exit(0);}
        catch(Throwable error){error.printStackTrace();System.exit(1);}
    }
}
