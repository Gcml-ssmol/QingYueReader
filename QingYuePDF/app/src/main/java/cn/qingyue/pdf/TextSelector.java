package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.Toast;
import java.io.File;
import cn.qingyue.pdf.PdfSelectionLayout.Unit;

/** Selection owns only a confirmed hold, explicit selection mode, or a handle drag. */
final class TextSelector implements NoteCanvasView.TextInput {
    interface Actions { boolean perform(PdfSelectionMenu.Action action,PdfReaderView.TextSelection selection); }
    private final android.view.View view;
    private final TextSelectionSurface surface;
    private final PdfReaderView reader;
    private final PdfSelectionMenu menu;
    private final PdfSelectionLoader loader;
    private final PdfSelectionDecoration decor;
    private final float density,slop;
    private Actions actions;
    private PdfSelectionLayout source;
    private PdfSelectionRange range;
    private PdfReaderView.TextSelection result;
    private int page=-1,pointer=-1,pendingPage=-1,edgeBlock=-1;
    private float downX,downY,x,y,offsetX,offsetY;
    private boolean pen,armed,active,loading,scanning,hasPoint,dragged;
    private long frameTime;
    private boolean exploring,pinching,manual,wordPeek;
    private final Runnable retarget=this::retarget;
    private final Runnable edgeScroll=this::advance;
    private final Runnable warm=this::prefetch;
    private final Runnable hold=this::longPress;
    private final Runnable waiting=this::showWait;
    private final Runnable reflow=this::refresh;
    private final Runnable clearCue=this::clearCue;
    private int cuePage=-1;
    private java.util.List<ReaderDocument.Box> cue;
    TextSelector(PdfReaderView view,File pdf){
        this(TextSelectionSurface.reader(view),view,pdf);
    }
    TextSelector(NoteCanvasView view){
        this(TextSelectionSurface.note(view),null,null);
    }
    private TextSelector(TextSelectionSurface surface,PdfReaderView reader,File pdf){
        this.view=surface.view;this.surface=surface;this.reader=reader;
        menu=new PdfSelectionMenu(view,this);decor=new PdfSelectionDecoration(surface);
        loader=reader==null?null:new PdfSelectionLoader(view.getContext(),pdf);
        density=view.getResources().getDisplayMetrics().density;
        slop=Math.min(dp(7),ViewConfiguration.get(view.getContext()).getScaledTouchSlop());
    }
    boolean typed(){return source!=null&&source.typed;}
    private float dp(float n){return density*n;}
    private void tell(String message){Toast.makeText(view.getContext(),message,Toast.LENGTH_SHORT).show();}
    void actions(Actions callback){actions=callback;}
    public boolean active(){return active;}
    PdfReaderView.TextSelection result(){return result;}
    void trim(){if(loader!=null)loader.trim();}
    void close(){cancel();if(loader!=null)loader.close();actions=null;}
    void locate(ReaderSourceLink link){
        clearCue();
        if(loader==null||active||armed||link.quote.isEmpty())return;
        cuePage=link.page;
        loader.read(link.page,(layout,error)->{
            if(active||armed||cuePage!=link.page)return;
            if(layout==null){clearCue();return;}
            cue=layout.excerpt(link.quote,link.x,link.y);
            if(cue.isEmpty()){clearCue();return;}
            view.invalidate();
            view.postDelayed(clearCue,2400);
        });
    }
    private void clearCue(){
        if(cuePage<0)return;
        view.removeCallbacks(clearCue);
        if(cue==null)loader.cancel();
        cuePage=-1;cue=null;view.invalidate();
    }
    public void cancel(){
        clearCue();
        if(!armed&&!active&&page<0)return;
        disarm();
        view.removeCallbacks(waiting);view.removeCallbacks(edgeScroll);view.removeCallbacks(reflow);
        if(loader!=null)loader.cancel();
        menu.reset();decor.reset();surface.release();
        page=pointer=pendingPage=edgeBlock=-1;frameTime=0;
        active=loading=scanning=hasPoint=dragged=exploring=pinching=manual=wordPeek=false;
        view.removeCallbacks(retarget);
        source=null;range=null;result=null;
        view.invalidate();
    }
    private void disarm(){
        if(!armed)return;
        armed=false;view.removeCallbacks(warm);view.removeCallbacks(hold);
        if(!active){page=pointer=-1;hasPoint=false;if(loader!=null)loader.cancel();}
    }
    public void arm(MotionEvent e,PalmEvents.Owner owner){
        if((reader!=null&&actions==null)||active||armed)return;
        int at=e.getActionIndex(),action=e.getActionMasked();
        boolean stylus=owner==PalmEvents.Owner.PEN&&e.getToolType(at)==MotionEvent.TOOL_TYPE_STYLUS;
        if(!stylus&&(owner!=PalmEvents.Owner.FINGERS||e.getPointerCount()!=1))return;
        if(action!=MotionEvent.ACTION_DOWN&&!(stylus&&action==MotionEvent.ACTION_POINTER_DOWN))return;
        float sx=e.getX(at),sy=e.getY(at);
        int p=surface.pageAt(sy);
        if(!surface.inside(p,sx,sy))return;
        down(e,at);page=p;armed=true;
        int duration=ViewConfiguration.getLongPressTimeout();
        if(loader!=null&&duration>200)view.postDelayed(warm,Math.max(180,duration-160));
        view.postDelayed(hold,duration);
    }
    private void down(MotionEvent e,int index){
        pointer=e.getPointerId(index);pen=InkInput.isPen(e.getToolType(index));
        downX=x=e.getX(index);downY=y=e.getY(index);
        dragged=false;offsetX=offsetY=0;edgeBlock=-1;hasPoint=true;frameTime=0;
    }
    private void prefetch(){if(armed)loader.read(page,null);}
    private void longPress(){
        if(!armed)return;
        armed=false;
        if(!surface.canHold()){cancel();return;}
        PdfSelectionLayout typed=surface.boxAt(page,downX,downY);
        if(typed!=null){
            if(typed.size()==0||hit(typed,downX,downY,false)<0){cancel();return;}
            if(loader!=null)loader.cancel();
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            active=true;surface.take();loaded(typed,null);return;
        }
        if(reader==null){cancel();return;}
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        start(page);
    }
    void begin(){
        if(reader==null||actions==null)return;
        cancel();
        if(!reader.canStartText()){tell("页面准备好后再试");return;}
        manual=true;start(reader.page());
    }
    private void start(int number){
        active=true;surface.take();load(number);
    }
    private void load(int number){
        page=number;loading=true;source=null;
        menu.reset();view.removeCallbacks(waiting);view.postDelayed(waiting,170);
        loader.read(page,this::loaded);
    }
    private void showWait(){
        if(loading&&!scanning)menu.status("正在读取本页文字…");
        else if(active&&pendingPage>=0&&pointer<0)menu.status("正在读取相邻页…");
    }
    private void loaded(PdfSelectionLayout layout,String error){
        view.removeCallbacks(waiting);
        loading=scanning=false;
        if(!active)return;
        if(layout==null){
            if(source!=null){menu.hint(source.size()==0,source.scan);pointer=-1;}
            else cancel();
            tell(error);return;
        }
        source=layout;menu.hide();
        if(layout.size()==0||!hasPoint){
            pointer=-1;refresh();return;
        }
        pick();
    }
    private int hit(PdfSelectionLayout layout,float sx,float sy,boolean drag){
        float w=surface.width();
        return layout.hit((sx-surface.left())/w,(sy-surface.top(layout.page.page))/w,
                Math.min(.025f,dp(pen?6:9)/w),drag);
    }
    private void pick(){
        int glyph=hit(source,downX,downY,false);
        if(glyph<0){
            // A blank margin is not a proxy for the first or last word on the page.
            pointer=-1;hasPoint=false;refresh();return;
        }
        int[] interval=source.expand(glyph,glyph,Unit.WORD);
        range=new PdfSelectionRange(source,interval[0],interval[1]);
        range.beginWord();result=null;menu.reset();wordPeek=true;
        if(dragged)move();
        if(pointer<0&&pendingPage<0&&result==null)finishRange();
        view.invalidate();
    }
    void recognize(){
        if(!active||source==null||source.scan||loading)return;
        loading=scanning=true;menu.status("本机识别中…");pointer=-1;dragged=false;
        loader.recognize(source,new PdfSelectionLoader.Callback(){
            @Override public void progress(int percent){if(scanning)menu.progress(percent);}
            @Override public void loaded(PdfSelectionLayout layout,String error){TextSelector.this.loaded(layout,error);}
        });
    }
    void expand(Unit unit){
        if(source==null||source.size()==0||loading)return;
        if(range==null)range=new PdfSelectionRange(source,0,source.last());
        else range.expand(unit);
        menu.afterExpansion();finishRange();
    }
    void act(PdfSelectionMenu.Action action){
        if(result==null)return;
        if(action==PdfSelectionMenu.Action.COPY){
            boolean copied=reader!=null?reader.copySelectedText():copy(view.getContext(),result.text);
            if(!copied){tell("无法复制，请缩短选区后重试");return;}
            if(android.os.Build.VERSION.SDK_INT<33)tell("文字已复制");
            cancel();
        }else if(actions!=null&&actions.perform(action,result))cancel();
    }
    static boolean copy(android.content.Context context,String text){
        if(text==null||text.isEmpty()||text.length()>200000)return false;
        try{
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)
                    context.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if(clipboard==null)return false;
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("晴阅摘录",text));return true;
        }catch(RuntimeException unavailable){return false;}
    }
    private void retarget(){
        if(!exploring||dragged||pointer<0||range==null)return;
        if(reselect(true))view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }
    /** A fresh hold can also land on a page reached by panning, outside the old range. */
    private boolean reselect(boolean hold){
        int target=reader==null?page:surface.pageAt(downY);
        if(pickAddedText(target))return true;
        PdfSelectionLayout p=typed()&&reader!=null?null:range.page(target);
        if(p==null){
            if(reader==null||!surface.inside(target,downX,downY)||(!hold&&!typed()))return false;
            exploring=false;range=null;result=null;
            load(target);view.invalidate();return true;
        }
        if(hit(p,downX,downY,false)<0)return false;
        exploring=false;source=p;page=target;
        pick();return true;
    }
    private boolean pickAddedText(int number){
        if(reader==null||!surface.inside(number,downX,downY))return false;
        PdfSelectionLayout box=surface.boxAt(number,downX,downY);
        if(box==null||hit(box,downX,downY,false)<0)return false;
        loader.cancel();view.removeCallbacks(waiting);
        exploring=loading=false;page=number;source=box;
        pick();return true;
    }
    private void finishExplore(){
        view.removeCallbacks(retarget);
        exploring=dragged=false;pointer=-1;
        refresh();view.invalidate();
    }
    private void finishRange(){
        if(range==null||pendingPage>=0)return;
        pointer=-1;dragged=wordPeek=false;frameTime=0;
        view.removeCallbacks(edgeScroll);view.removeCallbacks(waiting);decor.reset();
        result=new PdfReaderView.TextSelection(range);
        menu.actions();view.invalidate();
    }
    private void refresh(){
        if(!active||loading||source==null||pinching||pointer>=0)return;
        if(range==null){manual=true;menu.hint(source.size()==0,source.scan);}
        else if(result!=null)menu.actions();
    }
    public void resized(){
        if(armed)disarm();
        if(!active)return;
        if(pointer>=0)abortGesture();
        view.removeCallbacks(reflow);view.post(reflow);
    }
    private void abortGesture(){
        if(exploring){finishExplore();return;}
        pointer=-1;view.removeCallbacks(edgeScroll);
        if(range==null){cancel();return;}
        if(pendingPage>=0){loader.cancel();pendingPage=-1;}
        range.cancelDrag();finishRange();
    }
    /** Runs after palm routing and before the undo recognizer. */
    public boolean dispatch(MotionEvent event,PalmEvents.Owner owner){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN)clearCue();
        if(!active&&!armed)return false;
        int a=event.getActionMasked(),changed=event.getActionIndex();
        int index=event.findPointerIndex(pointer);
        if(armed){
            boolean sameOwner=pen?owner==PalmEvents.Owner.PEN:owner==PalmEvents.Owner.FINGERS&&event.getPointerCount()==1;
            boolean moving=a==MotionEvent.ACTION_MOVE||pen&&changed!=index
                    &&(a==MotionEvent.ACTION_POINTER_DOWN||a==MotionEvent.ACTION_POINTER_UP);
            if(!moving||!sameOwner||index<0||Math.hypot(event.getX(index)-downX,event.getY(index)-downY)>slop)disarm();
        }
        if(!active)return false;
        if(pinching){
            if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_DOWN
                    ||owner!=PalmEvents.Owner.FINGERS){
                pinching=false;view.removeCallbacks(reflow);view.post(reflow);
            }
            // Let the original navigation recognizer finish exactly the stream it started.
            if(a!=MotionEvent.ACTION_DOWN)return false;
        }
        if(a==MotionEvent.ACTION_CANCEL||owner==PalmEvents.Owner.BLOCKED
                ||PalmEvents.palmCanceled(event)&&(!pen||changed==index)){
            if(pointer>=0)abortGesture();
            return true;
        }
        if(owner==PalmEvents.Owner.PAN){
            if(pointer>=0)abortGesture();
            return true;
        }
        if(a==MotionEvent.ACTION_POINTER_DOWN&&owner==PalmEvents.Owner.FINGERS&&event.getPointerCount()==2){
            if(range==null)cancel();
            else{
                if(pointer>=0)abortGesture();
                if(result==null){cancel();}
                else{pinching=true;menu.hide();}
            }
            surface.pinch(event);return true;
        }
        boolean penDown=owner==PalmEvents.Owner.PEN&&a==MotionEvent.ACTION_POINTER_DOWN&&
                event.getToolType(changed)==MotionEvent.TOOL_TYPE_STYLUS;
        if(a==MotionEvent.ACTION_DOWN||penDown){
            if(scanning)return true;
            if(penDown&&pointer>=0){abortGesture();if(!active)return true;}
            if(range!=null){
                int which=decor.hitHandle(range,event.getX(changed),event.getY(changed));
                if(which==0){
                    if(pendingPage>=0){cancel();return true;}
                    // A tap dismisses, a hold picks another word, and a drag pans without losing the range.
                    down(event,changed);exploring=true;
                    view.postDelayed(retarget,ViewConfiguration.getLongPressTimeout());return true;
                }
                down(event,changed);menu.reset();range.beginHandle(which<0);
                float w=surface.width();
                float[] offset=PdfTextGeometry.dragPoint(0,0,(x-surface.left())/w,
                        (y-surface.top(range.focus.page))/w,range.focus.box());
                offsetX=offset[0]*w;offsetY=offset[1]*w;
                result=null;view.invalidate();return true;
            }
            down(event,changed);
            int number=surface.pageAt(y);
            if(!surface.inside(number,x,y)){cancel();return !surface.canHold();}
            if(pickAddedText(number))return true;
            if(source!=null&&source.size()==0&&number==page){
                cancel();return !surface.canHold();
            }
            if(number!=page)load(number);
            else if(!loading&&source!=null){
                if(hit(source,x,y,false)<0){cancel();return !surface.canHold();}
                pick();
            }
            return true;
        }
        if(pointer<0)return true;
        if(index<0||pen!=(owner==PalmEvents.Owner.PEN)){
            abortGesture();return true;
        }
        boolean up=(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_POINTER_UP)&&changed==index;
        if(a==MotionEvent.ACTION_MOVE||up){
            float lastX=x,lastY=y;
            x=event.getX(index);y=event.getY(index);
            if(exploring){
                if(!dragged&&Math.hypot(x-downX,y-downY)>slop){
                    dragged=true;view.removeCallbacks(retarget);menu.hide();
                }
                if(dragged)surface.scroll(lastX-x,lastY-y);
                if(up){
                    if(dragged)finishExplore();
                    else{
                        view.removeCallbacks(retarget);pointer=-1;
                        if(!manual||!reselect(false))cancel();
                    }
                }
                return true;
            }
            if(Math.hypot(x-downX,y-downY)>dp(pen?2:3))dragged=true;
            if(dragged&&range!=null)move();
            if(up){
                pointer=-1;view.removeCallbacks(edgeScroll);
                if(range!=null&&pendingPage<0)finishRange();
                else if(pendingPage>=0)view.postDelayed(waiting,170);
            }
        }
        return true;
    }

    private void move(){
        if(range==null)return;
        int target=typed()?source.page.page:surface.pageAt(y+offsetY);
        PdfSelectionLayout p=range.page(target);
        if(p!=null){
            if(pendingPage>=0){loader.cancel();pendingPage=-1;}
            edgeBlock=-1;
            int i=hit(p,x+offsetX,y+offsetY,true);
            if(i>=0)range.drag(target,i);
            scheduleEdge();
        }else{
            boolean before=target<range.lowPage();
            int edge=before?range.lowPage():range.highPage();
            range.drag(edge,before?0:range.page(edge).last());
            int next=edge+(before?-1:1);
            if(next!=pendingPage&&next!=edgeBlock){
                pendingPage=next;
                loader.read(next,(layout,error)->{
                    if(range==null||pendingPage!=next)return;
                    pendingPage=-1;
                    if(layout==null||layout.size()==0||!range.add(layout)){
                        edgeBlock=next;
                        String reason=layout==null?error:layout.size()==0?"相邻页没有文字层，可先单独识别该页":"选取范围较大，请分段选择";
                        tell(reason);
                    }else move();
                    if(pointer<0&&pendingPage<0&&result==null)finishRange();
                });
            }
        }
        view.invalidate();
    }
    private float speed(float position,float extent){
        float margin=Math.min(dp(40),extent/5);
        if(margin<=0)return 0;
        float v=Math.max(-1,Math.min(1,position<margin?(position-margin)/margin:
                position>extent-margin?(position-extent+margin)/margin:0));
        return v*Math.abs(v)*dp(550);
    }
    private void scheduleEdge(){
        if(pointer<0||!dragged||pendingPage>=0||edgeBlock>=0)return;
        if(speed(x,view.getWidth())==0&&speed(y,view.getHeight())==0){frameTime=0;return;}
        if(frameTime==0){
            frameTime=SystemClock.uptimeMillis();
            view.removeCallbacks(edgeScroll);view.postOnAnimation(edgeScroll);
        }
    }
    private void advance(){
        long previous=frameTime;frameTime=0;
        if(pointer<0||previous==0||!dragged||range==null||pendingPage>=0||edgeBlock>=0)return;
        float dt=Math.min(40,Math.max(1,SystemClock.uptimeMillis()-previous))*.001f;
        float dx=speed(x,view.getWidth())*dt,dy=speed(y,view.getHeight())*dt;
        if(typed()){
            float first=surface.top(page)+source.box(0).top*surface.width();
            float last=surface.top(page)+source.box(source.last()).bottom*surface.width();
            if(dy<0&&first>=dp(28)||dy>0&&last<=view.getHeight()-dp(28))dy=0;
            if(dx<0&&surface.left()>=dp(12)||dx>0&&surface.left()+surface.width()<=view.getWidth()-dp(12))dx=0;
        }
        if(surface.scroll(dx,dy))move();
    }
    boolean needsPreview(){
        if(result==null||range==null)return false;
        return scanned()||decor.bottom(range.focus)-decor.top(range.focus)<dp(17);
    }
    boolean scanned(){
        if(result!=null)for(PdfSelectionRange.Part part:result.parts)if(part.layout.scan)return true;
        return false;
    }
    /** If the selection fills the viewport, try a paragraph break before covering a grip. */
    float coveredArea(int x,int y,int width,int height){
        float unit=surface.width(),left=surface.left(),area=0;
        for(PdfSelectionRange.Part part:result.parts){
            float top=surface.top(part.page);
            area+=part.layout.coverage((x-left)/unit,(y-top)/unit,(x+width-left)/unit,(y+height-top)/unit);
        }
        return area;
    }
    int vacantY(int margin,int floor,int height){
        if(range==null)return margin;
        float previous=margin;
        int fallback=range.reversed()?floor:margin;
        int inset=Math.round(dp(18));
        if(decor.top(range.first)<margin+height+inset&&decor.top(range.first)>=0)fallback=floor;
        if(decor.bottom(range.last)>floor-inset&&decor.bottom(range.last)<=view.getHeight())fallback=margin;
        float bestGap=0;
        int best=fallback;
        for(PdfSelectionRange.Part part:result.parts){
            float top=surface.top(part.page),w=surface.width();
            for(ReaderDocument.Box b:part.boxes){
                float start=top+b.top*w,end=top+b.bottom*w;
                if(end<margin||start>floor+height)continue;
                float gap=start-previous;
                if(gap>=height+2*inset&&gap>bestGap){
                    bestGap=gap;best=Math.round(previous+(gap-height)/2);
                }
                previous=Math.max(previous,end);
            }
        }
        if(bestGap>0)return best;
        if(floor>=previous+inset)return floor;
        int minY=Math.round(decor.top(range.first))+Math.round(dp(12));
        int maxY=Math.round(decor.bottom(range.last))-height-Math.round(dp(12));
        if(minY<=maxY&&maxY>=margin&&minY<=floor)
            return Math.min(floor,Math.max(margin,Math.min(maxY,Math.max(minY,fallback))));
        return fallback;
    }
    float anchorX(){
        if(range.first.page==range.last.page&&range.first.layout.rowStart(range.first.index)==range.last.layout.rowStart(range.last.index))
            return (decor.centerX(range.first)+decor.centerX(range.last))*.5f;
        return decor.centerX(range.focus);
    }
    float selectionTop(){return decor.top(range.first);}
    float selectionBottom(){return decor.bottom(range.last);}
    void shade(Canvas c,int page){
        if(range!=null)decor.shade(c,range.boxes(page),surface.width());
        else if(page==cuePage&&cue!=null)decor.shade(c,cue,surface.width());
    }
    public void draw(Canvas canvas){
        if(range!=null&&reader==null){
            float w=surface.width();
            int state=canvas.save();
            canvas.translate(surface.left(),surface.top(page));canvas.scale(w,w);
            shade(canvas,page);
            canvas.restoreToCount(state);
        }
        if(range!=null)decor.draw(canvas,range,pointer>=0&&!exploring,wordPeek&&!dragged,x,y);
    }
}
