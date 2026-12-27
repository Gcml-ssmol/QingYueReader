package cn.qingyue.pdf;

import android.os.Build;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import static android.view.MotionEvent.*;

/** Mixed streams where indexes reorder, an unrelated pointer is canceled or an ID is reused. */
public final class PalmOwnershipTest {
    private static final int NIB=4, PALM=6, NEW=11;
    private static int checks;
    private static long time;
    private static MotionEvent event(int action,int changed,int... ids){
        int[] tools=new int[ids.length];
        float[] coords=new float[ids.length];
        for(int i=0;i<ids.length;i++){
            tools[i]=ids[i]==NIB?TOOL_TYPE_STYLUS:TOOL_TYPE_FINGER;
            coords[i]=100+ids[i];
        }
        return new MotionEvent(action,changed,++time,ids,tools,coords,coords);
    }
    private static void assertTrue(boolean value,String message){
        if(!value)throw new AssertionError(message);
        checks++;
    }
    private static void pan(PalmEvents p,MotionEvent event,int action){
        assertTrue(p.route(event)==PalmEvents.Owner.PAN && p.panAction()==action,"intentional pan action "+action);
        assertTrue(!p.canTrackTap(),"mixed-stream pan cannot qualify for undo");
        if(action!=ACTION_CANCEL)assertTrue(event.getPointerId(p.panIndex())==NEW,"pan follows new finger ID");
    }
    private static PalmEvents writeWithPalm(){
        PalmEvents p=new PalmEvents(new DisplayMetrics());
        p.route(event(ACTION_DOWN,0,NIB));
        p.route(event(ACTION_POINTER_DOWN,1,NIB,PALM));
        p.route(event(ACTION_POINTER_UP,1,PALM,NIB));
        assertTrue(p.route(event(ACTION_MOVE,0,PALM))==PalmEvents.Owner.IGNORED,"surviving palm stays quarantined");
        return p;
    }
    public static void main(String[] args){
        int oldSdk=Build.VERSION.SDK_INT;
        try{
            Build.VERSION.SDK_INT=33;
            PalmEvents p=writeWithPalm();
            pan(p,event(ACTION_POINTER_DOWN,1,PALM,NEW),ACTION_DOWN);
            assertTrue(!p.hover(event(ACTION_HOVER_MOVE,0,NIB)),"hover cannot interrupt an acquired pan");
            pan(p,event(ACTION_MOVE,0,NEW,PALM),ACTION_MOVE);
            pan(p,event(ACTION_POINTER_UP,0,NEW,PALM),ACTION_UP);
            assertTrue(p.route(event(ACTION_MOVE,0,PALM))==PalmEvents.Owner.IGNORED,"released owner cannot hand over to old palm");
            pan(p,event(ACTION_POINTER_DOWN,0,NEW,PALM),ACTION_DOWN);
            MotionEvent canceledPalm=event(ACTION_POINTER_UP,0,PALM,NEW);
            canceledPalm.flags=FLAG_CANCELED;
            pan(p,canceledPalm,ACTION_MOVE);
            pan(p,event(ACTION_UP,0,NEW),ACTION_UP);
            assertTrue(!p.hover(event(ACTION_HOVER_MOVE,0,NIB)),"hover after lift lets the completed swipe settle");

            p=writeWithPalm();
            pan(p,event(ACTION_POINTER_DOWN,1,PALM,NEW),ACTION_DOWN);
            MotionEvent canceledFinger=event(ACTION_POINTER_UP,0,NEW,PALM);
            canceledFinger.flags=FLAG_CANCELED;
            pan(p,canceledFinger,ACTION_CANCEL);
            assertTrue(p.route(event(ACTION_MOVE,0,PALM))==PalmEvents.Owner.IGNORED,"canceled finger does not promote palm");
            pan(p,event(ACTION_POINTER_DOWN,1,PALM,NEW),ACTION_DOWN);
            pan(p,event(ACTION_CANCEL,0,PALM,NEW),ACTION_CANCEL);
            assertTrue(p.route(event(ACTION_POINTER_DOWN,1,PALM,NEW))==PalmEvents.Owner.BLOCKED,"canceled stream requires fresh DOWN");
            assertTrue(p.route(event(ACTION_MOVE,0,NEW,PALM))==PalmEvents.Owner.BLOCKED,"stale MOVE cannot restart the drag");
            assertTrue(p.route(event(ACTION_DOWN,0,NEW))==PalmEvents.Owner.FINGERS,"fresh DOWN may reuse the previous ID");
            System.out.println("PalmOwnershipTest passed: "+checks+" assertions");
        }finally{Build.VERSION.SDK_INT=oldSdk;}
    }
}
