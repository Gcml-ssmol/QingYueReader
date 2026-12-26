package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;
import static cn.qingyue.pdf.UiMetrics.dp;

/** Local one-pointer drag. No ClipData, global drag permissions, or screenshots of the editor. */
final class ToolDragScroll extends ScrollView {
    interface Host {
        void holding(boolean value);
        void pinHint(boolean visible,boolean active);
        void dropped(String id,ToolGrid target,int slot);
    }
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect trayBounds=new Rect(),gridBounds=new Rect(),penBounds=new Rect();
    private final float lift,edge;
    private Host host;
    private ToolGrid pinned,pens,source,destination;
    private View tray,header;
    private ToolTile lifted;
    private float x,y;
    private int pointer=-1,slot=-1;
    private boolean cancelChild,stepPending,overHeader;
    private long lastTick;
    private final Runnable scrollStep=new Runnable(){
        @Override public void run(){
            stepPending=false;
            if(lifted==null)return;
            float dy=speed();
            if(dy==0 || !canScrollVertically(dy<0?-1:1))return;
            long now=android.os.SystemClock.uptimeMillis();
            long dt=Math.max(1,Math.min(36,now-lastTick));
            lastTick=now;
            scrollBy(0,(int)Math.copySign(Math.max(1,Math.abs(dy*dt)),dy));
            update();
            stepPending=true;
            postOnAnimation(this);
        }
    };
    ToolDragScroll(Context c) {
        super(c);
        lift=dp(c,24);
        edge=dp(c,56);
        setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
    }
    void connect(Host host,View header,View tray,ToolGrid pinned,ToolGrid pens) {
        this.header=header;
        this.host=host;
        this.tray=tray;
        this.pinned=pinned;
        this.pens=pens;
    }
    boolean begin(ToolTile item){
        if(lifted!=null || pointer<0 || pinned==null || !(item.getParent() instanceof ToolGrid))return false;
        source=(ToolGrid)item.getParent();
        lifted=item;
        cancelChild=true;
        item.setPressed(false);
        item.setAlpha(.26f);
        host.holding(true);
        if(source!=pinned)host.pinHint(true,false);
        requestDisallowInterceptTouchEvent(true);
        setOverScrollMode(OVER_SCROLL_NEVER);
        update();
        invalidate();
        return true;
    }
    private float speed(){
        float zone=Math.min(edge,getHeight()*.24f);
        if(overHeader || zone<=0 || y< -edge || y>getHeight()+edge || x<0 || x>getWidth())return 0;
        float v=y<zone?y-zone:y>getHeight()-zone?y-getHeight()+zone:0;
        return Math.min(1f,Math.max(-1f,v/zone))*getResources().getDisplayMetrics().density*.87f;
    }
    private void bounds(View view,Rect out){
        view.getDrawingRect(out);
        offsetDescendantRectToMyCoords(view,out);
        out.offset(0,-getScrollY());
    }
    private void update(){
        if(lifted==null)return;
        bounds(tray,trayBounds);
        bounds(pinned,gridBounds);
        boolean inWindow=x>=0&&x<getWidth()&&y>=0&&y<getHeight();
        boolean inTray=inWindow&&y>=trayBounds.top&&y<trayBounds.bottom;
        int from=pinned.index(lifted.key);
        int at=-1;
        ToolGrid next=null;
        boolean quick=source!=pinned && x>=0 && x<getWidth() && y<0 && y>=-header.getHeight();
        if(quick!=overHeader){
            overHeader=quick;
            host.pinHint(true,quick);
        }
        if(quick){
            next=pinned;
            at=0;
        }else if(inTray){
            next=pinned;
            at=pinned.nearest(x-gridBounds.left,y-gridBounds.top,from<0);
        }else if(inWindow && source==pinned && y>=trayBounds.bottom){
            next=source; // -1 moves the tool out of the top shelf.
        }else if(inWindow && source==pens){
            bounds(pens,penBounds);
            if(penBounds.contains((int)x,(int)y)){
                next=pens;
                at=pens.nearest(x-penBounds.left,y-penBounds.top,false);
            }
        }
        if(destination==next && slot==at)return;
        boolean beep=destination!=null && next!=null && (destination!=next || at!=slot);
        destination=next;
        slot=at;
        if(next==pinned)pinned.preview(from,at);
        else pinned.preview(-1,-1);
        if(pens!=null){
            if(next==pens)pens.preview(pens.index(lifted.key),at);
            else pens.preview(-1,-1);
        }
        if(beep)performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
    }
    private void end(boolean accept){
        removeCallbacks(scrollStep);
        stepPending=false;
        pointer=-1;
        if(lifted==null)return;
        String id=lifted.key;
        int targetSlot=slot;
        ToolGrid target=destination;
        boolean quick=overHeader;
        overHeader=false;
        if(source!=pinned)host.pinHint(false,false);
        lifted.setAlpha(1f);
        pinned.release();
        if(pens!=null)pens.release();
        lifted=null;
        destination=source=null;
        slot=-1;
        host.holding(false);
        requestDisallowInterceptTouchEvent(false);
        setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        if(accept && target!=null){
            host.dropped(id,target,targetSlot);
            if(quick)scrollTo(0,0);
        }
        invalidate();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            end(false);
            pointer=event.getPointerId(0);
        }
        int index=event.findPointerIndex(pointer);
        if(index>=0){x=event.getX(index);y=event.getY(index);}
        if(lifted==null){
            if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_DOWN)pointer=-1;
            return super.dispatchTouchEvent(event);
        }
        if(cancelChild){
            cancelChild=false;
            MotionEvent stop=MotionEvent.obtain(event);
            stop.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(stop);
            stop.recycle();
        }
        if(index<0 || action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN){
            end(false);
            return true;
        }
        update();
        if(action==MotionEvent.ACTION_UP)end(true);
        else {
            invalidate();
            if(speed()!=0 && !stepPending){
                stepPending=true;
                lastTick=android.os.SystemClock.uptimeMillis();
                postOnAnimation(scrollStep);
            }
        }
        return true;
    }
    @Override protected void onDetachedFromWindow(){
        end(false);
        super.onDetachedFromWindow();
    }
    @Override protected void dispatchDraw(Canvas canvas){
        super.dispatchDraw(canvas);
        if(lifted==null)return;
        int w=lifted.getWidth(),h=lifted.getHeight();
        float radius=dp(getContext(),16);
        canvas.save();
        canvas.translate(Math.max(0,Math.min(getWidth()-w,x-w*.5f)),
                getScrollY()+Math.max(0,Math.min(getHeight()-h,y-h*.5f-lift)));
        paint.setColor(0x1e523521);
        canvas.drawRoundRect(-2,3,w+2,h+6,radius,radius,paint);
        paint.setColor(AppColors.SURFACE);
        canvas.drawRoundRect(0,0,w,h,radius,radius,paint);
        lifted.draw(canvas);
        canvas.restore();
    }
}
