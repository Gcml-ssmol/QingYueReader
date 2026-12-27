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
        view.photoWriter(next->{doc.replacePhotos(next);saves[0]++;return true;});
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
    }
}
