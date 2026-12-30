package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.OverScroller;
import java.io.*;
import java.util.*;

/** A viewport over vector paper, including an unbounded two-dimensional canvas. */
public final class NoteCanvasView extends View {
    public static final int LASSO_HANDWRITING=NoteEditorOps.HANDWRITING,LASSO_GRAPHICS=NoteEditorOps.GRAPHICS,
            LASSO_TEXT=NoteEditorOps.TEXT,LASSO_IMAGE=NoteEditorOps.IMAGE,LASSO_ALL=NoteEditorOps.ALL;
    public interface Host {
        void changed();
        void error(String message);
        default void gestureUndone(){}
        default void readingScrolled(){}
        default void eraserFinished(){}
        default void pageAdded(){}
        default void pageAdded(int page){pageAdded();}
        default void pageChanged(){}
        default void viewportPageChanged(int page){}
        default void viewportSettled(){}
        default void saveStateChanged(boolean saving,String error){if(error!=null)error(error);}
    }
    interface TextInput {
        void arm(MotionEvent event,PalmEvents.Owner owner);
        boolean dispatch(MotionEvent event,PalmEvents.Owner owner);
        void draw(Canvas canvas);
        void resized();
        void cancel();
        boolean active();
    }
    private TextInput reading;
    void readingInput(TextInput value){reading=value;}
    boolean endReadingSelection(){
        if(reading==null)return false;
        boolean active=reading.active();
        reading.cancel();return active;
    }
    boolean canHoldText(){
        return initialized&&!disposed&&!temporary&&(readOnly||"hand".equals(tool)||"select".equals(tool))
                &&!multi&&!panStarted&&actionMode!=5&&slideItems==null&&paperTransition==null&&pagePull==0;
    }
    int readingPage(float y){
        return continuous()?pageLayout.hit(wx(gestureStartX),wyGlobal(y),document.pageCount()):document.currentPage();
    }
    NoteDocument.Item readingBoxAt(int page,float x,float y){
        if(page<0||page>=document.pageCount())return null;
        NoteDocument.Item result=objectAt(document.pageItems(page),wx(x),wyGlobal(y)-pageOffset(page));
        return result!=null&&result.type==NoteDocument.TEXT?result:null;
    }
    float readingX(double x){return sx(x);}
    float readingY(int page,double y){return (float)(getHeight()/2.0+(y+pageOffset(page)-cy)*zoom);}
    float readingWidth(NoteDocument.Item item){return (float)(Math.ceil(item.right()-item.left())*zoom);}
    void takeTextGesture(){
        endFling();clearGesture();recycleVelocity();multi=false;hovering=false;
        pinch.reset();twoFinger.reject();palmEvents.resetRepeat();pageDrag.reset();invalidate();
    }
    void startTextPinch(MotionEvent event){takeTextGesture();multi=true;setPinch(event);}
    boolean scrollForText(float dx,float dy){
        double beforeX=cx,beforeY=cy;
        cx+=dx/zoom;cy+=dy/zoom;constrainViewport();
        if(cx==beforeX&&cy==beforeY)return false;
        syncViewport();invalidate();return true;
    }
    private final NoteImageCache images;
    private final NoteDocument document;
    private final String noteId;
    private final boolean temporary;
    private final Host host;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final InkStrokeRenderer.Cache strokeCache=new InkStrokeRenderer.Cache(60000,512);
    private final NoteInkLayer inkLayer=new NoteInkLayer();
    private final TwoFingerTap twoFinger;
    private String tool="pen";
    private int color=0xff36302b;
    private float width=2;
    private boolean stylusOnly=true,twoFingerEnabled=true,disposed,initialized,readOnly,nightPageDisplay;
    private double cx,cy,zoom=1,baseZoom=1;
    private final ZoomBadge zoomBadge=new ZoomBadge();
    private long selected;
    private int active=-1,actionMode; // 1 ink/shape, 2 eraser, 3 pan, 4 image drag, 5 image resize, 6 lasso, 7 group move, 8 group scale
    private boolean activePen,multi,panStarted;
    private final PalmEvents palmEvents;
    private boolean twoFingerTwice;
    private final TouchNavigation.Pinch pinch;
    private final TouchNavigation.PageDrag pageDrag=new TouchNavigation.PageDrag();
    private double startX,startY,lastWorldX,lastWorldY;
    private float lastX,lastY;
    private float panTravel;
    private boolean scrollNotified;
    private boolean viewportPageDirty;
    private long saveRequest;
    private long durableRevision=-1;
    private boolean pendingPageChange;
    private String pendingAddedPage;
    private final Runnable saveViewport=()->{if(!disposed)enqueueSave();};
    private boolean horizontalPages;
    private final NotePageLayout pageLayout;
    private int renderPage, gesturePage=-1;
    private float gestureStartX,gestureStartY;
    private long lastDragTime;
    private static final float APPEND_DP = 96;
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean canPullPage, hintShown, showDirection;
    private float pagePull;
    private int turnDirection; // -1 previous, 1 next, 0 blank paper at the end
    private PaperTransition paperTransition;
    private PaperTransition carry;

    // Only the view moves during a pull. The document owns the final viewport as soon as we commit.
    private final class PaperTransition {
        final double oldX = cx, oldY = cy, oldZoom = zoom;
        final int oldCount = document.pageCount(), oldPage = document.currentPage();
        final int direction = turnDirection;
        final float distance = previewDistance();
        long start = -1;
        boolean committed;
        float progress,oldOffset,newOffset,releaseSpeed;
        long carryStart=-1;
        float duration(){
            float velocity=Math.min(1f,Math.abs(releaseSpeed)/dp(2400));
            return committed?245-85*velocity:165-35*velocity;
        }
    }
    private final Runnable hideDirection = () -> { showDirection = false; invalidate(); };
    private int resizeCorner;
    private NoteDocument.Item imageOriginal,imagePreview;
    private List<NoteDocument.Item> erasePreview;
    private boolean eraseFailed;
    private NoteDocument.Item preview;
    private final LinkedHashSet<Long> selection=new LinkedHashSet<>();
    private final ArrayList<double[]> lassoPath=new ArrayList<>();
    private final LinkedHashMap<Long,NoteDocument.Item> groupOriginal=new LinkedHashMap<>(),groupPreview=new LinkedHashMap<>();
    boolean pastePending;
    private boolean lassoFreeform=true,wholeStrokeEraser;
    private int lassoFilter=LASSO_ALL;
    private double[] groupBounds;
    // Wet ink: the stroke under the pen appends segments instead of rebuilding a preview item per sample.
    private final LiveInk live=new LiveInk();
    private final InkPrediction prediction;
    private final float[] predictedScreen=new float[InkPrediction.MAX_POINTS*2],predictedWorld=new float[InkPrediction.MAX_POINTS*2];
    private int predictedCount;
    private boolean unbufferedRequested;
    // Input of the sample being processed, set by sample() before begin()/move().
    private float samplePressure=1,sampleTilt,lastPressure=1;
    private long sampleTime,inkTime;
    private boolean samplePen,sampleButton;
    // One Euro smoothing (screen pixels): steady when slow, no trailing when fast.
    private OneEuroFilter smoothing=OneEuroFilter.forStrength(2);
    private int pressureCurve,stabilization=2;
    private boolean showNib=true,hoverEraser,allowPrediction=true,automaticShapes=true,onlyMarker;
    private Integer eraseColor;
    private PenDynamics dynamics=new PenDynamics(NoteInk.PLAIN);
    private double pressureSum,tiltSum,inkX,inkY;
    private int inkSamples;
    // Draw, then hold still: a straight line or an ellipse replaces the wobbly stroke.
    private final Runnable snapCheck=this::trySnap;
    private float holdX,holdY,hoverX,hoverY;
    private int snapType;
    private double snapX,snapY;
    private boolean hovering;
    private float eraserSize=30;
    // Inertia after a finger pan, and the slide between pages in paged mode.
    private static final int PAGE_SLIDE_MS=220;
    private final OverScroller scroller;
    private final Runnable flingStep=this::stepFling;
    private VelocityTracker velocity;
    private boolean flinging,motionEnabled=true;
    private int flingX,flingY;
    private List<NoteDocument.Item> slideItems,slidePending;
    private double slideCx,slideCy,slideZoom,pendingCx,pendingCy,pendingZoom;
    private int slideDirection;
    private long slideStarted;

    public NoteCanvasView(Context context,NoteDocument document,String noteId,Host host){
        this(context, document, noteId, host, false);
    }
    static NoteCanvasView scratchpad(Context context, NoteDocument document, Host host) {
        return new NoteCanvasView(context, document, null, host, true);
    }
    private NoteCanvasView(Context context,NoteDocument document,String noteId,Host host,boolean temporary){
        super(context);
        // Let the window handle hardware acceleration. A second, full-view texture would
        // need recomposition on every pen sample, even when the page beneath is stable.
        this.temporary=temporary;
        images=new NoteImageCache(this,noteId);
        this.document=document;this.noteId=noteId;this.host=host;pageLayout=document.infinite()?null:new NotePageLayout(document.width,document.height,24);twoFinger=new TwoFingerTap(dp(7));palmEvents=new PalmEvents(getResources().getDisplayMetrics());pinch=new TouchNavigation.Pinch(getResources().getDisplayMetrics().density);prediction=new InkPrediction(this,()->{if(predictedCount>0){predictedCount=0;invalidate();}});scroller=new OverScroller(context);setFocusable(true);setContentDescription("笔记画布，移动或选择工具下长按文本框选字，双指缩放");}
    public void setNightPageDisplay(boolean enabled){if(nightPageDisplay!=enabled){nightPageDisplay=enabled;invalidate();}}
    public boolean isNightPageDisplayEnabled(){return nightPageDisplay;}
    public void setTool(String tool,int color,float widthPt,boolean stylusOnly){
        finishGesture();
        if ("hand".equals(tool) && !"hand".equals(this.tool)) palmEvents.reset();
        this.tool=tool;this.color=color;this.width=Math.max(.2f,Math.min(100,widthPt));this.stylusOnly=stylusOnly;if(!"select".equals(tool)){selected=0;imagePreview=null;}if(!"lasso".equals(tool))selection.clear();invalidate();
    }
    /** Mirrors the system animation setting; the page slide is skipped when animations are off. */
    public void setMotionEnabled(boolean enabled){
        motionEnabled=enabled;
        if(!enabled){slideItems=null;paperTransition=null;carry=null;invalidate();}
    }
    /** Used when the pen's eraser end or side button erases while a writing tool is selected. */
    public void setEraserSize(float size){if(size>0&&size<=200)eraserSize=size;}
    private float eraserWidth(){return "eraser".equals(tool)?width:eraserSize;}
    public void setLassoFreeform(boolean freeform){finishGesture();lassoFreeform=freeform;invalidate();}
    public void setLassoFilter(int filter){filter&=LASSO_ALL;if(lassoFilter==filter)return;finishGesture();lassoFilter=filter;selection.clear();invalidate();}
    void tuneInk(int pressure,int stabilizer,boolean nib,boolean predict,boolean shapes,
                 boolean markers,Integer onlyColor){
        pressureCurve=pressure;
        if(stabilization!=stabilizer){
            stabilization=stabilizer;smoothing=OneEuroFilter.forStrength(stabilizer);
        }
        showNib=nib;allowPrediction=predict;automaticShapes=shapes;
        onlyMarker=markers;eraseColor=onlyColor;
        if(!predict){prediction.reset();predictedCount=0;}
        if(!shapes)removeCallbacks(snapCheck);
        if(!showNib)hovering=false;
        invalidate();
    }
    public void setWholeStrokeEraser(boolean whole){finishGesture();wholeStrokeEraser=whole;}
    public int selectionCount(){return selection.size();}
    public boolean hasClipboard(){return !temporary&&NoteClipboard.get()!=null;}
    String noteId(){return noteId;}
    String pasteTarget(){
        return temporary||disposed||readOnly||actionMode!=0?null:document.pageToken(document.currentPage());
    }
    public void setTwoFingerUndoEnabled(boolean enabled){twoFingerEnabled=enabled;twoFinger.reset();palmEvents.resetRepeat();}
    public void setTwoFingerUndoTwice(boolean twice){twoFingerTwice=twice;palmEvents.resetRepeat();}
    boolean isReadOnly(){return readOnly;}
    public void setReadOnly(boolean enabled){if(readOnly==enabled)return;endReadingSelection();cancelGesture();readOnly=enabled;selected=0;selection.clear();invalidate();}
    private boolean continuous(){return pageLayout!=null&&!horizontalPages;}
    public void setHorizontalPages(boolean horizontal){if(horizontalPages==horizontal)return;finishGesture();slideItems=null;syncViewport();if(initialized&&pageLayout!=null)cy+=horizontal?-pageLayout.top(document.currentPage()):pageLayout.top(document.currentPage());horizontalPages=horizontal;hintShown=false;baseZoom=fittedScale();constrainViewport();syncViewport();invalidate();}
    public int visiblePage(){return continuous()&&initialized?pageLayout.nearest(cy,document.pageCount()):document.currentPage();}
    public void selectPage(int index){selectPage(index, true);}

