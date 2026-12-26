package cn.qingyue.pdf;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import java.util.Arrays;

/** Draw both real editors at hover, first contact and lift with the shared setting on/off. */
final class NibCheck {
    private final View view;
    private final float x,y;
    private long time=SystemClock.uptimeMillis()+1000;
    private long down=time;
    private int buttons;
    private NibCheck(View view,float x,float y){this.view=view;this.x=x;this.y=y;}
    static void run(View view,PdfPhotoChecks.Check check,float x,float y){
        new NibCheck(view,x,y).verify(check);
    }
    private void verify(PdfPhotoChecks.Check check){
        String label=view.getClass().getSimpleName();
        SharedPreferences prefs=GesturePreferences.open(view.getContext());
        boolean wasSet=prefs.contains(InkOptions.NIB),was=prefs.getBoolean(InkOptions.NIB,true);
        try{
            prefs.edit().putBoolean(InkOptions.NIB,true).apply();
            int[] blank=sample();
            event(MotionEvent.ACTION_HOVER_ENTER);
            check.require(!Arrays.equals(blank,sample()),label+" hover indicator is visible when enabled");
            prefs.edit().putBoolean(InkOptions.NIB,false).apply();
            check.require(Arrays.equals(blank,sample()),label+" turning the setting off clears an active hover indicator");
            if(android.os.Build.VERSION.SDK_INT>=24){
                check.require(hiddenCursor(MotionEvent.TOOL_TYPE_STYLUS),label+" requests a hidden stylus cursor");
                check.require(!hiddenCursor(MotionEvent.TOOL_TYPE_MOUSE),label+" leaves a mouse pointer alone");
            }
            event(MotionEvent.ACTION_HOVER_MOVE);
            check.require(Arrays.equals(blank,sample()),label+" no ring while disabled");
            event(MotionEvent.ACTION_HOVER_EXIT);
            event(MotionEvent.ACTION_DOWN);
            check.require(Arrays.equals(blank,sample()),label+" no transient first dot");
            event(MotionEvent.ACTION_UP);
            check.require(!Arrays.equals(blank,sample()),label+" tap still writes a real dot");
            if(view instanceof PdfReaderView)((PdfReaderView)view).undo();else ((NoteCanvasView)view).undo();
            check.require(Arrays.equals(blank,sample()),label+" committed tap has ordinary undo");
            event(MotionEvent.ACTION_DOWN);
            event(MotionEvent.ACTION_MOVE,18);
            check.require(!Arrays.equals(blank,sample()),label+" disabling the point does not delay a moving stroke until lift");
            event(MotionEvent.ACTION_UP,21);
            check.require(!Arrays.equals(blank,sample()),label+" moving ink is committed while the point is off");
            if(view instanceof PdfReaderView)((PdfReaderView)view).undo();else ((NoteCanvasView)view).undo();
            check.require(Arrays.equals(blank,sample()),label+" moving ink undo");
            int[] empty=sample();
            event(MotionEvent.ACTION_DOWN);
            event(MotionEvent.ACTION_MOVE,20);
            event(MotionEvent.ACTION_UP,20);
            int[] original=sample();
            buttons=MotionEvent.BUTTON_STYLUS_PRIMARY;
            event(MotionEvent.ACTION_DOWN);
            event(MotionEvent.ACTION_MOVE,24);
            event(MotionEvent.ACTION_UP,24);
            buttons=0;
            check.require(!Arrays.equals(original,sample())&&Arrays.equals(empty,sample()),label+" stylus side button erases temporarily");
            event(MotionEvent.ACTION_DOWN);
            event(MotionEvent.ACTION_UP);
            check.require(!Arrays.equals(empty,sample()),label+" pen writes immediately after releasing side button");
            for(int i=0;i<3;i++){
                if(view instanceof PdfReaderView)((PdfReaderView)view).undo();else ((NoteCanvasView)view).undo();
            }
            check.require(Arrays.equals(empty,sample()),label+" side-button undo is atomic");
            prefs.edit().putBoolean(InkOptions.NIB,true).apply();
            if(android.os.Build.VERSION.SDK_INT>=24)
                check.require(!hiddenCursor(MotionEvent.TOOL_TYPE_STYLUS),label+" allows the normal cursor again");
            event(MotionEvent.ACTION_DOWN);
            check.require(!Arrays.equals(blank,sample()),label+" point reappears when enabled");
            event(MotionEvent.ACTION_CANCEL);
            check.require(Arrays.equals(blank,sample()),label+" canceled down leaves no dot");
        }finally{
            if(wasSet)prefs.edit().putBoolean(InkOptions.NIB,was).apply();
            else prefs.edit().remove(InkOptions.NIB).apply();
        }
    }
    private boolean hiddenCursor(int type){
        MotionEvent.PointerProperties props=new MotionEvent.PointerProperties();
        props.toolType=type;props.id=0;
        MotionEvent.PointerCoords point=new MotionEvent.PointerCoords();point.x=x;point.y=y;
        int source=type==MotionEvent.TOOL_TYPE_MOUSE?InputDevice.SOURCE_MOUSE:InputDevice.SOURCE_STYLUS;
        MotionEvent e=MotionEvent.obtain(time,time,MotionEvent.ACTION_HOVER_MOVE,1,new MotionEvent.PointerProperties[]{props},
                new MotionEvent.PointerCoords[]{point},0,0,1,1,0,0,source,0);
        try{
            return android.view.PointerIcon.getSystemIcon(view.getContext(),android.view.PointerIcon.TYPE_NULL)
                    .equals(view.onResolvePointerIcon(e,0));
        }finally{e.recycle();}
    }
    private void event(int action){event(action,0);}
    private void event(int action,float delta){
        time+=37;
        if(action==MotionEvent.ACTION_DOWN)down=time;
        MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();
        prop.toolType=MotionEvent.TOOL_TYPE_STYLUS;prop.id=0;
        MotionEvent.PointerCoords pos=new MotionEvent.PointerCoords();
        pos.x=x+delta;pos.y=y;pos.pressure=.72f;pos.size=.04f;pos.touchMajor=5;
        MotionEvent e=MotionEvent.obtain(down,time,action,1,new MotionEvent.PointerProperties[]{prop},
                new MotionEvent.PointerCoords[]{pos},0,buttons,1,1,0,0,InputDevice.SOURCE_STYLUS,0);
        try{
            if(action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_EXIT||action==MotionEvent.ACTION_HOVER_MOVE)view.onHoverEvent(e);
            else view.dispatchTouchEvent(e);
        }finally{e.recycle();}
    }
    private int[] sample(){
        Bitmap bitmap=Bitmap.createBitmap(60,60,Bitmap.Config.ARGB_8888);
        try{
            Canvas c=new Canvas(bitmap);
            c.translate(30-Math.round(x),30-Math.round(y));view.draw(c);
            int[] data=new int[3600];bitmap.getPixels(data,0,60,0,0,60,60);return data;
        }finally{bitmap.recycle();}
    }
}
