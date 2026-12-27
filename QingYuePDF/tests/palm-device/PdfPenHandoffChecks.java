package cn.qingyue.palmcheck;

import android.os.Build;
import android.view.InputDevice;
import android.view.MotionEvent;
import cn.qingyue.pdf.PdfReaderView;
import cn.qingyue.pdf.ReaderDocument;

/** Exercise the real PDF View on an initially blank middle page, using physical pointer IDs. */
public final class PdfPenHandoffChecks {
    public interface Check { void require(boolean condition, String name); }
    private static final int NIB=5, PALM=12, FINGER=7, OTHER=3;
    private final PdfReaderView reader;
    private final Check check;
    private final float x,y,step;
    private long time,down;

    public PdfPenHandoffChecks(PdfReaderView reader, Check check, long start) {
        this.reader=reader;this.check=check;time=start;
        x=reader.getWidth()*.53f;y=reader.getHeight()*.38f;step=reader.getHeight()*.14f;
    }

    public long run() {
        reader.setHorizontalPaging(false);
        reader.setZoomPercent(150);
        reader.jumpTo(1,.5f);
        reader.setTool(PdfReaderView.TOOL_PEN,0xff222222,.006f,.025f,true);
        reader.setTwoFingerUndoEnabled(true);
        reader.setTwoFingerUndoTwice(false);
        require(!reader.canUndo(),"PDF handoff fixture starts with no ink");
        send(MotionEvent.ACTION_DOWN,NIB,x,y);send(MotionEvent.ACTION_MOVE,NIB,x+10,y);
        send(MotionEvent.ACTION_UP,NIB,x+12,y);
        float before=anchor();
        send(MotionEvent.ACTION_DOWN,FINGER,x,y);
        send(MotionEvent.ACTION_MOVE,FINGER,x,y+step);
        float first=anchor();
        require(moved(before,first),"Fresh finger beside the lifted nib pans on the first drag");
        send(MotionEvent.ACTION_HOVER_ENTER,NIB,x,y+step);
        send(MotionEvent.ACTION_HOVER_MOVE,NIB,x,y+step);
        send(MotionEvent.ACTION_MOVE,FINGER,x,y+2*step);
        require(moved(first,anchor()),"Stylus hover does not interrupt that PDF drag");
        float second=anchor();
        pair(MotionEvent.ACTION_POINTER_DOWN,1,FINGER,x,y+2*step,OTHER,x+64,y+2*step);
        pair(MotionEvent.ACTION_POINTER_UP,1,FINGER,x,y+2*step,OTHER,x+64,y+2*step);
        send(MotionEvent.ACTION_UP,FINGER,x,y+2*step);
        require(reader.canUndo()&&!reader.canRedo()&&!moved(second,anchor()),"Adding a finger to a drag does not undo or jump");
        send(MotionEvent.ACTION_HOVER_EXIT,NIB,x,y+step);

        reader.jumpTo(1,.5f);
        // Enable finger inking to ensure the mixed-stream exception only grants navigation.
        reader.setTool(PdfReaderView.TOOL_PEN,0xff222222,.006f,.025f,false);
        send(MotionEvent.ACTION_DOWN,NIB,x,y);
        pair(MotionEvent.ACTION_POINTER_DOWN,1,NIB,x,y,PALM,x+30,y+30);
        pair(MotionEvent.ACTION_MOVE,0,NIB,x+14,y,PALM,x+30,y+30);
        pair(MotionEvent.ACTION_POINTER_UP,0,NIB,x+14,y,PALM,x+30,y+30);
        before=anchor();send(MotionEvent.ACTION_MOVE,PALM,x+65,y+step);
        require(!moved(before,anchor()),"Contact already present during writing cannot take over");
        pair(MotionEvent.ACTION_POINTER_DOWN,1,PALM,x+65,y+step,FINGER,x,y);
        pair(MotionEvent.ACTION_MOVE,0,FINGER,x,y+step,PALM,x+65,y+step);
        first=anchor();
        require(moved(before,first)&&reader.zoomPercent()==150,"New finger moves PDF with old palm still down, even after pointer indices swap");
        pair(MotionEvent.ACTION_POINTER_UP,1,FINGER,x,y+step,PALM,x+65,y+step);
        send(MotionEvent.ACTION_MOVE,FINGER,x,y+2*step);
        require(moved(first,anchor()),"Lifting the palm first preserves the new finger's drag");
        send(MotionEvent.ACTION_UP,FINGER,x,y+2*step);
        reader.jumpTo(1,.5f);
        reader.setTool(PdfReaderView.TOOL_PEN,0xff222222,.006f,.025f,true);
        float spread=reader.getResources().getDisplayMetrics().density*72;

        send(MotionEvent.ACTION_DOWN,FINGER,x,y);
        pair(MotionEvent.ACTION_POINTER_DOWN,1,FINGER,x,y,OTHER,x+spread,y);
        if(Build.VERSION.SDK_INT>=33){
            event(MotionEvent.ACTION_POINTER_UP | (1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    new int[]{FINGER,OTHER},new float[]{x,x+spread},new float[]{y,y},MotionEvent.FLAG_CANCELED);
            send(MotionEvent.ACTION_UP,FINGER,x,y);
        }else{
            pair(MotionEvent.ACTION_CANCEL,0,FINGER,x,y,OTHER,x+spread,y);
        }
        require(reader.canUndo()&&!reader.canRedo(),"Canceled two-contact gesture preserves ink");
        send(MotionEvent.ACTION_DOWN,FINGER,x,y);
        pair(MotionEvent.ACTION_POINTER_DOWN,1,FINGER,x,y,OTHER,x+spread,y);
        pair(MotionEvent.ACTION_POINTER_UP,0,FINGER,x,y,OTHER,x+spread,y);
        send(MotionEvent.ACTION_UP,OTHER,x+spread,y);
        require(reader.canUndo()&&reader.canRedo(),"Deliberate two-finger tap undoes one of the two pen strokes");
        reader.undo();
        require(!reader.canUndo()&&reader.canRedo(),"The mixed-stream pan created no extra ink or undo step");
        reader.jumpTo(1,.5f);
        // Palm remains at index zero while the pen taps to position a PDF text box.
        final int[] placed={0};
        reader.setTextBoxListener(new PdfReaderView.TextBoxListener(){
            public void placed(int page,float px,float py){if(page==1&&px>=0&&py>=0)placed[0]++;}
            public void selected(ReaderDocument.TextBox box){}
            public void moved(ReaderDocument.TextBox box,float px,float py){}
        });
        reader.beginTextPlacement();
        send(MotionEvent.ACTION_DOWN,PALM,x+60,y+step);
        pair(MotionEvent.ACTION_POINTER_DOWN,1,PALM,x+60,y+step,NIB,x,y);
        pair(MotionEvent.ACTION_POINTER_UP,1,PALM,x+60,y+step,NIB,x,y);
        require(placed[0]==1,"Pen at pointer index one places text while a palm is resting");
        send(MotionEvent.ACTION_UP,PALM,x+60,y+step);
        require(placed[0]==1,"Palm lift never duplicates PDF text");
        reader.setTextBoxListener(null);
        return time;
    }

    private float anchor(){return reader.captureViewport().anchorY;}
    private static boolean moved(float a,float b){return Math.abs(a-b)>.002f;}
    private void require(boolean ok,String message){check.require(ok,message);}
    private void send(int action,int id,float px,float py){
        event(action,new int[]{id},new float[]{px},new float[]{py},0);
    }
    private void pair(int action,int changed,int a,float ax,float ay,int b,float bx,float by){
        int code=action | (changed<<MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        event(code,new int[]{a,b},new float[]{ax,bx},new float[]{ay,by},0);
    }
    private void event(int action,int[] ids,float[] xs,float[] ys,int flags){
        time+=12;
        if(action==MotionEvent.ACTION_DOWN)down=time;
        boolean pen=false;
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[ids.length];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[ids.length];
        for(int i=0;i<ids.length;i++){
            props[i]=new MotionEvent.PointerProperties();
            props[i].id=ids[i];
            props[i].toolType=ids[i]==NIB?MotionEvent.TOOL_TYPE_STYLUS:MotionEvent.TOOL_TYPE_FINGER;
            pen|=ids[i]==NIB;
            coords[i]=new MotionEvent.PointerCoords();
            coords[i].x=xs[i];coords[i].y=ys[i];coords[i].pressure=.6f;
            coords[i].size=.08f;coords[i].touchMajor=6;
        }
        MotionEvent e=MotionEvent.obtain(down,time,action,ids.length,props,coords,0,0,1,1,0,0,
                pen?InputDevice.SOURCE_STYLUS:InputDevice.SOURCE_TOUCHSCREEN,flags);
        try{
            if(action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_MOVE||action==MotionEvent.ACTION_HOVER_EXIT)
                reader.onHoverEvent(e);
            else reader.dispatchTouchEvent(e);
        }finally{e.recycle();}
    }
}
