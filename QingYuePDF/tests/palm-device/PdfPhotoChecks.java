package cn.qingyue.pdf;

import android.view.MotionEvent;
import java.util.UUID;

/** Drive the real PDF view using a normal finger, a stylus and a broad contact. */
public final class PdfPhotoChecks {
    public interface Check {void require(boolean condition,String name);}
    public interface Input {void send(int action,int tool,float x,float y,int elapsed,boolean palm);}
    private static final int FINGER=MotionEvent.TOOL_TYPE_FINGER,PEN=MotionEvent.TOOL_TYPE_STYLUS;
    private final PdfReaderView view;
    private final Check check;
    private final Input input;
    public PdfPhotoChecks(PdfReaderView view,Check check,Input input){
        this.view=view;this.check=check;this.input=input;
    }
    private void drag(int tool,float x,float y,float dx,float dy,boolean broad,boolean cancel){
        input.send(MotionEvent.ACTION_DOWN,tool,x,y,42,broad);
        input.send(MotionEvent.ACTION_MOVE,tool,x+dx*.5f,y+dy*.5f,25,broad);
        input.send(MotionEvent.ACTION_MOVE,tool,x+dx,y+dy,23,broad);
        input.send(cancel?MotionEvent.ACTION_CANCEL:MotionEvent.ACTION_UP,tool,x+dx,y+dy,12,broad);
    }
    public void run(){
        view.setHorizontalPaging(true);
        view.setZoomPercent(100);
        view.setTool(PdfReaderView.TOOL_BROWSE,0xff222222,.006f,28,true);
        ReaderDocument doc=new ReaderDocument();
        view.setReaderDocument(doc);
        int[] saves={0};
        view.overlayWriter((next,boxes)->{doc.replacePhotos(next);doc.replaceTextBoxes(boxes);saves[0]++;return true;});
        int page=view.page();
        float x=view.getWidth()*.5f,y=view.getHeight()*.5f;
        float w=HorizontalPaging.fitWidth(view.getWidth(),view.getHeight(),view.pageHeight(page),view.getResources().getDisplayMetrics().density*10);
        ReaderDocument.Photo photo=ReaderDocument.Photo.fit(UUID.randomUUID()+".png",page,600,360,view.photoArea());
        ReaderDocument.Box initial=photo.bounds;
        check.require(view.placePhoto(photo)&&view.hasPhotoSelection(),"Insert selects PDF image");
        drag(FINGER,x,y,w*.08f,w*.1f,false,false);
        ReaderDocument.Box moved=doc.photos().get(0).bounds;
        check.require(Math.abs(moved.left-initial.left-.08f)<.003&&Math.abs(moved.top-initial.top-.1f)<.003&&saves[0]==2,
                "One normal finger moves a PDF image once on release");
        x+=.08f*w;y+=.1f*w;
        drag(FINGER,x,y,-w*.06f,0,true,false);
        check.require(doc.photos().get(0).bounds==moved&&saves[0]==2,"Broad palm cannot move PDF image");
        drag(FINGER,x,y,w*.04f,w*.08f,false,true);
        check.require(doc.photos().get(0).bounds==moved&&saves[0]==2,"Canceled PDF image move does not persist");
        drag(PEN,x+(moved.right-moved.left)*w*.5f,y+(moved.bottom-moved.top)*w*.5f,-.12f*w,-.072f*w,false,false);
        ReaderDocument.Box scaled=doc.photos().get(0).bounds;
        check.require(scaled.right<moved.right-.11f&&Math.abs((scaled.right-scaled.left)/(scaled.bottom-scaled.top)-600f/360)<.005,
                "Stylus scales PDF image with the opposite corner fixed");
        drag(FINGER,x,y,-.04f*w,.04f*w,false,false);
        ReaderDocument.Box last=doc.photos().get(0).bounds;
        check.require(Math.abs(last.top-scaled.top-.04f)<.004&&saves[0]==4,"Fresh finger drags immediately after stylus resize");
        view.deletePhoto();
        check.require(doc.photos().isEmpty()&&!view.hasPhotoSelection(),"Delete clears image and visible handles");
        view.undo();check.require(doc.photos().get(0).bounds==last,"Undo restores exact image position");
        view.redo();check.require(doc.photos().isEmpty(),"Redo deletes only image");
        view.undo();
        view.setTool(PdfReaderView.TOOL_PEN,0xff444444,.006f,28,true);
        drag(PEN,x,y,-.04f*w,.04f*w,false,false);
        view.undo();check.require(doc.photos().get(0).bounds==last,"Ink written over a photo is undone before the photo");
        view.undo();check.require(doc.photos().get(0).bounds==scaled,"Second undo returns the preceding image position");
        view.redo();view.redo();check.require(doc.photos().get(0).bounds==last&&!view.canRedo(),"Mixed ink and photo redo order");
        view.setTool(PdfReaderView.TOOL_BROWSE,0xff222222,.006f,28,true);
        drag(FINGER,x,y,0,0,false,false);
        check.require(view.hasPhotoSelection(),"An existing PDF image can be selected by a normal tap");
        view.endPhotoSelection();
        check.require(!view.hasPhotoSelection(),"Done returns to ordinary PDF navigation");
        // A quick finger DOWN/UP with no MOVE must work as well as the long press above.
        input.send(MotionEvent.ACTION_DOWN,FINGER,x,y,100,false);
        input.send(MotionEvent.ACTION_UP,FINGER,x,y,0,false);
        check.require(view.hasPhotoSelection(),"Zero-duration normal-sized finger tap selects photo");
        check.require(view.groupSelectedPhoto(),"Directly selected image opens the shared selection menu");
        view.setTool(PdfReaderView.TOOL_LASSO,0xff222222,.006f,28,true);
        check.require(view.selectedObjects()!=null&&view.selectedObjects().photos.get(0)&&!view.hasPhotoSelection(),
                "Image becomes a one-object lasso selection without drawing another loop");
        view.setTool(PdfReaderView.TOOL_BROWSE,0xff222222,.006f,28,true);
        view.allowObjectEditing(false);
        drag(FINGER,x,y,0,0,false,false);
        check.require(!view.hasPhotoSelection(),"Read-only taps cannot edit a photo");
        view.allowObjectEditing(true);
        // Text, ink and images share a single chronological undo order on each page.
        ReaderDocument.TextBox text=new ReaderDocument.TextBox("sample",page,"abc",0xff113355,
                .45f,view.pageHeight(page)/2,.025f,1);
        check.require(view.changeTextBox(null,text)&&doc.textBoxes().size()==1,"Text inserted through overlay writer");
        view.undo();check.require(doc.textBoxes().isEmpty()&&doc.photos().size()==1,"Text undone before earlier photo or ink");
        view.redo();check.require(doc.textBoxes().size()==1,"Text redo");
        android.content.SharedPreferences prefs=view.getContext().getSharedPreferences("note_tools",0);
        boolean free=prefs.getBoolean("lassoFreeform",true);
        int mask=prefs.getInt("lassoFilter",15);
        try{
            prefs.edit().putBoolean("lassoFreeform",false).putInt("lassoFilter",15).apply();
            view.setTool(PdfReaderView.TOOL_LASSO,0xff222222,.006f,28,true);
            float cx=view.getWidth()*.5f,cy=view.getHeight()*.5f;
            drag(PEN,cx-w*.36f,cy-w*.28f,w*.72f,w*.56f,false,false);
            PdfObjectSelection mixed=view.selectedObjects();
            check.require(mixed!=null&&mixed.count()>=3&&mixed.photos.get(0)&&mixed.boxes.get(0)
                    &&!mixed.ink.isEmpty(),"Rectangle lasso includes images, text and ink");
            java.util.List<InkPage.Stroke> initialInk=view.visibleInk();
            drag(PEN,cx,cy,-w*.03f,w*.03f,false,false);
            check.require(view.hasInkSelection()&&doc.textBoxes().get(0).y>text.y&&
                    doc.photos().get(0).bounds.top>last.top&&view.visibleInk()!=initialInk,"Drag all three layers");
            view.undo();
            check.require(view.visibleInk()==initialInk&&doc.textBoxes().get(0)==text&&doc.photos().get(0).bounds==last,
                    "Compound undo restores all layers in one step");
            view.redo();
            check.require(view.visibleInk()!=initialInk&&doc.textBoxes().get(0)!=text,"Compound redo");
            view.undo();
            prefs.edit().putBoolean("lassoFreeform",true).putInt("lassoFilter",NoteEditorOps.IMAGE).apply();
            input.send(MotionEvent.ACTION_DOWN,PEN,cx-w*.25f,cy-w*.2f,60,false);
            input.send(MotionEvent.ACTION_MOVE,PEN,cx+w*.25f,cy-w*.2f,25,false);
            input.send(MotionEvent.ACTION_MOVE,PEN,cx+w*.25f,cy+w*.2f,25,false);
            input.send(MotionEvent.ACTION_UP,PEN,cx-w*.25f,cy+w*.2f,25,false);
            check.require(view.selectedObjects()!=null&&view.selectedObjects().photos.get(0)&&
                    view.selectedObjects().count()==1,"Free lasso honors picture-only filter");
            view.clearInkSelection();
            view.setTool(PdfReaderView.TOOL_PEN,0xffee2666,.022f,28,true);
            InkOptions.bind(view);
            NibCheck.run(view,check,cx-w*.19f,cy-w*.48f);
        }finally{prefs.edit().putBoolean("lassoFreeform",free).putInt("lassoFilter",mask).apply();}
    }