    private void selectPage(int index, boolean usePageSlide) {
        finishGesture();
        syncViewport();
        int from = document.currentPage();
        if (usePageSlide) captureSlide();
        document.selectPage(index);
        selected = 0;
        selection.clear();
        focusNewPage();
        if (usePageSlide) beginSlide(Integer.compare(index, from));
        persistPageChange();
    }
    public void addPage(){appendPage(true);}

    private void appendPage(boolean usePageSlide) {
        if (readOnly || disposed) return;
        finishGesture();
        syncViewport();
        try {
            if (usePageSlide) captureSlide();
            document.addPage();
            selected = 0;
            selection.clear();
            focusNewPage();
            if (usePageSlide) beginSlide(1);
            persistAddedPage();
        } catch (IllegalStateException error) {
            host.error(error.getMessage());
        }
    }
    public void insertPage(int index){if(disposed||readOnly)return;finishGesture();syncViewport();try{document.insertPage(index);selected=0;selection.clear();focusNewPage();persistAddedPage();}catch(IllegalStateException error){host.error(error.getMessage());}}
    private void focusNewPage(){
        if(continuous()&&initialized){
            if(document.viewportSaved){
                cx=document.centerX;
                zoom=limitZoom(document.zoom);
                cy=pageLayout.top(document.currentPage())+clamp(document.centerY,0,document.height);
            }else{
                cy=pageLayout.top(document.currentPage())+Math.min(document.height/2,getHeight()/(2*zoom));
            }
            constrainViewport();syncViewport();invalidate();
        }else{
            initialized=false;
            onSizeChanged(getWidth(),getHeight(),getWidth(),getHeight());
        }
    }
    public void movePage(int from,int to){changePages(NoteDocument.PageChange.MOVE,new int[]{from},to);}
    boolean changePages(NoteDocument.PageChange change,int[] indices,int destination){
        if(readOnly||disposed)return false;
        finishGesture();syncViewport();
        int before=document.currentPage();
        String token=document.pageToken(before);
        try{
            document.changePages(change,indices,destination);
            slideItems=null;paperTransition=null;carry=null;
            if(!token.equals(document.pageToken(document.currentPage()))){
                selected=0;selection.clear();focusNewPage();
            }else if(continuous()&&initialized){
                cy+=(document.currentPage()-before)*pageLayout.stride();
                constrainViewport();syncViewport();
            }
            if(change==NoteDocument.PageChange.COPY)persistAddedPage();
            else persistPageChange();
            return true;
        }catch(IllegalArgumentException|IllegalStateException error){
            host.error(error.getMessage());return false;
        }
    }
    private void persistAddedPage(){
        pendingAddedPage=document.pageToken(document.currentPage());
        persistPageChange();
    }
    private void persistPageChange(){
        pendingPageChange=true;
        changed();
    }
    public float previewDiameter(float widthPt){return (float)(widthPt*zoom);}
    public boolean canUndo(){return !readOnly&&document.canUndo();}
    public boolean canRedo(){return !readOnly&&document.canRedo();}
    public boolean hasSelection(){return selected!=0&&document.find(selected)!=null||!selection.isEmpty();}
    public NoteDocument.Item selectedText(){NoteDocument.Item item=document.find(selected);return item!=null&&item.type==NoteDocument.TEXT?item:null;}
    public boolean selectText(long itemId){finishGesture();NoteDocument.Item item=document.find(itemId);if(item==null||item.type!=NoteDocument.TEXT)return false;selected=itemId;selection.clear();invalidate();return true;}
    public boolean putText(String value,float size,int ink){
        if(readOnly||disposed)return false;finishGesture();if(value==null||value.trim().isEmpty()){host.error("请输入文字");return false;}
        NoteDocument.Item old=selectedText();double w=old==null?Math.min(300,Math.max(120,getWidth()*.55/zoom)):old.right()-old.left();
        if(!document.infinite())w=Math.min(w,document.width);
        double h=NoteTextLayout.height(value,size,ink,w),x=old==null?cx-w/2:old.left(),y=old==null?localCenterY()-h/2:old.top();
        if(!document.infinite()&&(w>document.width||h>document.height)){host.error("文本超出当前纸张，请缩短内容、缩小字号或改用无限画布");return false;}
        if(!document.infinite()){x=clamp(x,0,Math.max(0,document.width-w));y=clamp(y,0,Math.max(0,document.height-h));}
        try{NoteDocument.Item item=new NoteDocument.Item(old==null?document.newId():old.id,NoteDocument.TEXT,ink,size,new double[]{x,y,x+w,y+h},old==null?"":old.image,value);if(old==null)document.add(item);else document.replace(item);selected=item.id;tool="select";changed();return true;}catch(IllegalArgumentException e){host.error(e.getMessage());return false;}
    }
    private boolean fitsFiniteText(NoteDocument.Item item){
        if(document.infinite()||item.type!=NoteDocument.TEXT)return true;
        double w=item.right()-item.left();
        return item.left()>=0&&item.top()>=0&&item.right()<=document.width+1e-6&&item.bottom()<=document.height+1e-6
                &&item.bottom()-item.top()+1e-6>=NoteTextLayout.height(item.text,item.width,item.color,w);
    }
    private NoteDocument.Item scaledItem(NoteDocument.Item item,double x,double y,double factor){
        NoteDocument.Item scaled=NoteEditorOps.scaled(item,x,y,factor);
        return measuredItem(scaled);
    }
    private NoteDocument.Item measuredItem(NoteDocument.Item scaled){
        if(scaled.type!=NoteDocument.TEXT)return scaled;
        double w=scaled.right()-scaled.left();
        double h=NoteTextLayout.height(scaled.text,scaled.width,scaled.color,w);
        return new NoteDocument.Item(scaled.id,scaled.type,scaled.color,scaled.width,
                new double[]{scaled.left(),scaled.top(),scaled.right(),scaled.top()+h},scaled.image,scaled.text);
    }
    public long insertSource(ReaderSourceLink source){
        if(readOnly)return 0;finishGesture();if(disposed)return 0;
        String text=NoteSourceActions.body(source);double w=document.infinite()?360:Math.min(360,document.width-48);
        double h=NoteTextLayout.height(text,17,0xff36302b,w),x=cx-w/2,y=localCenterY()-h/2;
        if(!document.infinite()&&h>document.height-48){host.error("摘录超出当前纸张，请改用无限画布笔记");return 0;}
        if(!document.infinite()){x=clamp(x,0,document.width-w);y=clamp(y,0,document.height-h);}
        try{NoteDocument.Item item=new NoteDocument.Item(document.newId(),NoteDocument.TEXT,0xff36302b,17,new double[]{x,y,x+w,y+h},source.toUri(),text);document.add(item);selected=item.id;tool="select";changed();return item.id;}
        catch(IllegalArgumentException failure){host.error(failure.getMessage());return 0;}
    }
    public int zoomPercent(){return (int)Math.round(zoom/baseZoom*100);}
    public void setZoomPercent(int percent){finishGesture();zoom=limitZoom(baseZoom*percent/100.0);constrainViewport();syncViewport();invalidate();}
    private double limitZoom(double requested){return document.infinite()?ZoomLimits.noteInfiniteScale(requested,baseZoom):ZoomLimits.noteScale(requested,baseZoom);}
    public void deleteSelected(){if(readOnly)return;finishGesture();if(!selection.isEmpty()){deleteSelection();return;}if(hasSelection()){document.remove(selected);selected=0;changed();}}
    public boolean copySelection(){
        if(disposed||temporary)return false;
        finishGesture();
        try{NoteClipboard.copy(noteId,document.items(),selectedIds());return true;}
        catch(IllegalArgumentException e){host.error(e.getMessage());return false;}
    }
    public boolean cutSelection(){
        if(readOnly||!copySelection())return false;
        deleteSelection();
        return true;
    }
    public boolean pasteSelection(){
        NoteClipboard clip=NoteClipboard.get();
        if(readOnly||disposed||temporary||clip==null)return false;
        if(clip.images){
            if(!noteId.equals(clip.owner))return false; // Cross-note files require the asynchronous transfer.
            for(NoteDocument.Item item:clip.items)if(item.type==NoteDocument.IMAGE&&!NoteStore.imageExists(getContext(),noteId,item.image)){
                host.error("原图片已丢失，无法粘贴");return false;
            }
        }
        return pasteItems(clip.items,clip.imageFolder!=null);
    }
    boolean pasteItems(List<NoteDocument.Item> input,boolean fromPdf){
        if(readOnly||disposed||temporary||input.isEmpty())return false;
        finishGesture();
        if(document.items().size()+input.size()>NoteDocument.MAX_ITEMS){host.error("当前页对象数量已达上限，请换一页粘贴");return false;}
        try{
            List<NoteDocument.Item> clipboard=input;
            if(fromPdf){
                // PDF estimates line heights. Android's layout may take an extra line in a note.
                clipboard=new ArrayList<>(input.size());
                for(NoteDocument.Item item:input)clipboard.add(measuredItem(item));
            }
            double[] box=NoteEditorOps.bounds(clipboard,null);
            if(!document.infinite()){
                double scale=Math.min((document.width-2)/Math.max(1,box[2]-box[0]),(document.height-2)/Math.max(1,box[3]-box[1]));
                if(scale<1){
                    ArrayList<NoteDocument.Item> fitted=new ArrayList<>(clipboard.size());
                    for(NoteDocument.Item item:clipboard)fitted.add(scaledItem(item,box[0],box[1],scale));
                    clipboard=fitted;
                    box=NoteEditorOps.bounds(clipboard,null);
                    if(box[2]-box[0]>document.width||box[3]-box[1]>document.height){
                        host.error("选区超出纸张，请分批粘贴或改用无限草稿");return false;
                    }
                }
            }
            double dx=cx-(box[0]+box[2])/2,dy=localCenterY()-(box[1]+box[3])/2;
            if(!document.infinite()){dx=clamp(dx,-box[0],document.width-box[2]);dy=clamp(dy,-box[1],document.height-box[3]);}
            ArrayList<NoteDocument.Item> next=new ArrayList<>(document.items());
            LinkedHashSet<Long> pasted=new LinkedHashSet<>();
            for(NoteDocument.Item item:clipboard){
                NoteDocument.Item moved=NoteEditorOps.translated(item,dx,dy);
                if(!fitsFiniteText(moved)){host.error("文本超出当前纸张，请先调整文本框");return false;}
                long id=document.newId();next.add(moved.withId(id));pasted.add(id);
            }
            document.applyItems(next);
            selection.clear();selection.addAll(pasted);selected=0;tool="lasso";changed();
            return true;
        }catch(IllegalArgumentException|IllegalStateException error){host.error(error.getMessage());return false;}
    }
    void alignSelection(int edge){
        if(readOnly||disposed)return;
        finishGesture();
        try{
            List<NoteDocument.Item> next=NoteEditorOps.align(document.items(),selectedIds(),edge);
            if(!next.equals(document.items())){document.applyItems(next);changed();}
        }catch(IllegalArgumentException e){host.error(e.getMessage());}
    }
    boolean canRotateSelection(){return NoteEditorOps.canRotate(document.items(),selectedIds());}
    void rotateSelection(boolean clockwise){
        if(readOnly||disposed)return;
        finishGesture();
        try{
            Set<Long> ids=selectedIds();
            if(ids.isEmpty())return;
            List<NoteDocument.Item> next=NoteEditorOps.rotate(document.items(),ids,clockwise,document.width,document.height);
            document.applyItems(next);changed();
        }catch(IllegalArgumentException e){host.error(e.getMessage());}
    }
    public void deleteSelection(){if(readOnly)return;finishGesture();Set<Long> ids=selectedIds();if(ids.isEmpty())return;ArrayList<NoteDocument.Item> next=new ArrayList<>();for(NoteDocument.Item item:document.items())if(!ids.contains(item.id))next.add(item);document.applyItems(next);selection.clear();selected=0;changed();}
    public void recolorSelection(int rgb){if(readOnly)return;finishGesture();Set<Long> ids=selectedIds();if(ids.isEmpty())return;ArrayList<NoteDocument.Item> next=new ArrayList<>();for(NoteDocument.Item item:document.items())next.add(ids.contains(item.id)?NoteEditorOps.recolored(item,rgb):item);if(!next.equals(document.items())){document.applyItems(next);changed();}}
    /** Moves selected objects to the top of the page's drawing order. */
    public void bringSelectionForward(){reorderSelection(true);}
    /** Moves selected objects to the bottom of the page's drawing order. */
    public void sendSelectionBackward(){reorderSelection(false);}
    private void reorderSelection(boolean top){if(readOnly)return;finishGesture();Set<Long> ids=selectedIds();if(ids.isEmpty())return;ArrayList<NoteDocument.Item> chosen=new ArrayList<>(),other=new ArrayList<>();for(NoteDocument.Item item:document.items())(ids.contains(item.id)?chosen:other).add(item);ArrayList<NoteDocument.Item> next=new ArrayList<>(document.items().size());next.addAll(top?other:chosen);next.addAll(top?chosen:other);if(!next.equals(document.items())){document.applyItems(next);changed();}}
    public void scaleSelection(float requested){
        if(readOnly)return;
        finishGesture();
        Set<Long> ids=selectedIds();
        if(ids.isEmpty()||Float.isNaN(requested)||Float.isInfinite(requested)||requested<=0)return;
        double[] bounds=NoteEditorOps.bounds(document.items(),ids);
        if(bounds==null)return;
        double x=(bounds[0]+bounds[2])/2,y=(bounds[1]+bounds[3])/2;
        double factor=clamp(requested,.25,4);
        if(!document.infinite()&&factor>1){
            double horizontalLimit=Math.min(x,document.width-x)/Math.max(.001,(bounds[2]-bounds[0])/2);
            double verticalLimit=Math.min(y,document.height-y)/Math.max(.001,(bounds[3]-bounds[1])/2);
            factor=Math.min(factor,Math.max(1,Math.min(horizontalLimit,verticalLimit)));
        }
        if(Math.abs(factor-1)<.000001)return;
        ArrayList<NoteDocument.Item> next=new ArrayList<>(document.items().size());
        try{
            for(NoteDocument.Item item:document.items()){
                if(ids.contains(item.id)){
                    item=scaledItem(item,x,y,factor);
                    if(!fitsFiniteText(item)){host.error("缩放后文本超出当前纸张");return;}
                }
                next.add(item);
            }
            document.applyItems(next);
            changed();
        }catch(IllegalArgumentException error){host.error(error.getMessage());}
    }
    private Set<Long> selectedIds(){if(!selection.isEmpty())return new LinkedHashSet<>(selection);if(selected!=0&&document.find(selected)!=null)return Collections.singleton(selected);return Collections.emptySet();}
    public void duplicatePage(){int page=document.currentPage();changePages(NoteDocument.PageChange.COPY,new int[]{page},page+1);}
    public void clearPage(){if(readOnly)return;finishGesture();if(document.items().isEmpty())return;document.clearPage();selected=0;selection.clear();changed();}
    public void deletePage(){changePages(NoteDocument.PageChange.DELETE,new int[]{document.currentPage()},0);}
    public void resetOrigin(){finishGesture();if(!document.infinite()){fit();return;}cx=cy=0;syncViewport();invalidate();}
    public void undo(){if(readOnly)return;cancelGesture();if(document.undo()){selected=0;selection.clear();changed();}}
    public void redo(){if(readOnly)return;cancelGesture();if(document.redo()){selected=0;selection.clear();changed();}}
    public NoteDocument snapshot(){syncViewport();return document.copy();}
    public NoteDocument document(){return document;}
    /** Final write barrier before leaving the editor, switching documents or exporting. */
    public boolean save(){
        if(disposed)return false;
        finishGesture();syncViewport();removeCallbacks(saveViewport);
        if(temporary)return true;
        long request=++saveRequest;
        try{
            if(!NoteStore.save(getContext(),noteId,document))throw new IOException("笔记已移除或已有更新版本");
            saveResult(request,document.revision(),null);
            return true;
        }catch(IOException|RuntimeException e){saveResult(request,document.revision(),"笔记保存失败："+e.getMessage());return false;}
    }
    public void retrySave(){if(!disposed){finishGesture();syncViewport();enqueueSave();}}
    public boolean pageChangePending(){return pendingPageChange||viewportPageDirty;}
    public boolean isCurrentSaved(){return !pageChangePending()&&durableRevision==document.revision();}
    private void enqueueSave(){
        removeCallbacks(saveViewport);
        long request=++saveRequest;
        long revision=document.revision();
        if(temporary){saveResult(request,revision,null);return;}
        host.saveStateChanged(true,null);
        NoteStore.saveAsync(getContext(),noteId,document,
            error->post(()->saveResult(request,revision,error)),()->post(()->saveResult(request,revision,null)));
    }
    private void saveResult(long request,long revision,String error){
        if(disposed||request!=saveRequest)return;
        if(error==null){
            durableRevision=revision;
            if(revision!=document.revision()){
                // A resize or completed scroll can change the viewport while I/O is in flight.
                enqueueSave();
                return;
            }
        }
        if(!temporary)host.saveStateChanged(false,error);
        if(error!=null||!pendingPageChange)return;
        pendingPageChange=false;
        int added=document.pageIndex(pendingAddedPage);
        pendingAddedPage=null;
        host.pageChanged();
        if(added>=0)host.pageAdded(added);
    }
    public void dispose(){if(disposed)return;save();releaseAfterSave();}
    /** Use only after submitting the final pause snapshot or transferring the retained editor. */
    void releaseAfterSave(){
        endReadingSelection();reading=null;
        disposed=true;removeCallbacks(hideDirection);removeCallbacks(flingStep);removeCallbacks(saveViewport);
        removeCallbacks(snapCheck);recycleVelocity();slideItems=null;paperTransition=null;carry=null;
        trimMemory();
    }
    void trimMemory(){
        images.clear();strokeCache.clear();inkLayer.clear();
    }
    private void changed(){
        if(disposed)return;
        endReadingSelection();
        syncViewport();
        if(viewportPageDirty){
            viewportPageDirty=false;
            pendingPageChange=true;
            host.viewportSettled();
        }
        enqueueSave();host.changed();invalidate();
    }
    private double localCenterY(){return cy-(continuous()?pageLayout.top(document.currentPage()):0);}
    private void syncViewport(){
        if(!initialized)return;
        long before=document.revision();
        document.setViewport(cx,continuous()?clamp(localCenterY(),0,document.height):cy,zoom,true);
        if(before!=document.revision()&&!temporary&&!disposed){
            removeCallbacks(saveViewport);
            postDelayed(saveViewport,500);
        }
    }
    private double initialMagnification;
    void restoreMagnification(float ratio){if(!initialized&&ratio>=.5f&&ratio<=10f)initialMagnification=ratio;}
    float magnification(){return initialized?(float)(zoom/baseZoom):0;}
    private double fittedScale(){return ZoomLimits.noteBase(document.infinite()?getWidth()/700.0:continuous()?Math.max(1,getWidth()-dp(24))/document.width:Math.min(Math.max(1,getWidth()-dp(32))/document.width,Math.max(1,getHeight()-dp(32))/document.height));}
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);if(w<=0||h<=0)return;
        if(reading!=null)reading.resized();
        if (w != oldw || h != oldh) {paperTransition = null;carry=null;slideItems=null;}
        double magnification=zoom/baseZoom;
        baseZoom=fittedScale();
        if(!initialized){
            initialized=true;
            if(document.viewportSaved){
                cx=document.centerX;cy=continuous()?clamp(document.centerY,0,document.height)+pageLayout.top(document.currentPage()):document.centerY;
                zoom=initialMagnification>0?initialMagnification*baseZoom:document.zoom;
            }else fit();
            initialMagnification=0;
        }else if(w!=oldw||h!=oldh)zoom=magnification*baseZoom;
        constrainViewport();syncViewport();invalidate();
    }
    public void fit(){finishGesture();if(getWidth()==0||getHeight()==0){document.clearViewport();initialized=false;return;}baseZoom=fittedScale();zoom=baseZoom;cx=document.infinite()?0:document.width/2;cy=document.infinite()?0:(continuous()?pageLayout.top(document.currentPage())+Math.min(document.height/2,getHeight()/(2*zoom)):document.height/2);constrainViewport();syncViewport();invalidate();}
    public boolean insertImage(String name,int pixelWidth,int pixelHeight){
        if(readOnly)return false;
        finishGesture();
        if(disposed||getWidth()<=0||getHeight()<=0||pixelWidth<=0||pixelHeight<=0){
            host.error("画布尚未准备好，请稍后再插入图片");return false;
        }
        // When two pages share a viewport, place the four handles inside the visible
        // part of the selected sheet. Do not change its zoom or the original aspect ratio.
        double left=wx(0),right=wx(getWidth());
        double top=localCenterY()-getHeight()/(2*zoom),bottom=localCenterY()+getHeight()/(2*zoom);
        double availableW=(right-left)*.65,availableH=(bottom-top)*.70;
        if(!document.infinite()){
            left=Math.max(0,left);right=Math.min(document.width,right);
            top=Math.max(0,top);bottom=Math.min(document.height,bottom);
            if(right<=left||bottom<=top){
                host.error("当前页面不可见，请回到目标页面后重试");return false;
            }
            availableW=Math.min(availableW,(right-left)*.85);
            availableH=Math.min(availableH,(bottom-top)*.85);
        }
        double factor=Math.min(Math.min(360,availableW)/pixelWidth,availableH/pixelHeight);
        double w=pixelWidth*factor,h=pixelHeight*factor;
        double x=(left+right-w)*.5,y=(top+bottom-h)*.5;
        try{
            NoteDocument.Item item=new NoteDocument.Item(document.newId(),NoteDocument.IMAGE,Color.WHITE,1,
                    new double[]{x,y,x+w,y+h},name);
            document.add(item);selected=item.id;selection.clear();tool="select";changed();return true;
        }catch(IllegalArgumentException e){host.error(e.getMessage());return false;}
    }

    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);strokeCache.beginFrame();canvas.drawColor(AppColors.CANVAS);if(!initialized)return;
        images.begin();
        int animated=canvas.save();
        if(carry!=null)drawCarry(canvas);
        if (pagePull > 0 || paperTransition != null) drawPagePull(canvas);
        else if (slideItems != null) drawSlide(canvas);
        else drawVisiblePages(canvas, document.pageCount());
        canvas.restoreToCount(animated);
        images.end();
        renderPage=document.currentPage();
        if(carry==null&&paperTransition==null&&slideItems==null&&pagePull==0){
            NoteDocument.Item selectedItem=imagePreview!=null?imagePreview:selected==0?null:document.find(selected);
            if((reading==null||!reading.active())&&"select".equals(tool)&&selectedItem!=null&&(selectedItem.type==NoteDocument.IMAGE||selectedItem.type==NoteDocument.TEXT))drawSelection(canvas,selectedItem);
            if("lasso".equals(tool)){drawGroupSelection(canvas);drawLassoPath(canvas);}
        }
        if(actionMode==2){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(AppColors.ACCENT);canvas.drawCircle(sx(lastWorldX),sy(lastWorldY),(float)(eraserWidth()*zoom*.5),paint);}
        else if(hovering&&actionMode==0){
            float radius=hoverEraser?(float)(eraserWidth()*zoom*.5):Math.max(dp(2),(float)(width*zoom*.5));
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3));paint.setColor(Color.WHITE);
            canvas.drawCircle(hoverX,hoverY,radius,paint);
            paint.setStrokeWidth(dp(1.5f));paint.setColor(hoverEraser?AppColors.ACCENT:color);
            canvas.drawCircle(hoverX,hoverY,radius,paint);
        }
        zoomBadge.draw(canvas,getWidth(),getResources().getDisplayMetrics().density,zoom/baseZoom);
        drawPageHint(canvas);
        if(reading!=null)reading.draw(canvas);
    }

    private void drawVisiblePages(Canvas canvas, int count) {
        if (!continuous()) {
            drawPage(canvas, Math.min(document.currentPage(), count - 1));
            return;
        }
        int first = pageLayout.firstVisible(wyGlobal(0), count);
        int last = pageLayout.lastVisible(wyGlobal(getHeight()), count);
        for (int page = first; page <= last; page++) drawPage(canvas, page);
    }

    private float previewDistance() {
        float span = Math.max(1,horizontalPages ? getWidth() : getHeight());
        // Keep the usual release range 1:1. Resist only deliberate over-pull.
        float free = Math.min(span * .45f,turnDirection==0?dp(APPEND_DP*1.5f):span);
        if (pagePull <= free) return pagePull;
        float excess = pagePull - free;
        return free + excess / (1 + excess / (span * (turnDirection==0?.42f:.35f)));
    }

    /** Re-grab a returning preview, or keep the committed page at its last rendered position. */
    private void resumePageDrag(PaperTransition interrupted){
        if(interrupted==null||interrupted.start<0||actionMode!=3||activePen)return;
        if(interrupted.committed){
            if(horizontalPages)carry=interrupted;
            else {
                cy=interrupted.oldY+(cy-interrupted.oldY)*interrupted.progress+
                        interrupted.distance*(1-interrupted.progress)/zoom;
                constrainViewport();syncViewport();
            }
        }else{
            turnDirection=interrupted.direction;
            pagePull=interrupted.distance*(1-interrupted.progress);
            float resumed=turnDirection<0?-pagePull:pagePull;
            pageDrag.add(-resumed,0);
            if(horizontalPages)gestureStartX+=resumed;else gestureStartY+=resumed;
            panStarted=true;
        }
        invalidate();
    }

    /** Carry only one outgoing page across a quick second swipe, never a stack of bitmaps. */
    private void drawCarry(Canvas canvas){
        PaperTransition prior=carry;
        if(!horizontalPages||prior.oldPage>=document.pageCount()){carry=null;return;}
        long now=SystemClock.uptimeMillis();
        if(prior.carryStart<0&&(panStarted||active<0))prior.carryStart=now;
        float t=prior.carryStart<0?0:(now-prior.carryStart)/115f;
        if(t>=1){carry=null;return;}
        float remaining=(1-t)*(1-t);
        float direction=prior.direction<0?-1:1;
        float dx=(turnDirection<0?1:-1)*previewDistance();
        float oldOffset=prior.oldOffset*remaining-direction*(getWidth()+dp(12))*(1-remaining);
        int saved=canvas.save();
        double restX=cx,restY=cy,restZoom=zoom;
        try{
            canvas.translate(oldOffset+dx,0);
            canvas.clipRect(0,0,getWidth(),getHeight());
            cx=prior.oldX;cy=prior.oldY;zoom=prior.oldZoom;
            drawPage(canvas,prior.oldPage);
        }finally{
            cx=restX;cy=restY;zoom=restZoom;
            canvas.restoreToCount(saved);
        }
        canvas.translate(prior.newOffset*remaining,0);
        if(prior.carryStart>=0)postInvalidateOnAnimation();
    }

    private void drawPagePull(Canvas canvas) {
        PaperTransition transition = paperTransition;
        float progress = 0;
        boolean committed = transition != null && transition.committed;
        if (transition != null) {
            long now = SystemClock.uptimeMillis();
            if (transition.start < 0) transition.start = now;
            float t = (now - transition.start) / transition.duration();
            if (t >= 1) {
                paperTransition = null;
                drawVisiblePages(canvas, document.pageCount());
                return;
            }
            progress = 1 - (1 - t) * (1 - t) * (1 - t);
            transition.progress=progress;
            postInvalidateOnAnimation();
        }

        float pulled = transition == null ? previewDistance() : transition.distance;
        int count = transition == null ? document.pageCount() : transition.oldCount;
        int from = transition == null ? document.currentPage() : transition.oldPage;
        int direction = transition == null ? turnDirection : transition.direction;
        double restX = cx, restY = cy, restZoom = zoom;
        float edge = (horizontalPages ? getWidth() : getHeight()) + dp(12);
        float outgoing = pulled * (1 - progress);
        float incoming = edge - outgoing;
        if (committed) {
            // Meet the real page at its exact landing position, including margins at low zoom.
            if (direction == 0) {
                float landing = horizontalPages ? sx(0)
                        : (float)(getHeight() / 2.0 + (pageLayout.top(count) - cy) * zoom);
                incoming -= (edge - landing) * progress;
            }
            outgoing += progress * (horizontalPages ? edge : (float)((cy - transition.oldY) * zoom));
        }

        int saved = canvas.save();
        try {
            if (transition != null) {
                cx = transition.oldX;
                cy = transition.oldY;
                zoom = transition.oldZoom;
            }
            if (horizontalPages) {
                if(transition!=null)transition.oldOffset=direction<0?outgoing:-outgoing;
                canvas.translate(direction < 0 ? outgoing : -outgoing, 0);
                canvas.clipRect(0, 0, getWidth(), getHeight());
                drawPage(canvas, from);
            } else {
                canvas.translate(0, -outgoing);
                drawVisiblePages(canvas, count);
            }
        } finally {
            canvas.restoreToCount(saved);
            cx = restX;
            cy = restY;
            zoom = restZoom;
        }

        saved = canvas.save();
        try {
            if (direction != 0) {
                int target = from + direction;
                if (!committed) {
                    zoom = document.pageZoom(target, baseZoom);
                    cx = document.pageCenterX(target);
                    cy = document.pageCenterY(target);
                    constrainViewport();
                }
                // The visible paper edge enters first, even when fitted pages have wide margins.
                float margin = Math.max(0, sx(0));
                float travel = edge - margin;
                float offset = (travel - Math.min(pulled, travel)) * (1 - progress);
                if (!committed) offset += travel * progress;
                if(transition!=null)transition.newOffset=direction*offset;
                canvas.translate(direction * offset, 0);
                canvas.clipRect(0, 0, getWidth(), getHeight());
                drawPage(canvas, target);
                return;
            }
            // Preview blank paper with the actual template and night colors.
            if (horizontalPages) {
                if(transition!=null)transition.newOffset=incoming-sx(0);
                zoom = baseZoom;
                cx = getWidth() / (2 * zoom);
                cy = document.height / 2;
                canvas.translate(incoming, 0);
            } else {
                cy = getHeight() / (2 * zoom);
                canvas.translate(0, incoming);
            }
            drawPage(canvas, 0, Collections.emptyList());
        } finally {
            canvas.restoreToCount(saved);
            cx = restX;
            cy = restY;
            zoom = restZoom;
        }
    }

    private boolean fingerNavigates() {
        return !readOnly && !document.infinite() && ("hand".equals(tool)
                || stylusOnly && !"select".equals(tool) && !"lasso".equals(tool));
    }

    private boolean atDocumentEnd() {
        if (horizontalPages) {
            return document.currentPage() == document.pageCount() - 1 && sx(document.width) <= getWidth() + 1;
        }
        return wyGlobal(getHeight()) >= pageLayout.totalHeight(document.pageCount()) - 1 / zoom;
    }

    private void drawPageHint(Canvas canvas) {
        if (!fingerNavigates() || !document.canAddPage() || multi || turnDirection != 0 || slideItems != null || paperTransition != null || carry!=null) return;
        if (pagePull <= 0) {
            if (active >= 0 || flinging || hovering || !atDocumentEnd()) return;
            if (!hintShown) {
                hintShown = showDirection = true;
                removeCallbacks(hideDirection);
                postDelayed(hideDirection, 2300);
            }
            if (!showDirection) return;
        }
        float progress = Math.min(1f, pagePull / dp(APPEND_DP));
        String label = progress >= 1 ? "松手添加页面" : horizontalPages ? "← 左滑添加页面" : "↑ 上滑添加页面";
        hintPaint.setTextSize(dp(14));
        hintPaint.setTextAlign(Paint.Align.CENTER);
        float width = hintPaint.measureText(label) + dp(32);
        float left = horizontalPages ? getWidth() - width - dp(12) : (getWidth() - width) / 2;
        float top = horizontalPages ? (getHeight() - dp(40)) / 2 : getHeight() - dp(56);
        float right = left + width, bottom = top + dp(40);
        hintPaint.setColor(AppColors.SURFACE);
        canvas.drawRoundRect(left, top, right, bottom, dp(20), dp(20), hintPaint);
        hintPaint.setStyle(Paint.Style.STROKE);
        hintPaint.setStrokeWidth(dp(1));
        hintPaint.setColor(progress >= 1 ? AppColors.ACCENT : AppColors.BORDER);
        canvas.drawRoundRect(left, top, right, bottom, dp(20), dp(20), hintPaint);
        hintPaint.setStyle(Paint.Style.FILL);
        hintPaint.setColor(AppColors.INK);
        float baseline = top + dp(19) - (hintPaint.ascent() + hintPaint.descent()) / 2;
        canvas.drawText(label, left + width / 2, baseline, hintPaint);
        if (progress > 0) {
            hintPaint.setColor(AppColors.ACCENT);
            float end = left + dp(18) + (width - dp(36)) * progress;
            canvas.drawRoundRect(left + dp(18), bottom - dp(7), end, bottom - dp(4), dp(2), dp(2), hintPaint);
        }
    }
    private void drawPage(Canvas canvas,int page){drawPage(canvas,page,null);}
    /** {@code frozen} draws a page snapshot without any in-progress edit, for the outgoing page of a slide. */
    private void drawPage(Canvas canvas,int page,List<NoteDocument.Item> frozen){
        boolean current=frozen==null&&page==document.currentPage();
        renderPage=page;
        int clip=canvas.save();
        if(document.infinite())canvas.drawColor(nightPageDisplay?NightPageDisplay.PAPER:AppColors.PAPER);
        else{float l=sx(0),t=sy(0),r=sx(document.width),b=sy(document.height);paint.setColor(0x17000000);paint.setStyle(Paint.Style.FILL);canvas.drawRect(l-dp(2),t+dp(3),r+dp(2),b+dp(5),paint);paint.setColor(nightPageDisplay?NightPageDisplay.PAPER:AppColors.PAPER);canvas.drawRect(l,t,r,b,paint);canvas.clipRect(l,t,r,b);}
        drawPaper(canvas);
        List<NoteDocument.Item> items=frozen!=null?frozen:current&&erasePreview!=null?erasePreview:document.pageItems(page);
        boolean liveMarker = current && live.active() && live.style() == NoteInk.MARKER;
        int painted=0;
        if(current&&erasePreview==null&&imagePreview==null&&groupPreview.isEmpty()&&!liveMarker
                &&pagePull==0&&paperTransition==null&&slideItems==null&&carry==null){
            painted=inkLayer.draw(canvas,items,document.pageToken(page),document.pageRevision(page),
                getWidth(),getHeight(),cx,renderCenterY(),zoom,nightPageDisplay,
                target->drawObjects(target,items,true,false));
        }
        if(painted==0)drawObjects(canvas,items,current,liveMarker);
        else if(painted<items.size())drawObjects(canvas,items.subList(painted,items.size()),true,false);
        if(current&&preview!=null)drawItem(canvas,preview);
        if(current && live.active() && !liveMarker) drawLive(canvas);
        canvas.restoreToCount(clip);
    }
    private void drawObjects(Canvas canvas,List<NoteDocument.Item> items,boolean current,boolean liveMarker){
        double vl=wx(0),vt=wyGlobal(0)-pageOffset(renderPage),vr=wx(getWidth()),vb=wyGlobal(getHeight())-pageOffset(renderPage);
        NoteStrokes.paintPage(items, item -> {
            NoteDocument.Item shown = current && !groupPreview.isEmpty() ? groupPreview.get(item.id) : null;
            if (shown == null) shown = current && imagePreview != null && item.id == imagePreview.id ? imagePreview : item;
            double extra = shown.width * 2 + 20;
            if (shown.right() + extra < vl || shown.left() - extra > vr
                    || shown.bottom() + extra < vt || shown.top() - extra > vb) return;
            if (shown.type == NoteDocument.TEXT) drawText(canvas, shown);
            else drawItem(canvas, shown);
        }, liveMarker ? () -> drawLive(canvas) : null);
    }
    private void drawLive(Canvas canvas){
        // Only the transient first sample is optional. The committed tap remains a real stroke.
        if(!showNib && live.size()==1)return;
        for(int i=0;i<predictedCount;i++){predictedWorld[i*2]=(float)(wx(predictedScreen[i*2])-live.originX());predictedWorld[i*2+1]=(float)(wy(predictedScreen[i*2+1])-live.originY());}
        int saved=canvas.save();canvas.translate(sx(live.originX()),sy(live.originY()));canvas.scale((float)zoom,(float)zoom);
        int ink=nightPageDisplay?NightPageDisplay.ink(live.color()):live.color();boolean grain=live.style()==NoteInk.PENCIL;
        if(grain)PencilGrain.apply(paint,ink);
        live.draw(canvas,paint,ink,predictedWorld,predictedCount);
        if(grain)PencilGrain.clear(paint);
        canvas.restoreToCount(saved);
    }
    /** Paged mode: the previous page leaves with its own viewport while the new one follows it in. */
    private void drawSlide(Canvas canvas){
        float t=Math.min(1f,(SystemClock.uptimeMillis()-slideStarted)/(float)PAGE_SLIDE_MS),eased=1-(1-t)*(1-t)*(1-t);
        float span=getWidth()+dp(24),offset=eased*span*slideDirection;
        double restX=cx,restY=cy,restZoom=zoom;
        int saved=canvas.save();canvas.translate(-offset,0);cx=slideCx;cy=slideCy;zoom=slideZoom;
        try{drawPage(canvas,document.currentPage(),slideItems);}finally{cx=restX;cy=restY;zoom=restZoom;}
        canvas.restoreToCount(saved);
        saved=canvas.save();canvas.translate(span*slideDirection-offset,0);drawPage(canvas,document.currentPage(),null);canvas.restoreToCount(saved);
        if(t>=1)slideItems=null;else postInvalidateOnAnimation();
    }
    private void captureSlide(){
        slidePending=null;
        if(continuous()||document.infinite()||!initialized||getWidth()<=0||!motionEnabled)return;
        slidePending=document.pageItems(document.currentPage());pendingCx=cx;pendingCy=cy;pendingZoom=zoom;
    }
    private void beginSlide(int direction){
        List<NoteDocument.Item> from=slidePending;slidePending=null;
        if(from==null||direction==0||continuous())return;
        slideItems=from;slideCx=pendingCx;slideCy=pendingCy;slideZoom=pendingZoom;slideDirection=direction;slideStarted=SystemClock.uptimeMillis();invalidate();
    }
    private void drawPaper(Canvas canvas){if("blank".equals(document.template))return;double spacing="grid".equals(document.template)?20:28;while(spacing*zoom<dp(8))spacing*=2;double left=wx(0),top=wyGlobal(0)-pageOffset(renderPage),right=wx(getWidth()),bottom=wyGlobal(getHeight())-pageOffset(renderPage);if(!document.infinite()){left=Math.max(0,left);top=Math.max(0,top);right=Math.min(document.width,right);bottom=Math.min(document.height,bottom);}paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(.7f));paint.setColor(nightPageDisplay?NightPageDisplay.RULE:"grid".equals(document.template)?0xffe8ded1:0xffe2d5c5);double y=Math.ceil(top/spacing)*spacing;for(int n=0;n<1500&&y<=bottom;n++,y+=spacing)canvas.drawLine(sx(left),sy(y),sx(right),sy(y),paint);if("grid".equals(document.template)){double x=Math.ceil(left/spacing)*spacing;for(int n=0;n<1500&&x<=right;n++,x+=spacing)canvas.drawLine(sx(x),sy(top),sx(x),sy(bottom),paint);}}
    private void drawItem(Canvas canvas,NoteDocument.Item item){
        double[] p=item.points;if(item.type==NoteDocument.IMAGE){drawImage(canvas,item);return;}
        if(item.type==NoteDocument.STROKE){
            if(p.length==2){paint.setColor(nightPageDisplay?NightPageDisplay.ink(item.color):item.color);paint.setStyle(Paint.Style.FILL);canvas.drawCircle(sx(p[0]),sy(p[1]),Math.max(.3f,(float)(item.width*NoteInk.factor(item.pressures,0)*zoom/2)),paint);return;}
            // Huge spans cannot safely cancel float translations: preserve the original screen-space path.
            if(Math.max(Math.abs(p[0]-cx),Math.abs(p[1]-renderCenterY()))*zoom>1048576||Math.max(item.right()-item.left(),item.bottom()-item.top())*zoom>1048576){
                Path path=new Path();path.moveTo(sx(p[0]),sy(p[1]));for(int i=2;i<p.length;i+=2)path.lineTo(sx(p[i]),sy(p[i+1]));paint.setColor(nightPageDisplay?NightPageDisplay.ink(item.color):item.color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth((float)(item.width*zoom));paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);canvas.drawPath(path,paint);return;}
            int saved=canvas.save();canvas.translate(sx(p[0]),sy(p[1]));canvas.scale((float)zoom,(float)zoom);
            int ink=nightPageDisplay?NightPageDisplay.ink(item.color):item.color;boolean grain=item.style==NoteInk.PENCIL;
            if(grain)PencilGrain.apply(paint,ink);
            NoteStrokes.draw(strokeCache,canvas,paint,item==preview?null:item,p,item.pressures,ink,item.width);
            if(grain)PencilGrain.clear(paint);
            canvas.restoreToCount(saved);return;}
        paint.setStyle(Paint.Style.STROKE);paint.setColor(nightPageDisplay?NightPageDisplay.ink(item.color):item.color);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeWidth((float)(item.width*zoom));
        if(item.type==NoteDocument.RECTANGLE)canvas.drawRect(sx(item.left()),sy(item.top()),sx(item.right()),sy(item.bottom()),paint);
        else if(item.type==NoteDocument.CIRCLE)canvas.drawOval(sx(item.left()),sy(item.top()),sx(item.right()),sy(item.bottom()),paint);
        else{canvas.drawLine(sx(p[0]),sy(p[1]),sx(p[2]),sy(p[3]),paint);if(item.type==NoteDocument.ARROW){double[] a=NoteDocument.arrowHeads(p,item.width);canvas.drawLine(sx(p[2]),sy(p[3]),sx(a[0]),sy(a[1]),paint);canvas.drawLine(sx(p[2]),sy(p[3]),sx(a[2]),sy(a[3]),paint);}}
    }
    private void drawText(Canvas canvas,NoteDocument.Item item){
        int save=canvas.save();
        canvas.translate(sx(item.left()),sy(item.top()));canvas.scale((float)zoom,(float)zoom);
        canvas.translate((float)-item.left(),(float)-item.top());
        NoteTextLayout.draw(canvas,item,nightPageDisplay?NightPageDisplay.ink(item.color):item.color);
        canvas.restoreToCount(save);
    }
    private void drawImage(Canvas canvas,NoteDocument.Item item){
        RectF rect=new RectF(sx(item.left()),sy(item.top()),sx(item.right()),sy(item.bottom()));
        int desired=(int)Math.ceil(Math.max(rect.right-rect.left,rect.bottom-rect.top));
        Bitmap bitmap=images.request(item.image,desired);
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);paint.setAlpha(255);
        if(bitmap!=null&&!bitmap.isRecycled()){canvas.drawBitmap(bitmap,null,rect,paint);return;}
        paint.setColor(AppColors.SOFT);canvas.drawRect(rect,paint);
        if(rect.right-rect.left>dp(86)&&rect.bottom-rect.top>dp(30)){
            paint.setColor(AppColors.MUTED);paint.setTextSize(dp(13));
            canvas.drawText(images.failed(item.image)?"图片无法读取":"加载图片…",rect.left+dp(10),rect.top+dp(24),paint);
        }
    }
    private void drawSelection(Canvas canvas,NoteDocument.Item item){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(AppColors.ACCENT);canvas.drawRect(sx(item.left()),sy(item.top()),sx(item.right()),sy(item.bottom()),paint);for(int i=0;i<4;i++){float x=sx(i%2==0?item.left():item.right()),y=sy(i<2?item.top():item.bottom());paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);canvas.drawCircle(x,y,dp(6),paint);paint.setStyle(Paint.Style.STROKE);paint.setColor(AppColors.ACCENT);canvas.drawCircle(x,y,dp(6),paint);}}
    private void drawGroupSelection(Canvas canvas){double[] box=groupPreview.isEmpty()?NoteEditorOps.bounds(document.items(),selection):NoteEditorOps.bounds(new ArrayList<>(groupPreview.values()),selection);if(box==null)return;paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(AppColors.ACCENT);canvas.drawRect(sx(box[0]),sy(box[1]),sx(box[2]),sy(box[3]),paint);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);canvas.drawCircle(sx(box[2]),sy(box[3]),dp(7),paint);paint.setStyle(Paint.Style.STROKE);paint.setColor(AppColors.ACCENT);canvas.drawCircle(sx(box[2]),sy(box[3]),dp(7),paint);}
    private void drawLassoPath(Canvas canvas){if(actionMode!=6||lassoPath.isEmpty())return;paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(AppColors.ACCENT);Path path=new Path();double[] first=lassoPath.get(0);path.moveTo(sx(first[0]),sy(first[1]));if(lassoFreeform){for(int i=1;i<lassoPath.size();i++){double[] p=lassoPath.get(i);path.lineTo(sx(p[0]),sy(p[1]));}}else{double[] last=lassoPath.get(lassoPath.size()-1);path.addRect(Math.min(sx(first[0]),sx(last[0])),Math.min(sy(first[1]),sy(last[1])),Math.max(sx(first[0]),sx(last[0])),Math.max(sy(first[1]),sy(last[1])),Path.Direction.CW);}canvas.drawPath(path,paint);}

    @Override public boolean onTouchEvent(MotionEvent event){
        if(disposed)return false;
        PalmEvents.Owner owner = palmEvents.route(event);
        if(owner==PalmEvents.Owner.IGNORED)return true;
        if(reading!=null&&reading.dispatch(event,owner))return true;
        boolean panOnly = owner == PalmEvents.Owner.PAN;
        int action = panOnly ? palmEvents.panAction() : event.getActionMasked();
        int index = panOnly ? palmEvents.panIndex() : event.getActionIndex();
        if (panOnly && action == MotionEvent.ACTION_CANCEL) {
            cancelGesture();recycleVelocity();multi=false;
            return true;
        }
        int changed=event.getPointerId(index);
        PaperTransition interrupted=null;
        if(action==MotionEvent.ACTION_DOWN){
            if(owner==PalmEvents.Owner.BLOCKED)return true;
            if(paperTransition!=null){interrupted=paperTransition;paperTransition=null;invalidate();}
            carry=null;
            endFling();slideItems=null;recycleVelocity();velocity=VelocityTracker.obtain();
        }
        if(velocity!=null)velocity.addMovement(event);
        if(action==MotionEvent.ACTION_DOWN&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        if (!twoFingerEnabled || !palmEvents.canTrackTap()) {
            twoFinger.reject();
        } else if (palmEvents.trackTap(event, twoFinger)) {
            cancelGesture();
            if (palmEvents.acceptsUndo(twoFinger, event.getEventTime(), twoFingerTwice) && canUndo()) {
                undo();
                host.gestureUndone();
            }
            return true;
        }
        if (!panOnly && owner != PalmEvents.Owner.FINGERS) {
            pinch.reset();
            if (owner != PalmEvents.Owner.PEN || action == MotionEvent.ACTION_CANCEL
                    || activePen && changed == active && PalmEvents.palmCanceled(event)) {
                if (active >= 0 || multi) cancelGesture();
                recycleVelocity();
                multi = false;
                return true;
            }
        }
        if(action==MotionEvent.ACTION_DOWN){
            multi=false;pinch.reset();pageDrag.reset();
            if (showDirection) { showDirection = false; invalidate(); }
            pagePull = 0;
            turnDirection = 0;
            canPullPage = !panOnly && document.canAddPage() && event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER
                    && fingerNavigates() && (horizontalPages ? document.currentPage() == document.pageCount() - 1
                    : wyGlobal(getHeight()) >= pageLayout.top(document.pageCount() - 1));
            gestureStartX=event.getX(index);gestureStartY=event.getY(index);lastDragTime=event.getEventTime();
            active=changed;activePen=isPen(event.getToolType(index));hovering=false;
            if(panOnly)beginPan(gestureStartX,gestureStartY);
            else {
                sample(event,index);begin(gestureStartX,gestureStartY,event.getToolType(index));startInk(event,index);
                if(event.getToolType(index)==MotionEvent.TOOL_TYPE_FINGER)resumePageDrag(interrupted);
                if(reading!=null&&canHoldText()&&(activePen||palmEvents.canTrackTap()))reading.arm(event,owner);
            }
            return true;
        }
        // A pen owns every event in its sequence. Its palm never becomes a pinch pointer.
        if(activePen&&active>=0){
            int i=event.findPointerIndex(active);
            if(i<0){cancelGesture();recycleVelocity();return true;}
            boolean lift=(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP)&&changed==active;
            if(lift||action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP)
                moveSamples(event,i);
            if(lift){
                finishInput();recycleVelocity();
                multi=action==MotionEvent.ACTION_POINTER_UP;
            }
            return true;
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN){
            int stylus=event.getActionIndex();
            cancelGesture();pageDrag.reset();recycleVelocity();
            if(isPen(event.getToolType(stylus))){active=event.getPointerId(stylus);activePen=true;gestureStartX=event.getX(stylus);gestureStartY=event.getY(stylus);sample(event,stylus);begin(event.getX(stylus),event.getY(stylus),event.getToolType(stylus));startInk(event,stylus);
                if(reading!=null&&canHoldText())reading.arm(event,owner);
                return true;}
            if(owner==PalmEvents.Owner.PEN)return true;
            multi=true;setPinch(event);return true;
        }
        if(owner==PalmEvents.Owner.PEN)return true;
        if(multi){
            if(action==MotionEvent.ACTION_MOVE&&event.getPointerCount()==2){
                if(pinch.move(event.getPointerId(0),event.getPointerId(1),event.getX(0),event.getY(0),event.getX(1),event.getY(1),twoFinger.pairPending())){
                    double anchorX=wx(pinch.oldX),anchorY=wyGlobal(pinch.oldY);zoom=limitZoom(zoom*pinch.scale);
                    cx=anchorX-(pinch.x-getWidth()/2.0)/zoom;cy=anchorY-(pinch.y-getHeight()/2.0)/zoom;constrainViewport();updateCenteredPage();notifyScroll();invalidate();
                }
            }else if(action==MotionEvent.ACTION_POINTER_UP)pinch.reset();
            else if(action==MotionEvent.ACTION_UP){multi=false;syncViewport();settleViewport();if(scrollNotified){scrollNotified=false;host.readingScrolled();}}
            return true;
        }
        if(active<0)return true;int i=event.findPointerIndex(active);if(i<0){cancelGesture();return true;}
        if(action==MotionEvent.ACTION_MOVE){
            moveSamples(event,i);lastDragTime=event.getEventTime();
        }else if(action==MotionEvent.ACTION_UP){
            // VelocityTracker on some Android releases ignores UP and preserves the
            // last fast MOVE even after the user has stopped to cancel a turn.
            int history=event.getHistorySize();
            boolean rested=history==0&&event.getEventTime()-lastDragTime>=34
                    &&Math.hypot(event.getX(i)-lastX,event.getY(i)-lastY)<=dp(3);
            moveSamples(event,i);
            float speed=rested?0:releaseSpeed(changed);
            int turn=!panOnly&&actionMode==3&&!document.infinite()&&!continuous()?pageTurn(event.getX(i),event.getY(i),speed):0;
            boolean add = turnDirection == 0 && canPullPage && pagePull >= dp(APPEND_DP);
            boolean previewing = pagePull > 0;
            PaperTransition transition = previewing && motionEnabled ? new PaperTransition() : null;
            boolean scrolled=scrollNotified,coast=actionMode==3&&panStarted&&!rested;finishInput();
            int target=document.currentPage()+turn;
            if (previewing) {
                if (add) appendPage(false);
                else if (turn != 0 && target >= 0 && target < document.pageCount()) selectPage(target, false);
                if (transition != null) {
                    transition.releaseSpeed=speed;
                    transition.committed = document.currentPage() != transition.oldPage;
                    paperTransition = transition;
                    invalidate();
                }
            }
            else if (turn != 0 && target >= 0 && target < document.pageCount()) selectPage(target);
            else if (turn != 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            else if (coast) startFling(changed);
            recycleVelocity();
            // Collapsing the header here would resize the canvas during the first animation frame.
            scrollNotified=false;
            if(scrolled && !previewing)host.readingScrolled();
            if(!panOnly)performClick();
        }
        return true;
    }
    private void finishInput(){
        boolean erasing=actionMode==2&&"eraser".equals(tool);
        int page=document.currentPage();
        long before=document.pageRevision(page);
        finishGesture();
        if(erasing&&page==document.currentPage()&&before!=document.pageRevision(page))host.eraserFinished();
    }
    @Override public android.view.PointerIcon onResolvePointerIcon(MotionEvent event,int index){
        if(android.os.Build.VERSION.SDK_INT<24)return null;
        if(!showNib&&InkInput.isPen(event.getToolType(index)))
            return android.view.PointerIcon.getSystemIcon(getContext(),android.view.PointerIcon.TYPE_NULL);
        return super.onResolvePointerIcon(event,index);
    }
    @Override public boolean onHoverEvent(MotionEvent event){
        // The eraser shows its reach before it touches the paper.
        boolean eraser=!readOnly&&!disposed&&isPen(event.getToolType(0))&&event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT
                &&("eraser".equals(tool)||event.getToolType(0)==MotionEvent.TOOL_TYPE_ERASER||((event.getButtonState()&MotionEvent.BUTTON_STYLUS_PRIMARY)!=0&&drawingTool()));
        boolean show=showNib&&(eraser||(!readOnly&&!disposed&&drawingTool()&&event.getToolType(0)==MotionEvent.TOOL_TYPE_STYLUS
                &&event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT));
        if(show){hoverX=event.getX();hoverY=event.getY();hoverEraser=eraser;}
        if(show||hovering){hovering=show;invalidate();}
        if(isPen(event.getToolType(0)) && palmEvents.hover(event)){pinch.reset();if(!palmEvents.canTrackTap())twoFinger.reject();if(!activePen){cancelGesture();multi=false;}}
        return super.onHoverEvent(event);
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private void setPinch(MotionEvent event){if(event.getPointerCount()!=2){pinch.reset();return;}pinch.begin(event.getPointerId(0),event.getPointerId(1),event.getX(0),event.getY(0),event.getX(1),event.getY(1));}
    private void beginPan(float x,float y){
        gesturePage=document.currentPage();lastX=x;lastY=y;startX=lastWorldX=wx(x);startY=lastWorldY=wy(y);
        panTravel=0;scrollNotified=false;panStarted=false;actionMode=3;
    }
    private void begin(float x,float y,int eventTool){
        if(readOnly){beginPan(x,y);return;}
        boolean editing="select".equals(tool)||"lasso".equals(tool)||(!"hand".equals(tool)&&(!stylusOnly||isPen(eventTool)));
        gesturePage=continuous()&&editing?pageLayout.hit(wx(x),wyGlobal(y),document.pageCount()):document.currentPage();
        if(editing&&gesturePage>=0&&gesturePage!=document.currentPage()){syncViewport();document.selectPage(gesturePage);selected=0;selection.clear();viewportPageDirty=true;host.viewportPageChanged(gesturePage);}
        renderPage=document.currentPage();
        lastX=x;lastY=y;startX=lastWorldX=wx(x);startY=lastWorldY=wy(y);panTravel=0;scrollNotified=false;panStarted=false;unbufferedRequested=false;erasePreview=null;eraseFailed=false;preview=null;imageOriginal=null;imagePreview=null;lassoPath.clear();groupOriginal.clear();groupPreview.clear();
        if("lasso".equals(tool)){
            if(gesturePage<0||!onPaper(startX,startY)){actionMode=0;return;}
            groupBounds=NoteEditorOps.bounds(document.items(),selection);
            if(groupBounds!=null){
                if(Math.hypot(x-sx(groupBounds[2]),y-sy(groupBounds[3]))<=dp(20))actionMode=8;
                else if(startX>=groupBounds[0]&&startX<=groupBounds[2]&&startY>=groupBounds[1]&&startY<=groupBounds[3])actionMode=7;
                if(actionMode==7||actionMode==8){for(NoteDocument.Item item:document.items())if(selection.contains(item.id))groupOriginal.put(item.id,item);return;}
            }
            selection.clear();selected=0;actionMode=6;lassoPath.add(new double[]{startX,startY});invalidate();return;
        }
        if("select".equals(tool)){NoteDocument.Item chosen=document.find(selected);int handle=chosen==null?-1:handleAt(chosen,x,y);if(handle>=0){actionMode=5;resizeCorner=handle;imageOriginal=chosen;imagePreview=chosen;return;}chosen=imageAt(wx(x),wy(y));selected=chosen==null?0:chosen.id;host.changed();if(chosen!=null){actionMode=4;imageOriginal=chosen;imagePreview=chosen;}else actionMode=3;invalidate();return;}
        boolean draw=(!stylusOnly||isPen(eventTool))&&!"hand".equals(tool);if(!draw){actionMode=3;return;}if(gesturePage<0||!onPaper(startX,startY)){actionMode=0;return;}if("eraser".equals(tool)||eventTool==MotionEvent.TOOL_TYPE_ERASER||sampleButton){actionMode=2;eraseAt(startX,startY);invalidate();return;}actionMode=1;if(shapeType()==NoteDocument.STROKE)beginInk(x,y);else updatePreview(startX,startY);invalidate();}
    private void moveSamples(MotionEvent event,int index){
        requestLowLatency(event);
        boolean writing=live.active();
        float left=0,top=0,right=0,bottom=0;
        int priorColor=live.color();
        if(writing){
            left=Math.min(sx(live.tailStartX()),lastX);right=Math.max(sx(live.tailStartX()),lastX);
            top=Math.min(sy(live.tailStartY()),lastY);bottom=Math.max(sy(live.tailStartY()),lastY);
        }
        for(int h=0;h<event.getHistorySize();h++){
            float x=event.getHistoricalX(index,h),y=event.getHistoricalY(index,h);
            if(!NoteDocument.finite(x)||!NoteDocument.finite(y)||writing&&event.getHistoricalEventTime(h)<inkTime)continue;
            samplePressure=event.getHistoricalPressure(index,h);sampleTilt=cleanTilt(event.getHistoricalAxisValue(MotionEvent.AXIS_TILT,index,h));sampleTime=event.getHistoricalEventTime(h);
            if(writing){left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x);bottom=Math.max(bottom,y);}
            move(x,y);
        }
        float x=event.getX(index),y=event.getY(index);
        if(!NoteDocument.finite(x)||!NoteDocument.finite(y))return;
        sample(event,index);move(x,y);
        if(!live.active())return;
        predictedCount=0;
        if(allowPrediction&&event.getActionMasked()==MotionEvent.ACTION_MOVE){
            prediction.record(event,index);
            predictedCount=prediction.predict(predictedScreen);
        }
        if(live.color()!=priorColor){postInvalidateOnAnimation();return;}
        // Cover the former tail and the next predicted tip. Only real samples enter history.
        float pad=dp(20)+(float)(live.width()*zoom*NoteInk.MAX_FACTOR);
        postInvalidateOnAnimation((int)Math.floor(Math.min(left,x)-pad),(int)Math.floor(Math.min(top,y)-pad),
                (int)Math.ceil(Math.max(right,x)+pad),(int)Math.ceil(Math.max(bottom,y)+pad));
    }
    private static float cleanTilt(float value){return NoteDocument.finite(value)?Math.max(0,Math.min(value,1.571f)):0;}
    private void sample(MotionEvent event,int index){
        samplePressure=event.getPressure(index);sampleTilt=cleanTilt(event.getAxisValue(MotionEvent.AXIS_TILT,index));sampleTime=event.getEventTime();
        samplePen=event.getToolType(index)==MotionEvent.TOOL_TYPE_STYLUS;
        // Holding the stylus side button turns any writing tool into the eraser for that stroke.
        sampleButton=isPen(event.getToolType(index))&&(event.getButtonState()&MotionEvent.BUTTON_STYLUS_PRIMARY)!=0;
    }
    private boolean drawingTool(){return !"hand".equals(tool)&&!"select".equals(tool)&&!"lasso".equals(tool);}
    private int inkStyle(){switch(tool){case "pen":return NoteInk.PEN;case "ballpoint":return NoteInk.BALLPOINT;case "pencil":return NoteInk.PENCIL;case "marker":return NoteInk.MARKER;default:return NoteInk.PLAIN;}}
    /** Lift-off often reports zero pressure; the last real value stands in for it. */
    private float pressure(){
        if(samplePressure>0&&NoteDocument.finite(samplePressure))lastPressure=Math.min(1f,samplePressure);
        return samplePen?InkInput.pressure(lastPressure,pressureCurve):lastPressure;
    }
    private void beginInk(float x,float y){
        int style=inkStyle();dynamics=new PenDynamics(style);lastPressure=1;
        smoothing.reset();smoothing.filter(sampleTime,x,y);inkX=x;inkY=y;inkTime=sampleTime;
        float p=pressure();pressureSum=p;tiltSum=sampleTilt;inkSamples=1;
        live.begin(startX,startY,dynamics.next(p,samplePen,sampleTilt,0),inkColor(),width,style,PenDynamics.variable(style));
        snapType=0;holdX=x;holdY=y;removeCallbacks(snapCheck);if(automaticShapes)postDelayed(snapCheck,ShapeSnap.HOLD_MS);
    }
    /** One raw screen sample of the stroke being written. */
    private void ink(float x,float y){
        smoothing.filter(sampleTime,x,y);
        double worldX=wx((float)smoothing.x()),worldY=wy((float)smoothing.y());
        if(!document.infinite()){worldX=clamp(worldX,0,document.width);worldY=clamp(worldY,0,document.height);}
        if(live.size()<50000&&Math.hypot(worldX-live.lastX(),worldY-live.lastY())*zoom>=.7){
            float p=pressure();long elapsed=Math.max(1,sampleTime-inkTime);
            float speed=(float)(Math.hypot(smoothing.x()-inkX,smoothing.y()-inkY)/elapsed/getResources().getDisplayMetrics().density);
            inkX=smoothing.x();inkY=smoothing.y();inkTime=sampleTime;
            pressureSum+=p;tiltSum+=sampleTilt;inkSamples++;
            live.add(worldX,worldY,dynamics.next(p,samplePen,sampleTilt,speed));
            if(live.style()==NoteInk.PENCIL)live.setColor((color&0x00ffffff)|PenDynamics.pencilAlpha((float)(pressureSum/inkSamples),samplePen,(float)(tiltSum/inkSamples))<<24);
        }
        if(Math.hypot(x-holdX,y-holdY)>dp(5)){holdX=x;holdY=y;removeCallbacks(snapCheck);if(automaticShapes)postDelayed(snapCheck,ShapeSnap.HOLD_MS);}
    }
    /** The pen has rested: replace a stroke that is clearly a line or an ellipse with the clean shape. */
    private void trySnap(){
        if(disposed||!automaticShapes||actionMode!=1||!live.active()||live.size()<8)return;
        ShapeSnap.Result shape=ShapeSnap.recognise(live.points(),live.size(),1/zoom);
        if(shape==null)return;
        int ink=live.color();float size=live.width();
        live.clear();predictedCount=0;prediction.reset();
        snapType=shape.type==ShapeSnap.LINE?NoteDocument.LINE:NoteDocument.CIRCLE;snapX=shape.points[0];snapY=shape.points[1];
        try{preview=new NoteDocument.Item(1,snapType,ink,size,shape.points,"");}catch(IllegalArgumentException invalid){preview=null;snapType=0;return;}
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);invalidate();
    }
    private void startInk(MotionEvent event,int index){requestLowLatency(event);if(allowPrediction&&live.active())prediction.begin(event,index);}
    /** Writing and erasing receive samples as they arrive instead of once per display frame. */
    private void requestLowLatency(MotionEvent event){
        if(unbufferedRequested||(actionMode!=1&&actionMode!=2))return;
        int action=event.getActionMasked();if(action!=MotionEvent.ACTION_DOWN&&action!=MotionEvent.ACTION_MOVE)return;
        unbufferedRequested=true;requestUnbufferedDispatch(event);
    }
    private void recycleVelocity(){if(velocity!=null){velocity.recycle();velocity=null;}}
    private void startFling(int pointerId){
        if(velocity==null||disposed)return;
        ViewConfiguration config=ViewConfiguration.get(getContext());
        velocity.computeCurrentVelocity(1000,config.getScaledMaximumFlingVelocity());
        float vx=velocity.getXVelocity(pointerId),vy=velocity.getYVelocity(pointerId);
        if(Math.hypot(vx,vy)<config.getScaledMinimumFlingVelocity()*2f)return;
        // Dominant-axis flicks stay on that axis, as the drag that preceded them did visually.
        if(Math.abs(vx)<Math.abs(vy)*.25f)vx=0;else if(Math.abs(vy)<Math.abs(vx)*.25f)vy=0;
        flinging=true;flingX=flingY=0;
        scroller.fling(0,0,(int)vx,(int)vy,Integer.MIN_VALUE,Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MAX_VALUE);
        postOnAnimation(flingStep);
    }
    private void stepFling(){
        if(!flinging)return;
        if(disposed||!scroller.computeScrollOffset()){endFling();return;}
        int x=scroller.getCurrX(),y=scroller.getCurrY(),dx=x-flingX,dy=y-flingY;flingX=x;flingY=y;
        double oldX=cx,oldY=cy;cx-=dx/zoom;cy-=dy/zoom;constrainViewport();updateCenteredPage();
        boolean blocked=(dx!=0||dy!=0)&&cx==oldX&&cy==oldY;
        invalidate();
        if(blocked||scroller.isFinished())endFling();else postOnAnimation(flingStep);
    }
    private void endFling(){
        if(!flinging)return;
        flinging=false;scroller.forceFinished(true);removeCallbacks(flingStep);
        if(!disposed){syncViewport();settleViewport();}
    }
    private void move(float x,float y){double worldX=wx(x),worldY=wy(y);if(actionMode==3){
            if(!panStarted){
                float dx=x-gestureStartX,dy=y-gestureStartY,slop=dp(7);
                double distance=Math.hypot(dx,dy);
                if(distance<=slop)return;
                panStarted=true;
                lastX=gestureStartX+(float)(dx*slop/distance);
                lastY=gestureStartY+(float)(dy*slop/distance);
            }
            double oldX=cx,oldY=cy;
            float dx=x-lastX,dy=y-lastY;
            if (horizontalPages && pagePull > 0) dx = pageDrag.retract(dx);
            else if (canPullPage && !horizontalPages) dy = pageDrag.retract(dy);
            cx-=dx/zoom;cy-=dy/zoom;constrainViewport();
            if (horizontalPages || canPullPage) {
                float consumed = (float)(-(horizontalPages ? cx-oldX : cy-oldY) * zoom);
                pageDrag.add(horizontalPages ? dx : dy, consumed);
            }
            if (canPullPage || (horizontalPages && !activePen && !document.infinite())) {
                float totalX = x - gestureStartX, totalY = y - gestureStartY;
                float pull = horizontalPages ? pageDrag.pagePull(totalX, totalY)
                        : pageDrag.forwardPull(totalY, totalX);
                int direction = (int)Math.signum(pull);
                int target = document.currentPage() + direction;
                turnDirection = horizontalPages && target >= 0 && target < document.pageCount() ? direction : 0;
                if (turnDirection != 0) pull = Math.abs(pull);
                else if (!canPullPage || pull < 0) pull = 0;
                if (turnDirection == 0 && pull >= dp(APPEND_DP) && pagePull < dp(APPEND_DP)) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                pagePull = pull;
            }
            updateCenteredPage();
            panTravel+=Math.hypot(dx,dy);if(panTravel>dp(12))notifyScroll();}else if(actionMode==1){if(!document.infinite()){worldX=clamp(worldX,0,document.width);worldY=clamp(worldY,0,document.height);}if(live.active())ink(x,y);else if(snapType==NoteDocument.LINE){if(Math.hypot(worldX-snapX,worldY-snapY)*zoom>=2)preview=new NoteDocument.Item(1,NoteDocument.LINE,preview.color,preview.width,new double[]{snapX,snapY,worldX,worldY},"");}else if(snapType==0)updatePreview(worldX,worldY);}else if(actionMode==2){eraseSweep(lastWorldX,lastWorldY,worldX,worldY);}else if(actionMode==4&&imageOriginal!=null){double w=imageOriginal.right()-imageOriginal.left(),h=imageOriginal.bottom()-imageOriginal.top(),nx=imageOriginal.left()+worldX-startX,ny=imageOriginal.top()+worldY-startY;if(!document.infinite()){nx=clamp(nx,0,Math.max(0,document.width-w));ny=clamp(ny,0,Math.max(0,document.height-h));}imagePreview=imageOriginal.bounds(nx,ny,w,h);}else if(actionMode==5&&imageOriginal!=null){resizeImage(worldX,worldY);}else if(actionMode==6){if(Math.hypot(worldX-lastWorldX,worldY-lastWorldY)*zoom>=2){if(lassoPath.size()>=256){ArrayList<double[]> fewer=new ArrayList<>();for(int p=0;p<lassoPath.size();p+=2)fewer.add(lassoPath.get(p));lassoPath.clear();lassoPath.addAll(fewer);}lassoPath.add(new double[]{worldX,worldY});}}else if(actionMode==7||actionMode==8){previewGroup(worldX,worldY);}lastX=x;lastY=y;lastWorldX=worldX;lastWorldY=worldY;if(!live.active())invalidate();}
    private void notifyScroll(){scrollNotified=true;}
    private float releaseSpeed(int id){
        if(velocity==null||pagePull<=0)return 0;
        velocity.computeCurrentVelocity(1000,ViewConfiguration.get(getContext()).getScaledMaximumFlingVelocity());
        return horizontalPages?velocity.getXVelocity(id):velocity.getYVelocity(id);
    }
    private int pageTurn(float x,float y,float speed){
        float dx=x-gestureStartX,dy=y-gestureStartY;
        // A quick, deliberate flick can turn an existing sheet. Adding a sheet always requires a full pull.
        float threshold=turnDirection!=0&&speed*turnDirection < -dp(1400)?dp(64):dp(90);
        return pageDrag.turn(horizontalPages?dx:dy,horizontalPages?dy:dx,threshold);
    }
    private int shapeType(){switch(tool){case "line":return NoteDocument.LINE;case "circle":return NoteDocument.CIRCLE;case "rectangle":return NoteDocument.RECTANGLE;case "arrow":return NoteDocument.ARROW;default:return NoteDocument.STROKE;}}
    private int inkColor(){return "marker".equals(tool)?InkInput.markerColor(color):"pencil".equals(tool)?(color&0x00ffffff)|0xa0000000:color;}
    /** Shape tools only: two points, rebuilt per sample. Freehand ink lives in {@link #live}. */
    private void updatePreview(double x,double y){int type=shapeType();if(type==NoteDocument.STROKE)return;if(type==NoteDocument.CIRCLE){double side=Math.min(Math.abs(x-startX),Math.abs(y-startY));x=startX+Math.copySign(side,x-startX);y=startY+Math.copySign(side,y-startY);}preview=new NoteDocument.Item(1,type,inkColor(),width,new double[]{startX,startY,x,y},"");}
    private void eraseAt(double x,double y){eraseSweep(x,y,x,y);}
    private void eraseSweep(double ax,double ay,double bx,double by){if(eraseFailed)return;try{List<NoteDocument.Item> source=erasePreview==null?document.items():erasePreview;erasePreview=NoteDocument.eraseSweep(source,ax,ay,bx,by,eraserWidth()/2,wholeStrokeEraser,onlyMarker,eraseColor);}catch(IllegalArgumentException problem){erasePreview=null;eraseFailed=true;host.error("这次橡皮轨迹产生的笔迹过多，未修改笔记");}}
    private void previewGroup(double x,double y){
        if(groupBounds==null||groupOriginal.isEmpty())return;
        double dx=0,dy=0,factor=1;
        if(actionMode==7){dx=x-startX;dy=y-startY;if(!document.infinite()){dx=clamp(dx,-groupBounds[0],document.width-groupBounds[2]);dy=clamp(dy,-groupBounds[1],document.height-groupBounds[3]);}}
        else{
            double ax=groupBounds[0],ay=groupBounds[1];double original=Math.hypot(groupBounds[2]-ax,groupBounds[3]-ay);
            factor=original<.001?1:clamp(Math.hypot(x-ax,y-ay)/original,.25,4);
            if(!document.infinite()&&factor>1){factor=Math.min(factor,Math.max(1,Math.min((document.width-ax)/Math.max(.001,groupBounds[2]-ax),(document.height-ay)/Math.max(.001,groupBounds[3]-ay))));}
        }
        LinkedHashMap<Long,NoteDocument.Item> next=new LinkedHashMap<>();
        try{for(NoteDocument.Item item:groupOriginal.values()){NoteDocument.Item candidate=actionMode==7?NoteEditorOps.translated(item,dx,dy):scaledItem(item,groupBounds[0],groupBounds[1],factor);if(!fitsFiniteText(candidate))return;next.put(item.id,candidate);}groupPreview.clear();groupPreview.putAll(next);}catch(IllegalArgumentException ignored){}
    }
    private void resizeImage(double x,double y){if(imageOriginal.type==NoteDocument.TEXT){
        double ax=resizeCorner%2==0?imageOriginal.right():imageOriginal.left(),signX=resizeCorner%2==0?-1:1;
        double w=Math.max(24,(x-ax)*signX),nx=signX<0?ax-w:ax;
        if(!document.infinite()){nx=clamp(nx,0,document.width-24);w=Math.min(w,document.width-nx);}
        boolean topHandle=resizeCorner<2;double ay=topHandle?imageOriginal.bottom():imageOriginal.top();
        double requestedHeight=Math.max(1,topHandle?ay-y:y-ay);
        float size=(float)clamp(imageOriginal.width*requestedHeight/Math.max(1,imageOriginal.bottom()-imageOriginal.top()),8,72);
        double h=NoteTextLayout.height(imageOriginal.text,size,imageOriginal.color,w);
        double ny=topHandle?ay-h:ay;if(!document.infinite()){if(h>document.height){imagePreview=imageOriginal;return;}ny=clamp(ny,0,Math.max(0,document.height-h));}
        imagePreview=new NoteDocument.Item(imageOriginal.id,NoteDocument.TEXT,imageOriginal.color,size,new double[]{nx,ny,nx+w,ny+h},imageOriginal.image,imageOriginal.text);return;}
        double ratio=(imageOriginal.right()-imageOriginal.left())/(imageOriginal.bottom()-imageOriginal.top());double ax=resizeCorner%2==0?imageOriginal.right():imageOriginal.left(),ay=resizeCorner<2?imageOriginal.bottom():imageOriginal.top();double signX=resizeCorner%2==0?-1:1,signY=resizeCorner<2?-1:1;double w=Math.max(dp(20)/zoom,Math.max((x-ax)*signX,(y-ay)*signY*ratio)),h=w/ratio;if(!document.infinite()){double maxW=signX<0?ax:document.width-ax,maxH=signY<0?ay:document.height-ay;double s=Math.min(1,Math.min(maxW/w,maxH/h));w*=s;h*=s;}if(w>.1&&h>.1)imagePreview=imageOriginal.bounds(signX<0?ax-w:ax,signY<0?ay-h:ay,w,h);}
    private int handleAt(NoteDocument.Item item,float x,float y){for(int i=0;i<4;i++)if(Math.hypot(x-sx(i%2==0?item.left():item.right()),y-sy(i<2?item.top():item.bottom()))<=dp(20))return i;return -1;}
    private NoteDocument.Item imageAt(double x,double y){return objectAt(document.items(),x,y);}
    private static NoteDocument.Item objectAt(List<NoteDocument.Item> items,double x,double y){for(int i=items.size()-1;i>=0;i--){NoteDocument.Item item=items.get(i);if((item.type==NoteDocument.IMAGE||item.type==NoteDocument.TEXT)&&item.near(x,y,0))return item;}return null;}
    public void finishGesture(){if(disposed)return;endReadingSelection();paperTransition=null;palmEvents.resetRepeat();endFling();boolean didChange=false,selectionChanged=false;try{
        if(actionMode==1&&live.active()){
            // Smoothing trails the pen by a pixel or two: end the stroke where the pen actually lifted.
            if(live.size()<50000&&Math.hypot(lastWorldX-live.lastX(),lastWorldY-live.lastY())*zoom>=.7)live.add(lastWorldX,lastWorldY,live.lastFactor());
            float[] factors=live.factors();if(factors!=null)dynamics.finish(factors,factors.length);
            document.add(new NoteDocument.Item(document.newId(),NoteDocument.STROKE,live.color(),live.width(),live.points(),"","",factors,live.style()));didChange=true;}
        else if(actionMode==1&&preview!=null){NoteDocument.Item p=preview;document.add(new NoteDocument.Item(document.newId(),p.type,p.color,p.width,p.points,p.image));didChange=true;}
        else if(actionMode==2&&erasePreview!=null){didChange=document.applyErasure(erasePreview);}
        else if((actionMode==4||actionMode==5)&&imagePreview!=null&&imageOriginal!=null&&(!Arrays.equals(imagePreview.points,imageOriginal.points)||imagePreview.width!=imageOriginal.width)){if(!fitsFiniteText(imagePreview))host.error("文本超出当前纸张，请先调整文本框");else{document.replace(imagePreview);didChange=true;}}
        else if(actionMode==6){List<double[]> outline=lassoPath;if(!lassoFreeform&&lassoPath.size()>1)outline=Arrays.asList(lassoPath.get(0),lassoPath.get(lassoPath.size()-1));selection.clear();selection.addAll(NoteEditorOps.select(document.items(),outline,lassoFreeform,lassoFilter));selectionChanged=true;}
        else if((actionMode==7||actionMode==8)&&!groupPreview.isEmpty()){
            ArrayList<NoteDocument.Item> next=new ArrayList<>();
            for(NoteDocument.Item item:document.items()){NoteDocument.Item replacement=groupPreview.get(item.id);if(replacement!=null&&(!Arrays.equals(replacement.points,item.points)||replacement.width!=item.width)){next.add(replacement);didChange=true;}else next.add(item);}
            if(didChange)document.applyItems(next);
        }
    }catch(IllegalArgumentException e){host.error(e.getMessage());didChange=false;}clearGesture();if(didChange)changed();else{syncViewport();if(selectionChanged)host.changed();invalidate();}settleViewport();}
    private void cancelGesture(){endFling();clearGesture();syncViewport();settleViewport();invalidate();}
    private void clearGesture(){canPullPage=false;pagePull=0;turnDirection=0;actionMode=0;active=-1;activePen=false;gesturePage=-1;preview=null;live.clear();predictedCount=0;prediction.reset();snapType=0;removeCallbacks(snapCheck);erasePreview=null;eraseFailed=false;imageOriginal=null;imagePreview=null;lassoPath.clear();groupOriginal.clear();groupPreview.clear();groupBounds=null;}
    private void constrainViewport(){zoom=limitZoom(zoom);if(document.infinite()){if(!NoteDocument.finite(cx)||!NoteDocument.finite(cy)){cx=0;cy=0;}return;}double halfW=getWidth()/(2*zoom),halfH=getHeight()/(2*zoom);cx=document.width<halfW*2?document.width/2:clamp(cx,halfW,document.width-halfW);double total=continuous()?pageLayout.totalHeight(document.pageCount()):document.height;cy=total<halfH*2?total/2:clamp(cy,halfH,total-halfH);}
    private void updateCenteredPage(){
        if(!continuous()||!initialized||(actionMode!=3&&!multi&&!flinging))return;
        int page=pageLayout.nearest(cy,document.pageCount());
        if(page==document.currentPage())return;
        // At a crossing the viewport centre is already outside the old sheet. Keep its last
        // settled anchor instead of saving the page gap as the new position for that sheet.
        document.selectPage(page);selected=0;selection.clear();renderPage=page;
        viewportPageDirty=true;host.viewportPageChanged(page);
    }
    private void settleViewport(){
        if(viewportPageDirty){
            viewportPageDirty=false;
            pendingPageChange=true;
            enqueueSave();
            host.viewportSettled();
        }
    }
    private boolean onPaper(double x,double y){return document.infinite()||(x>=0&&y>=0&&x<=document.width&&y<=document.height);}
    private static boolean isPen(int tool){return tool==MotionEvent.TOOL_TYPE_STYLUS||tool==MotionEvent.TOOL_TYPE_ERASER;}
    private float sx(double x){return (float)(getWidth()/2.0+(x-cx)*zoom);}
    private float sy(double y){return (float)(getHeight()/2.0+(y+pageOffset(renderPage)-cy)*zoom);}
    private double wx(float x){return cx+(x-getWidth()/2.0)/zoom;}
    private double wy(float y){return wyGlobal(y)-pageOffset(gesturePage>=0?gesturePage:document.currentPage());}
    private double wyGlobal(float y){return cy+(y-getHeight()/2.0)/zoom;}
    private double pageOffset(int page){return continuous()?pageLayout.top(page):0;}
    private double renderCenterY(){return continuous()?pageLayout.localY(renderPage,cy):cy;}
    private float dp(float n){return n*getResources().getDisplayMetrics().density;}
    private static double clamp(double value,double min,double max){return Math.max(min,Math.min(max,value));}
}