    private int prior;
    private float centerX,centerY,span;
    public void beginHold(int scenario){
        view.tuneInk(0,0,false,true,scenario!=1,false,null);
        view.setTool(PdfReaderView.TOOL_PEN,0xff4422cc,.008f,28,true);
        prior=view.visibleInk().size();
        centerX=view.getWidth()*.5f;centerY=view.getHeight()*.5f;
        float w=HorizontalPaging.fitWidth(view.getWidth(),view.getHeight(),view.pageHeight(view.page()),
                view.getResources().getDisplayMetrics().density*10);
        span=w*.21f;
        int segments=scenario==2?48:16;
        for(int i=0;i<=segments;i++){
            double t=i/(double)segments;
            float dx=scenario==2?(float)Math.cos(2*Math.PI*t):(float)(2*t-1);
            float dy=scenario==2?(float)Math.sin(2*Math.PI*t):0;
            input.send(i==0?MotionEvent.ACTION_DOWN:MotionEvent.ACTION_MOVE,PEN,
                    centerX+span*dx,centerY+span*dy,i==0?180:8,false);
        }
        if(scenario==4)view.tuneInk(0,0,false,false,false,false,null);
    }
    public void endHold(int scenario){
        check.require(view.visibleInk().size()==prior,"PDF hold remains a preview "+scenario);
        if(scenario==3){
            input.send(MotionEvent.ACTION_CANCEL,PEN,centerX+span,centerY,730,false);
            check.require(view.visibleInk().size()==prior,"Canceled corrected stroke is discarded");
            return;
        }
        input.send(MotionEvent.ACTION_UP,PEN,centerX+span,centerY+(scenario==0?span*.3f:0),730,false);
        check.require(view.visibleInk().size()==prior+1,"One item after hold "+scenario);
        InkPage.Stroke item=view.visibleInk().get(prior);
        if(scenario==0){
            check.require(item.kind==InkPage.KIND_LINE&&item.points.length==4&&item.points[3]>item.points[1],
                    "Hold corrects PDF line and lift adjusts endpoint");
        }else if(scenario==2){
            check.require(item.kind==InkPage.KIND_ELLIPSE,"Hold corrects PDF ellipse");
        }else{
            check.require(item.kind==InkPage.KIND_FREEHAND&&item.points.length==34&&item.pressures.length==17,
                    "Disabled correction preserves exactly the real samples "+scenario);
        }
        view.undo();
        check.require(view.visibleInk().size()==prior,"One undo after hold "+scenario);
    }
}
