package cn.qingyue.pdf;

import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Continuous scrolling or animated single-page canvas; ink always uses page coordinates. */
public final class PdfReaderView extends View {
    public static final int TOOL_BROWSE=0,TOOL_PEN=1,TOOL_MARKER=2,TOOL_ERASER=3,
            TOOL_LOCAL_ERASER=4,TOOL_LASSO=5,TOOL_LINE=6,TOOL_RECTANGLE=7,
            TOOL_ELLIPSE=8,TOOL_ARROW=9,TOOL_BALLPOINT=10,TOOL_PENCIL=11;
    public interface Host {
        void changed(int page);
        void error(String message);
        void colorPicked(int color);
        default void eraserFinished(){}
        default void photosChanged(List<ReaderDocument.Photo> photos){}
        void readingScrolled();
        /** Runs on the reader's serial worker only after the ink snapshot is durable. */
        default void inkSaved(String documentId,long modifiedAtMillis) { }
    }
    public interface TextSelectionListener {void selected(TextSelection selection);}
    public interface TextBoxListener {void selected(ReaderDocument.TextBox box);void moved(ReaderDocument.TextBox box,float x,float y);void placed(int page,float x,float y);}
    public static final class TextSelection {
        public final int page;public final String text;public final List<ReaderDocument.Box> boxes;
        TextSelection(int page,String text,List<ReaderDocument.Box> boxes){this.page=page;this.text=text;this.boxes=Collections.unmodifiableList(new ArrayList<>(boxes));}
    }
    private final Host host;
    private final PdfPhotoLayer photos;
    void overlayWriter(PdfOverlayHistory.Writer writer){
        photos.history.setWriter(writer==null?null:(next,boxes)->{
            if(!writer.save(next,boxes))return false;
            host.photosChanged(next);
            return true;
        });
    }
    boolean changeTextBox(ReaderDocument.TextBox old,ReaderDocument.TextBox next){
        int page=old==null?next.page:old.page;
        if(disposed||page>=count||!photos.history.changeText(old,next,photoInk(page)))return false;
        selectedPage=page;
        clearInkSelection();photos.deselect();notifyHost();invalidate();
        return true;
    }
    boolean hasPhotoSelection(){return photos.selected();}
    boolean photoMode(){return photos.directSelect;}
    void selectPhotos(){
        if(mode!=TOOL_BROWSE)return;
        photos.directSelect=true;
        notifyHost();
    }
    boolean endPhotoSelection(){
        if(!photos.deselect()&&!photos.directSelect)return false;
        photos.directSelect=false;notifyHost();return true;
    }
    private InkPage photoInk(int page){
        PageState p=cache.get(page);
        return p!=null&&p.readable?p.ink:InkHistoryRegistry.get(docId+"-"+page);
    }
    void deletePhoto(){
        if(photos.selected()&&photos.delete(photoInk(photos.page())))notifyHost();
    }
    ReaderDocument.Box photoArea(){
        if(layout==null||getWidth()<=0||getHeight()<=0)return null;
        float w=pageWidth(),x=left(),y=top(selectedPage),h=pageHeight(selectedPage);
        float l=Math.max(0,-x/w),t=Math.max(0,-y/w),r=Math.min(1,(getWidth()-x)/w),b=Math.min(h,(getHeight()-y)/w);
        return l<r&&t<b?new ReaderDocument.Box(l,t,r,b):null;
    }
    boolean placePhoto(ReaderDocument.Photo photo){
        if(disposed||photo.page>=count)return false;
        if(photo.page!=selectedPage)jumpTo(photo.page);
        if(!photos.insert(photo,photoInk(photo.page)))return false;
        notifyHost();return true;
    }
    private void cancelTextDrag(){
        touchedTextBox=draggedText=null;
        invalidate();
    }
    private boolean handleTextDrag(MotionEvent e,int action){
        if(touchedTextBox!=null&&(action==MotionEvent.ACTION_CANCEL||e.getPointerCount()!=1)){
            cancelTextDrag();return action==MotionEvent.ACTION_CANCEL;
        }
        if(mode!=TOOL_BROWSE||textBoxListener==null||e.getPointerCount()!=1||textSelecting||picking)return false;
        if(action==MotionEvent.ACTION_DOWN){
            int page=photoPageAt(e.getY());
            float x=(e.getX()-left())/pageWidth(),y=(e.getY()-top(page))/pageWidth();
            List<ReaderDocument.TextBox> boxes=photos.history.text(page);
            for(int i=boxes.size()-1;i>=0;i--)if(PdfTextBoxes.hit(boxes.get(i),x,y)){
                stopFling();cancelPageAnimation();
                touchedTextBox=boxes.get(i);draggedText=null;textDownX=e.getX();textDownY=e.getY();
                selectedPage=page;notifyHost();return true;
            }
        }else if(touchedTextBox!=null){
            ReaderDocument.TextBox box=touchedTextBox;
            float x=e.getX()-textDownX,y=e.getY()-textDownY;
            if(draggedText!=null||Math.hypot(x,y)>dp(7)){
                draggedText=PdfTextBoxes.move(box,box.x+x/pageWidth(),box.y+y/pageWidth(),pageHeight(box.page));
                invalidate();
            }
            if(action==MotionEvent.ACTION_UP){
                ReaderDocument.TextBox preview=draggedText;
                cancelTextDrag();
                if(preview==null)textBoxListener.selected(box);
                else if(preview.x!=box.x||preview.y!=box.y)textBoxListener.moved(box,preview.x,preview.y);
            }
            return true;
        }
        return false;
    }
    private int photoPageAt(float y){return horizontalPaging?selectedPage:layout.pageAt(scroll+y/pageWidth());}
    private boolean editObjects=true;
    void allowObjectEditing(boolean enabled){
        if(editObjects==enabled)return;
        editObjects=enabled;
        if(!enabled){endPhotoSelection();cancelTextPlacement();clearInkSelection();}
    }
    private boolean tapPhoto(float x,float y){
        if(!editObjects)return false;
        if(mode!=TOOL_BROWSE||textSelecting||picking||placingText)return false;
        int page=photoPageAt(y);
        if(!photos.select(page,(x-left())/pageWidth(),(y-top(page))/pageWidth()))return false;
        selectedPage=page;lastTapTime=0;notifyHost();return true;
    }
    private boolean photoTouch(MotionEvent e,int action,int index,boolean pen){
        if(photos.dragging()){
            int page=photos.page();
            if(photos.move(e,pageWidth(),pageHeight(page),photoInk(page))){
                if(!photos.dragging()){blockUntilDown=true;notifyHost();}
                return true;
            }
            // A second real finger starts a document pinch, never a photo edit.
            blockUntilDown=false;
        }
        if(mode!=TOOL_BROWSE||picking||textSelecting||pageAnimator!=null||touchedTextBox!=null)return false;
        if(action!=MotionEvent.ACTION_DOWN&&!(pen&&action==MotionEvent.ACTION_POINTER_DOWN&&InkInput.isPen(e.getToolType(index))))return false;
        if(!photos.selected()&&!photos.directSelect)return false;
        float x=e.getX(index),y=e.getY(index),w=pageWidth();
        int page=photoPageAt(y);
        if(photos.selected())page=photos.page(); // Corner handles can extend into the page gap.
        if(photos.start(e,index,page,(x-left())/w,(y-top(page))/w,w)){
            stopFling();cancelZoomAnimation();cancelPageAnimation();resetVelocity();
            twoFingerTap.reject();lastTapTime=0;navigationActive=false;blockUntilDown=false;
            penNavigation=false;selectedPage=page;notifyHost();return true;
        }
        if(photos.deselect())notifyHost();
        return false;
    }
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private final ExecutorService worker;
    // Only the serial host worker may open a preview page or close this renderer.
    private PdfRenderer previewRenderer;
    private PdfRenderer previews()throws IOException{
        if(previewRenderer==null){
            ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
            try{previewRenderer=new PdfRenderer(fd);}
            catch(IOException|RuntimeException|Error failure){fd.close();throw failure;}
        }
        return previewRenderer;
    }
    private void releasePreviews(){
        PdfRenderer renderer=previewRenderer;previewRenderer=null;
        if(renderer!=null)renderer.close();
    }
    /** Detail rendering never queues behind a large annotation save. */
    private final ThreadPoolExecutor renderWorker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"qingyue-pdf-detail");t.setPriority(Thread.NORM_PRIORITY-1);return t;});
    private final File pdf,directory;
    private final String docId;
    private final int count;
    private final HashMap<Integer,PageState> cache=new HashMap<>();
    private PageLayout layout;
    private volatile boolean disposed;
    private boolean loading,metadataFailed,preparing;
    private int initialPage,selectedPage;
    private boolean positionPending=true;
    private float pendingY=Float.NaN;
    private ViewportSnapshot pendingViewport;
    private double scroll;
    private float zoom=1,panX,panY;
    private final ZoomBadge zoomBadge=new ZoomBadge();
    private boolean horizontalPaging,nightPageDisplay;
    private float slideOffset;
    private int slideTarget=-1;
    private android.animation.ValueAnimator pageAnimator;
    // Elastic zoom limits, double-tap zoom and end-of-document edge feedback.
    private android.animation.ValueAnimator zoomAnimator;
    private float zoomRaw=1,pinchFocusX,pinchFocusY,lastTapX,lastTapY;
    private long lastTapTime,gestureDownTime;
    private android.widget.EdgeEffect edgeTop,edgeBottom;
    private int mode,color=0xffd93838;
    private float width=0.006f;
    private float eraserDiameter=28f;
    private boolean markerEraser,nibEnabled,hoverTip,hoverRubber;
    private Integer onlyEraseRgb;
    private int pressureCurve,stabilizer=-1;
    private OneEuroFilter penFilter=OneEuroFilter.forStrength(0);
    void tuneInk(int pressure,int stabilization,boolean tip,boolean predict,boolean shapes,boolean markers,Integer rgb){
        preview.configure(predict,shapes);
        pressureCurve=pressure;
        if(stabilization!=stabilizer){
            stabilizer=stabilization;penFilter=OneEuroFilter.forStrength(stabilization);
        }
        nibEnabled=tip;markerEraser=markers;onlyEraseRgb=rgb;hoverTip=false;
        invalidate();
    }
    List<InkPage.Stroke> visibleInk(){
        PageState p=cache.get(selectedPage);
        return p==null?java.util.Collections.emptyList():p.ink.strokes();
    }
    private boolean picking,sampleValid,cursorVisible;
    private int sampledColor=Color.BLACK;
    private final InkInput.Picker sampleInput=new InkInput.Picker();
    private float sampleX,sampleY,cursorX,cursorY;
    private boolean penOnly=true;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG),pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final InkStrokeRenderer.Cache strokeCache=new InkStrokeRenderer.Cache();
    private final UndoNotice undoNotice = new UndoNotice();
    private final RectF bitmapDestination=new RectF();
    private final RectF selectionBounds=new RectF();
    private final InkInput.Router penRouter=new InkInput.Router();
    private final PalmEvents palmEvents;
    private boolean twoFingerTwice;
    private final TouchNavigation.Pinch pinch;
    private boolean penNavigation;
    private final InkInput.PressureSamples pressureSamples=new InkInput.PressureSamples();
    private PageState writing;
    private InkStrokeRenderer.Live draft;
    private final PdfInkPreview preview;
    private List<InkPage.Stroke> erased;
    private InkPage localEraseDraft;
    private boolean wholeErasing;
    private PdfObjectSelection selection;
    private List<InkPage.Stroke> editSnapshot;
    private float selectionX,selectionY;
    private boolean lassoFree=true;
    private int lassoFilter=NoteEditorOps.ALL;
    private final DashPathEffect selectionDash=new DashPathEffect(new float[]{.012f,.008f},0);
    private boolean movingSelection;private float moveStartX,moveStartY;
    private float eraseX,eraseY,draftWidth;
    private int draftColor;
    private float downX,downY,lastX,lastY,initialPan,initialMaxPan;
    private int downPage,axis;
    private boolean blockUntilDown,multi,touchWriting;
    private final TwoFingerTap twoFingerTap;
    private boolean twoFingerUndoEnabled=true,navigationActive,scrollReported,horizontalHidePending;
    private float gestureViewY,scrolledPixels;
    private final ArrayList<MotionEvent> pendingFingerInk=new ArrayList<>();
    private VelocityTracker velocity;
    private float flingVelocity;
    private long lastFrame;
    private final Runnable flingFrame=()->advanceFling();
    private String documentStatus="准备文档…";
    private final LinkedHashMap<PdfRenderPlan.Key,Bitmap> detailCache=new LinkedHashMap<>(32,.75f,true);
    private final ArrayList<Map.Entry<PdfRenderPlan.Key,Bitmap>> detailDrawList=new ArrayList<>();
    private boolean detailDrawListDirty=true;
    private final HashSet<PdfRenderPlan.Key> detailPending=new HashSet<>();
    private final HashSet<PdfRenderPlan.Key> detailFailed=new HashSet<>();
    private long detailBytes;private volatile int detailGeneration;
    private final Runnable detailRequest=this::requestDetail;
    private List<PdfTextSearch.Hit> searchHits=Collections.emptyList();private int activeSearchHit=-1;
    private ReaderDocument readerDocument=new ReaderDocument();
    private Map<Integer,List<PdfTextSearch.Hit>> searchByPage=Collections.emptyMap();
    private Map<Integer,List<ReaderDocument.Markup>> markupByPage=Collections.emptyMap();
    private TextBoxListener textBoxListener;private ReaderDocument.TextBox touchedTextBox,draggedText;private float textDownX,textDownY;private boolean placingText;
    private PdfTextSearch.PageText pageText;private TextSelection textSelection;private TextSelectionListener textSelectionListener;
    private boolean textSelecting,textSelectionDragging,textDraggingHandle;private float textStartX,textStartY,textEndX,textEndY;
    private float textHandleDownX,textHandleDownY;
    private ReaderDocument.Box textHandleGlyph;
    private int textAnchorGlyph=-1,textFocusGlyph=-1;
    private static final class PageState {
        final int number;final String key;
        Bitmap bitmap;InkPage ink=new InkPage(Collections.emptyList());
        final InkStrokeRenderer.Page inkDrawing=new InkStrokeRenderer.Page();
        boolean readable,failed,previewLoading;long revision;String status="已保存";
        PageState(int page,String key){number=page;this.key=key;}
    }

    public PdfReaderView(Context context,File pdf,File directory,String id,int count,int page,ExecutorService worker,Host host){
        super(context);this.pdf=pdf;this.directory=directory;this.docId=id;this.count=count;this.initialPage=page;this.selectedPage=page;this.worker=worker;this.host=host;
        preview=new PdfInkPreview(this);
        photos=new PdfPhotoLayer(this,ReaderStore.photoDirectory(directory,id));
        twoFingerTap=new TwoFingerTap(dp(7));
        palmEvents=new PalmEvents(getResources().getDisplayMetrics());
        pinch=new TouchNavigation.Pinch(getResources().getDisplayMetrics().density);
        setBackgroundColor(AppColors.CANVAS);setContentDescription("PDF 页面，可翻页和双指缩放，支持手写笔批注");
        pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);prepare();
    }
    /** Changes only the on-screen PDF raster; source, ink, and export stay untouched. */
    public void setNightPageDisplay(boolean enabled){if(nightPageDisplay!=enabled){nightPageDisplay=enabled;invalidate();}}
    public boolean isNightPageDisplayEnabled(){return nightPageDisplay;}
    /** Page and page-relative center anchor survive Activity recreation and view resizing. */
    public static final class ViewportSnapshot {
        public final int page;
        public final float zoom,anchorX,anchorY;
        public final boolean horizontalPaging;
        public ViewportSnapshot(int page,float zoom,float anchorX,float anchorY,boolean horizontalPaging){
            this.page=page;this.zoom=zoom;this.anchorX=anchorX;this.anchorY=anchorY;
            this.horizontalPaging=horizontalPaging;
        }
    }
    boolean hasViewport(){
        return !disposed&&layout!=null&&getWidth()>0&&getHeight()>0&&pendingViewport==null&&!positionPending;
    }
    public ViewportSnapshot captureViewport(){
        if(pendingViewport!=null)return pendingViewport;
        if(layout==null||getWidth()<=0||getHeight()<=0)return new ViewportSnapshot(
                Math.max(0,Math.min(count-1,selectedPage)),zoom,.5f,.5f,horizontalPaging);
        int page=selectedPage;
        float x=ReaderViewportMath.horizontalAnchor(pageWidth(),panX);
        float y=horizontalPaging
                ?ReaderViewportMath.horizontalPageAnchor((float)layout.height(page)*pageWidth(),panY)
                :(float)ReaderViewportMath.selectionAnchor(scroll,layout.top(page),layout.height(page),viewport());
        return new ViewportSnapshot(page,zoom,clampUnit(x),clampUnit(y),horizontalPaging);
    }
    /** Safe before metadata or dimensions arrive; the pending anchor applies when both exist. */
    public void restoreViewport(ViewportSnapshot snapshot){
        if(snapshot==null||disposed||count<1)return;
        if(Float.isNaN(snapshot.zoom)||Float.isInfinite(snapshot.zoom)
                ||Float.isNaN(snapshot.anchorX)||Float.isInfinite(snapshot.anchorX)
                ||Float.isNaN(snapshot.anchorY)||Float.isInfinite(snapshot.anchorY))return;
        finishGesture();stopFling();cancelPageAnimation();cancelDetailRequests();
        pendingViewport=new ViewportSnapshot(Math.max(0,Math.min(count-1,snapshot.page)),
                (float)ZoomLimits.clamp(snapshot.zoom),clampUnit(snapshot.anchorX),
                clampUnit(snapshot.anchorY),snapshot.horizontalPaging);
        positionPending=false;
        applyPendingPosition();
    }
    private static float clampUnit(float value){return Math.max(0,Math.min(1,value));}
    private float dp(float n){return n*getResources().getDisplayMetrics().density;}
    private float fittedWidth(int page){return HorizontalPaging.fitWidth(getWidth(),getHeight(),layout.height(page),dp(10));}
    private float pageWidth(){return (horizontalPaging&&layout!=null?fittedWidth(selectedPage):Math.max(1,getWidth()-dp(20)))*zoom;}
    private float left(){return (getWidth()-pageWidth())/2+panX;}
    private double viewport(){return getHeight()/pageWidth();}
    private float maxPan(){return Math.max(0,(pageWidth()-getWidth()+dp(20))/2);}
    private float top(int page){return horizontalPaging?(getHeight()-(float)layout.height(page)*pageWidth())/2+panY:(float)((layout.top(page)-scroll)*pageWidth());}
    private void prepare(){
        if(preparing||disposed)return;preparing=true;metadataFailed=false;documentStatus="准备文档…";notifyHost();worker.execute(()->{
            if(disposed)return;
            try{
                PdfRenderer renderer=previews();
                if(count<=0||renderer.getPageCount()!=count)throw new IOException("PDF page count changed");
                float[] ratios=new float[count];Arrays.fill(ratios,1.4142f);int first=Math.max(0,Math.min(Math.min(count,renderer.getPageCount())-1,initialPage));
                try(PdfRenderer.Page page=renderer.openPage(first)){ratios[first]=page.getHeight()/(float)page.getWidth();}
                PageLayout ready=new PageLayout(ratios);main.post(()->{preparing=false;if(disposed)return;layout=ready;documentStatus="";applyPendingPosition();});
            }catch(Exception|OutOfMemoryError e){releasePreviews();main.post(()->{preparing=false;if(!disposed){metadataFailed=true;documentStatus="文档加载失败，点击顶部状态重试";notifyHost();invalidate();}});}
        });
    }
    public void setTool(int mode,int color,float width,float eraserDiameter,boolean penOnly){
        if(mode<TOOL_BROWSE||mode>TOOL_PENCIL)throw new IllegalArgumentException("Unknown reader tool");finishGesture();stopFling();cancelPageAnimation();cancelColorPick();
        cancelTextDrag();photos.deselect();photos.directSelect=false;
        if(mode==TOOL_BROWSE && this.mode!=TOOL_BROWSE)palmEvents.reset();
        cancelTextPlacement();
        if(mode!=TOOL_BROWSE)cancelTextSelection();
        if(this.mode==TOOL_LASSO&&mode!=TOOL_LASSO)clearInkSelection();this.mode=mode;this.color=color;this.width=width;this.eraserDiameter=eraserDiameter;this.penOnly=penOnly;invalidate();
    }
    public void setAdvancedTool(int mode){setTool(mode,color,width,eraserDiameter,penOnly);}
    public void setTextBoxListener(TextBoxListener listener){textBoxListener=listener;}
    public void beginTextPlacement(){finishGesture();stopFling();cancelTextSelection();placingText=true;invalidate();}
    public void cancelTextPlacement(){placingText=false;cancelTextDrag();invalidate();}
    public boolean isPlacingText(){return placingText;}
    public boolean hasInkSelection(){
        if(selection==null||selection.page!=selectedPage)return false;
        PageState state=cache.get(selectedPage);
        return state!=null&&state.readable&&selection.current(state.ink,photos.history);
    }
    PdfObjectSelection selectedObjects(){return hasInkSelection()?selection:null;}
    boolean groupSelectedPhoto(){
        if(!editObjects||!photos.selected()||!ready())return false;
        PdfObjectSelection target=copyTarget();
        if(target==null)return false;
        selection=target;
        photos.deselect();photos.directSelect=false;
        selectionX=selectionY=0;
        notifyHost();invalidate();return true;
    }
    public void clearInkSelection(){selection=null;selectionX=selectionY=0;invalidate();}
    private PdfObjectSelection objects(PageState p){
        return new PdfObjectSelection(p.number,pageHeight(p.number),p.ink.strokes(),
                photos.history.page(p.number),photos.history.text(p.number));
    }
    private boolean publishSelection(PageState p,PdfObjectSelection next){
        List<InkPage.Stroke> before=p.ink.strokes();
        if(!photos.history.edit(p.number,next.images,next.texts,p.ink,next.strokes))return false;
        selection=next.count()==0?null:next.rebound(p.ink,photos.history);
        selectionX=selectionY=0;
        photos.deselect();
        if(before!=p.ink.strokes())persist(p,false);
        else{notifyHost();invalidate();}
        return true;
    }
    boolean applySelection(PdfObjectSelection.Op op,float factor,int value){
        if(!hasInkSelection()){host.error("请先用套索圈选对象");return false;}
        try{return publishSelection(cache.get(selectedPage),selection.changed(op,factor,0,value));}
        catch(IllegalArgumentException problem){host.error(problem.getMessage());return false;}
    }
    boolean pasteObjects(List<NoteDocument.Item> items){
        if(disposed)return false;
        if(!editObjects){host.error("已退出批注，请展开工具栏后重新粘贴");return false;}
        if(!ready()){host.error("请等待当前页加载后再粘贴");return false;}
        finishGesture();stopFling();
        PageState p=cache.get(selectedPage);
        try{
            PdfObjectSelection pasted=PdfClipboard.paste(objects(p),items,photoArea());
            if(!publishSelection(p,pasted)){host.error("页面已变化，请重新粘贴");return false;}
            return true;
        }catch(IllegalArgumentException problem){host.error(problem.getMessage());return false;}
    }
    PdfObjectSelection copyTarget(){
        if(hasInkSelection())return selection;
        if(!ready()||!photos.selected())return null;
        PdfObjectSelection group=objects(cache.get(selectedPage));
        int index=group.images.indexOf(photos.selection());
        if(index<0)return null;
        group.markPhoto(index);return group;
    }
    boolean cutIfUnchanged(PdfObjectSelection previous){
        PdfObjectSelection current=copyTarget();
        if(current==null||previous.page!=selectedPage||!previous.current(cache.get(selectedPage).ink,photos.history))return false;
        if(current==previous)return deleteInkSelection();
        if(!current.photos.equals(previous.photos)||current.count()!=1||previous.count()!=1||!photos.selected())return false;
        boolean removed=photos.delete(photoInk(selectedPage));notifyHost();return removed;
    }
    public boolean deleteInkSelection(){return hasInkSelection()&&applySelection(PdfObjectSelection.Op.DELETE,0,0);}
    private void selectObjects(PageState p){
        PdfObjectSelection next=objects(p);
        next.select(p.ink,draft.coordinates(),lassoFree,lassoFilter);
        selection=next.count()>0?next:null;
        notifyHost();
    }
    public float previewDiameter(float normalizedWidth){return normalizedWidth*pageWidth();}
    public void setTwoFingerUndoEnabled(boolean enabled){twoFingerUndoEnabled=enabled;twoFingerTap.reset();palmEvents.resetRepeat();discardPendingFingerInk();}
    public void setTwoFingerUndoTwice(boolean twice){twoFingerTwice=twice;palmEvents.resetRepeat();}
    public void setHorizontalPaging(boolean enabled){
        if(horizontalPaging==enabled)return;finishGesture();stopFling();cancelPageAnimation();cancelDetailRequests();
        horizontalPaging=enabled;zoom=HorizontalPaging.zoomAfterTurn(zoom);panX=panY=0;
        if(layout!=null){scroll=layout.jumpScroll(selectedPage,viewport());updateViewport(zoom>=1);}blockUntilDown=true;
    }
    public boolean isPickingColor(){return picking;}
    public void beginColorPick(){finishGesture();stopFling();cancelPageAnimation();resetVelocity();picking=true;sampleInput.reset();sampleValid=false;notifyHost();invalidate();}
    public void cancelColorPick(){picking=false;sampleInput.reset();sampleValid=false;blockUntilDown=true;notifyHost();invalidate();}
    public int page(){return selectedPage;}
    public float pageHeight(int page){return layout==null||page<0||page>=count?1.4142f:(float)layout.height(page);}
    public boolean ready(){PageState p=cache.get(selectedPage);return p!=null&&p.readable&&p.bitmap!=null&&!p.failed;}
    public boolean canUndo(){return canStep(false);}
    public boolean canRedo(){return canStep(true);}
    private boolean canStep(boolean forward){
        PageState p=cache.get(selectedPage);
        return p!=null&&p.readable&&photos.history.canStep(selectedPage,forward,p.ink);
    }
    public String status(){if(picking)return "拖动取色，松手应用 · 点此取消";if(layout==null)return documentStatus;PageState p=cache.get(selectedPage);return p==null?"加载页面…":p.failed?"页面加载失败，点此重试":!p.readable?"批注读取失败，点此重试":p.status;}
    public void undo(){undo(false);}
    private void undo(boolean fromGesture) {
        finishGesture();
        cancelPageAnimation();
        PageState page = cache.get(selectedPage);
        long order=photos.history.undoOrder(selectedPage);
        InkPage ink=photoInk(selectedPage);
        if(order>0&&order>=(ink==null?0:ink.undoOrder())){
            boolean mixed=ink!=null&&order==ink.undoOrder();
            if(mixed&&(page==null||!page.readable)){host.error("请等待当前页面加载完毕");return;}
            if(photos.history.replay(selectedPage,false,ink)){
                photos.deselect();clearInkSelection();
                if(mixed)persist(page,false);else{notifyHost();invalidate();}
                if(fromGesture){
                    int targetPage=selectedPage;
                    undoNotice.show(this,()->!disposed&&selectedPage==targetPage&&photos.history.redoOrder(targetPage)==order,this::redo);
                }
            }else host.error("此页内容已更新，无法撤销旧选区");
            return;
        }
        if (page == null || !page.readable || !page.ink.undo()) {
            if (fromGesture) host.error("当前页面没有可撤销的编辑");
            return;
        }
        persist(page,false);
        if (fromGesture) {
            long revision = page.revision;
            InkPage history = page.ink;
            List<InkPage.Stroke> target = history.nextRedoSnapshot();
            undoNotice.show(this, () -> !disposed && cache.get(selectedPage) == page
                    && page.revision == revision && InkHistoryRegistry.get(page.key) == history
                    && history.nextRedoSnapshot() == target, this::redo);
        }
    }
    public void redo(){
        finishGesture();cancelPageAnimation();
        InkPage ink=photoInk(selectedPage);
        long order=photos.history.redoOrder(selectedPage);
        PageState page=cache.get(selectedPage);
        if(order!=Long.MAX_VALUE&&order<=(ink==null?Long.MAX_VALUE:ink.redoOrder())){
            boolean mixed=ink!=null&&order==ink.redoOrder();
            if(mixed&&(page==null||!page.readable)){host.error("请等待当前页面加载完毕");return;}
            if(photos.history.replay(selectedPage,true,ink)){
                photos.deselect();clearInkSelection();
                if(mixed)persist(page,false);else{notifyHost();invalidate();}
            }else host.error("此页内容已更新，无法重做旧选区");
            return;
        }
        if(page!=null&&page.readable&&page.ink.redo())persist(page,false);
    }
    public void clearPage(int page){finishGesture();PageState p=cache.get(page);if(p!=null&&p.readable&&!p.ink.strokes().isEmpty()){InkStore.prepareClear(p.key,p.ink.strokes());p.ink.clear();persist(p);}}
    public boolean canRestoreLastClear(int page){PageState p=cache.get(page);return p!=null&&p.readable&&InkStore.hasClearRecovery(directory,p.key);}
    public void restoreLastClear(int page){
        if(disposed)return;finishGesture();final PageState state=cache.get(page);if(state==null||!state.readable)return;state.status="正在恢复清空前批注";notifyHost();
        worker.execute(()->{try{final List<InkPage.Stroke> restored=InkStore.loadClearRecovery(directory,state.key);main.post(()->{
                    if(disposed)return;
                    try{state.ink.restoreCleared(restored);}catch(IllegalArgumentException tooLarge){state.status="恢复失败：合并后批注过多";notifyHost();host.error("清空前后的批注总量过大，未覆盖当前内容");return;}
                    photos.history.clearRedo(state.number);state.readable=true;InkHistoryRegistry.put(state.key,state.ink);List<InkPage.Stroke> snapshot=state.ink.strokes();long version=++state.revision;long storageRevision=InkStore.stage(state.key,snapshot);state.status="正在保存恢复结果";notifyHost();invalidate();
                    worker.execute(()->{boolean ok=true;try{ok=InkStore.consumeClearRecovery(directory,state.key,storageRevision);if(ok)notifyInkSaved();}catch(IOException|RuntimeException problem){ok=false;}final boolean saved=ok;main.post(()->{if(disposed)return;if(state.revision==version)state.status=saved?"已恢复清空前批注":"恢复内容尚未保存，点此重试";notifyHost();if(!saved)host.error("恢复内容未能保存，请保留页面并重试");});});
                });}
            catch(IOException|RuntimeException problem){main.post(()->{if(!disposed){state.status="恢复失败，点此重试";notifyHost();host.error("无法恢复清空前批注，请检查存储空间");}});}});
    }
    public void setReaderDocument(ReaderDocument document){
        readerDocument=document==null?new ReaderDocument():document;photos.bind(readerDocument);host.photosChanged(readerDocument.photos());HashMap<Integer,List<ReaderDocument.Markup>> grouped=new HashMap<>();
        for(ReaderDocument.Markup markup:readerDocument.markups())grouped.computeIfAbsent(markup.page,k->new ArrayList<>()).add(markup);
        HashMap<Integer,List<ReaderDocument.Markup>> ready=new HashMap<>();for(Map.Entry<Integer,List<ReaderDocument.Markup>> entry:grouped.entrySet())ready.put(entry.getKey(),Collections.unmodifiableList(entry.getValue()));markupByPage=Collections.unmodifiableMap(ready);invalidate();
    }
    public void setSearchResults(List<PdfTextSearch.Result> results,PdfTextSearch.Result selected,int hitIndex){
        ArrayList<PdfTextSearch.Hit> flattened=new ArrayList<>();int target=-1;
        if(results!=null)for(PdfTextSearch.Result result:results){for(PdfTextSearch.Hit hit:result.hits){if(result==selected&&hit.ordinal==hitIndex)target=flattened.size();flattened.add(hit);}}
        searchHits=Collections.unmodifiableList(flattened);HashMap<Integer,List<PdfTextSearch.Hit>> grouped=new HashMap<>();for(PdfTextSearch.Hit hit:searchHits)grouped.computeIfAbsent(hit.page,k->new ArrayList<>()).add(hit);
        HashMap<Integer,List<PdfTextSearch.Hit>> ready=new HashMap<>();for(Map.Entry<Integer,List<PdfTextSearch.Hit>> entry:grouped.entrySet())ready.put(entry.getKey(),Collections.unmodifiableList(entry.getValue()));searchByPage=Collections.unmodifiableMap(ready);
        activeSearchHit=target<0&&selected!=null?findFirstHit(selected.page):target;
        if(selected!=null){PdfTextSearch.Hit hit=activeSearchHit>=0?searchHits.get(activeSearchHit):null;jumpTo(selected.page,hit==null||hit.boxes.isEmpty()?0:hit.boxes.get(0).top);invalidate();}
    }
    public boolean nextSearchHit(){return moveSearchHit(1);}
    public boolean previousSearchHit(){return moveSearchHit(-1);}
    public void clearSearchHighlights(){searchHits=Collections.emptyList();searchByPage=Collections.emptyMap();activeSearchHit=-1;invalidate();}
    private int findFirstHit(int page){for(int i=0;i<searchHits.size();i++)if(searchHits.get(i).page==page)return i;return -1;}
    private boolean moveSearchHit(int direction){if(searchHits.isEmpty())return false;activeSearchHit=(activeSearchHit<0?(direction>0?0:searchHits.size()-1):(activeSearchHit+direction+searchHits.size())%searchHits.size());PdfTextSearch.Hit hit=searchHits.get(activeSearchHit);jumpTo(hit.page,hit.boxes.isEmpty()?0:hit.boxes.get(0).top);invalidate();return true;}
    public void beginTextSelection(PdfTextSearch.PageText text,TextSelectionListener listener){
        finishGesture();clearInkSelection();pageText=text;textSelection=null;textSelectionListener=listener;textSelecting=text!=null;textSelectionDragging=false;textAnchorGlyph=textFocusGlyph=-1;
        if(text!=null)jumpTo(text.page);invalidate();
    }
    public boolean isSelectingText(){return textSelecting;}
    public TextSelection textSelection(){return textSelection;}
    public void cancelTextSelection(){textSelecting=false;textSelectionDragging=false;pageText=null;textSelection=null;textSelectionListener=null;textAnchorGlyph=textFocusGlyph=-1;invalidate();}
    public boolean copySelectedText(){
        if(textSelection==null||textSelection.text.length()==0)return false;ClipboardManager clipboard=(ClipboardManager)getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if(clipboard==null)return false;clipboard.setPrimaryClip(ClipData.newPlainText("PDF 摘录",textSelection.text));return true;
    }
    public ReaderDocument.Markup highlightSelectedText(ReaderDocument document,int color){
        if(textSelection==null||document==null)return null;ReaderDocument.Markup markup=document.addMarkup(textSelection.page,color,textSelection.text,textSelection.boxes);setReaderDocument(document);return markup;
    }
    public void retry(){
        if(disposed)return;if(metadataFailed){prepare();invalidate();return;}
        PageState p=cache.get(selectedPage);if(p!=null){if(p.failed||!p.readable){p.bitmap=null;p.failed=false;p.previewLoading=false;}else if(InkStore.pending.containsKey(p.key))persist(p,false);}
        requestPage();
    }
    public void fitWidth(){finishGesture();stopFling();cancelPageAnimation();cancelDetailRequests();double anchor=scroll;zoom=1;panX=panY=0;scroll=anchor;updateViewport();}
    public int zoomPercent(){return ZoomLimits.percent(zoom);}
    public void setZoomPercent(int percent){
        if(layout==null||disposed||getWidth()<=0||getHeight()<=0)return;
        finishGesture();stopFling();cancelPageAnimation();cancelDetailRequests();
        float focusX=getWidth()/2f,focusY=getHeight()/2f;
        double anchorY=horizontalPaging?(focusY-top(selectedPage))/pageWidth():scroll+focusY/pageWidth();
        float anchorX=(focusX-left())/pageWidth();
        applyFocusedZoom((float)ZoomLimits.clamp(percent/100.0),focusX,focusY,anchorX,anchorY);
    }
    public void jumpTo(int page){
        requestJump(page,Float.NaN);
    }
    /** Immediately positions a page-coordinate y near the upper third of the viewport. */
    public void jumpTo(int page,float normalizedY){
        if(!Float.isNaN(normalizedY)&&!Float.isInfinite(normalizedY))requestJump(page,normalizedY);
    }
    private void requestJump(int page,float normalizedY){
        if(page<0||page>=count||disposed)return;
        if(page!=selectedPage)cancelTextPlacement();
        finishGesture();stopFling();cancelPageAnimation();cancelDetailRequests();
        pendingViewport=null;initialPage=page;selectedPage=page;pendingY=normalizedY;positionPending=true;
        applyPendingPosition();
    }
    private void applyPendingPosition(){
        if(pendingViewport!=null){applyPendingViewport();return;}
        if(!positionPending||layout==null||getWidth()<=0||getHeight()<=0)return;
        positionPending=false;int page=initialPage;selectedPage=page;
        if(Float.isNaN(pendingY)){
            if(horizontalPaging)zoom=HorizontalPaging.zoomAfterTurn(zoom);
            panX=panY=0;scroll=layout.jumpScroll(page,viewport());
        }
        else{float y=Math.max(0,Math.min((float)layout.height(page),pendingY));panX=0;
            if(horizontalPaging){float centered=(getHeight()-(float)layout.height(page)*pageWidth())/2;panY=getHeight()*.35f-centered-y*pageWidth();panY=HorizontalPaging.clampPan(panY,(float)layout.height(page)*pageWidth(),getHeight(),dp(10));}
            else{scroll=layout.clampScroll(layout.top(page)+y-viewport()*.35,viewport());panY=0;}
        }
        notifyHost();invalidate();requestPage();requestDetailSoon();
    }
    private void applyPendingViewport(){
        if(pendingViewport==null||layout==null||getWidth()<=0||getHeight()<=0)return;
        ViewportSnapshot saved=pendingViewport;pendingViewport=null;
        horizontalPaging=saved.horizontalPaging;selectedPage=initialPage=saved.page;
        zoom=saved.zoom;float width=pageWidth();
        panX=ReaderViewportMath.panX(width,saved.anchorX);
        if(horizontalPaging){
            panY=ReaderViewportMath.panY((float)layout.height(saved.page)*width,saved.anchorY);
            scroll=layout.jumpScroll(saved.page,viewport());
        }else{
            panY=0;scroll=ReaderViewportMath.selectionScroll(layout.top(saved.page),layout.height(saved.page),viewport(),saved.anchorY);
        }
        updateViewport(true);
        if(selectedPage==saved.page)notifyHost();
        requestDetailSoon();
    }
    private void cancelPageAnimation(){
        if(pageAnimator!=null){pageAnimator.removeAllListeners();pageAnimator.removeAllUpdateListeners();pageAnimator.cancel();pageAnimator=null;}
        slideOffset=0;slideTarget=-1;invalidate();
    }
    private void finishPageTurn(int destination){
        boolean changed=destination!=selectedPage;
        if(changed){
            selectedPage=initialPage=destination;zoom=HorizontalPaging.zoomAfterTurn(zoom);panX=panY=0;notifyHost();
        }
        updateViewport();
        // The host may resize this view after the slide completes.
        if(changed)host.readingScrolled();
    }
    private void animatePage(int target){
        if(layout==null||disposed)return;finishGesture();stopFling();cancelDetailRequests();resetVelocity();blockUntilDown=true;
        if(pageAnimator!=null){pageAnimator.removeAllListeners();pageAnimator.removeAllUpdateListeners();pageAnimator.cancel();pageAnimator=null;}
        final int destination=Math.max(0,Math.min(count-1,target));
        if(destination!=selectedPage)slideTarget=destination;
        float end=destination==selectedPage?0:(destination>selectedPage?-getWidth():getWidth());
        if(Math.abs(end-slideOffset)<0.5f){cancelPageAnimation();finishPageTurn(destination);return;}
        android.animation.ValueAnimator animator=android.animation.ValueAnimator.ofFloat(slideOffset,end);pageAnimator=animator;
        animator.setDuration(Math.max(150,Math.min(300,(long)(240*Math.abs(end-slideOffset)/Math.max(1,getWidth())))));
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        animator.addUpdateListener(a->{slideOffset=(float)a.getAnimatedValue();invalidate();});
        animator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(pageAnimator!=a||disposed)return;pageAnimator=null;slideOffset=0;slideTarget=-1;
                finishPageTurn(destination);
            }
        });requestPage();animator.start();
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        if(layout!=null){
            if(horizontalPaging)cancelPageAnimation();
            if(positionPending||pendingViewport!=null)applyPendingPosition();
            else if(oldw>0&&oldh>0&&w>0&&h>0){
                cancelZoomAnimation();
                float oldBase=horizontalPaging?HorizontalPaging.fitWidth(oldw,oldh,layout.height(selectedPage),dp(10)):Math.max(1,oldw-dp(20));
                float oldScale=oldBase*zoom,newBase=horizontalPaging?fittedWidth(selectedPage):Math.max(1,w-dp(20));
                if(zoom>1)zoom=(float)ZoomLimits.clamp(oldScale/newBase);
                float ratio=pageWidth()/oldScale;panX*=ratio;
                if(horizontalPaging)panY*=ratio;
                else scroll=TouchNavigation.resizedScroll(scroll,oldh,oldScale,h,pageWidth());
                // Sidebar and toolbar layout changes do not select a different page.
                updateViewport(false);
            }
            else{
                // Collapsing the title row moves this view while a finger is still down.
                // Keep document content under that finger; navigation deltas use raw coordinates.
                if(navigationActive&&w==oldw&&!horizontalPaging){int[] position=new int[2];getLocationOnScreen(position);scroll+=(position[1]-gestureViewY)/pageWidth();gestureViewY=position[1];}
                updateViewport();
            }
        }
    }
    private void updateViewport(){
        updateViewport(true);
    }
    private void updateViewport(boolean updateSelection){
        if(layout==null||disposed)return;
        if(horizontalPaging){panX=HorizontalPaging.clampPan(panX,pageWidth(),getWidth(),dp(10));panY=HorizontalPaging.clampPan(panY,(float)layout.height(selectedPage)*pageWidth(),getHeight(),dp(10));invalidate();requestPage();return;}
        scroll=layout.clampScroll(scroll,viewport());float limit=maxPan();panX=Math.max(-limit,Math.min(limit,panX));
        if(updateSelection&&writing==null){int next=layout.pageAt(scroll+ReaderViewportMath.selectionProbe(viewport()));if(next!=selectedPage){cancelDetailRequests();selectedPage=next;notifyHost();}}
        invalidate();requestPage();
    }
    private void notifyHost(){if(photos.selected()&&photos.page()!=selectedPage)photos.deselect();if(selection!=null&&!hasInkSelection())clearInkSelection();undoNotice.refresh();if(!disposed)host.changed(selectedPage);}
    private int[] visible(){return horizontalPaging?new int[]{selectedPage,selectedPage}:layout.visibleRange(scroll,viewport());}
    private PageState session(int page){PageState state=cache.get(page);if(state==null){state=new PageState(page,docId+"-"+page);InkPage retained=InkHistoryRegistry.get(state.key);if(retained!=null){state.ink=retained;state.readable=true;state.status=InkStore.pending.containsKey(state.key)?"未保存，点此重试":"已保存";}cache.put(page,state);}return state;}
    private boolean needsPreview(int page){PageState state=cache.get(page);return state==null||state.bitmap==null&&!state.previewLoading&&!state.failed;}
    private boolean suspendRendering;
    void resumeDrawing(){
        if(disposed||!suspendRendering)return;
        suspendRendering=false;requestPage();requestDetailSoon();invalidate();
    }
    void trimMemory(boolean hidden){
        if(disposed)return;
        photos.trim();suspendRendering=hidden;
        cancelDetailRequests();clearDetailCache();strokeCache.clear();
        int[] range=layout==null?new int[]{selectedPage,selectedPage}:visible();
        for(PageState p:cache.values()){
            if(p==writing||p.number==selectedPage||p.number==slideTarget)continue;
            if(hidden||p.number<range[0]||p.number>range[1])p.bitmap=null;
        }
    }
    private void requestPage(){
        if(suspendRendering||layout==null||disposed||loading||getWidth()<1||getHeight()<1)return;
        int[] range=visible();int wanted=-1;
        if(needsPreview(selectedPage))wanted=selectedPage;
        else if(slideTarget>=0&&needsPreview(slideTarget))wanted=slideTarget;
        else for(int p=range[0];p<=range[1];p++)if(needsPreview(p)){wanted=p;break;}
        long budget=PdfRenderPlan.previewBudget(Runtime.getRuntime().maxMemory());
        final int pixelLimit=PdfRenderPlan.previewPixels(budget,range[1]-range[0]+1);
        if(wanted<0){
            long bytes=0;int bitmapCount=0;
            for(PageState p:cache.values())if(p.bitmap!=null){bytes+=p.bitmap.getAllocationByteCount();bitmapCount++;}
            if(bitmapCount<5&&bytes+pixelLimit*4L<=budget){
                if(selectedPage+1<count&&needsPreview(selectedPage+1))wanted=selectedPage+1;
                else if(selectedPage>0&&needsPreview(selectedPage-1))wanted=selectedPage-1;
            }
        }
        if(wanted<0){requestDetailSoon();return;}
        trimCache();
        final int page=wanted;final PageState state=session(page);final boolean loadInk=!state.readable;
        final int pixels=Math.max(800,Math.min(1800,(int)(getWidth()*1.6f)));loading=true;state.previewLoading=true;
        worker.execute(()->{
            if(disposed){return;}Bitmap rendered=null;List<InkPage.Stroke> loadedInk=null;boolean inkReadable=!loadInk,failed=false;float measuredRatio=0;
            try(PdfRenderer.Page source=previews().openPage(page)){
                measuredRatio=source.getHeight()/(float)source.getWidth();
                int[] d=PageMath.dimensions(source.getWidth(),source.getHeight(),pixels);
                double shrink=Math.min(1,Math.sqrt(pixelLimit/((double)d[0]*d[1])));d[0]=Math.max(1,(int)(d[0]*shrink));d[1]=Math.max(1,(int)(d[1]*shrink));
                rendered=Bitmap.createBitmap(d[0],d[1],Bitmap.Config.ARGB_8888);rendered.eraseColor(Color.WHITE);source.render(rendered,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                if(loadInk)try{loadedInk=InkStore.load(directory,state.key);inkReadable=true;}catch(IOException e){inkReadable=false;}
            }catch(Exception|OutOfMemoryError e){if(rendered!=null){rendered.recycle();rendered=null;}releasePreviews();failed=true;}
            final Bitmap readyBitmap=rendered;final List<InkPage.Stroke> readyInk=loadedInk;final boolean readyReadable=inkReadable,renderFailed=failed;final float readyRatio=measuredRatio;
            main.post(()->{
                loading=false;state.previewLoading=false;if(disposed){if(readyBitmap!=null)readyBitmap.recycle();return;}
                if(page!=selectedPage&&page!=slideTarget&&Math.abs(page-selectedPage)>1){
                    int[] currentRange=visible();
                    if(page<currentRange[0]||page>currentRange[1]){
                        if(readyBitmap!=null)readyBitmap.recycle();
                        trimCache();requestPage();return;
                    }
                }
                if(readyRatio>0)recalibratePage(page,readyRatio);
                if(readyBitmap!=null){state.bitmap=readyBitmap;state.failed=false;}else if(state.bitmap==null)state.failed=renderFailed;
                if(loadInk&&!state.readable){
                    InkPage shared=readyReadable?InkHistoryRegistry.open(state.key,readyInk):InkHistoryRegistry.get(state.key);
                    if(shared!=null){state.ink=shared;state.readable=true;state.status=InkStore.pending.containsKey(state.key)?"未保存，点此重试":"已保存";}
                }
                trimCache();notifyHost();invalidate();requestPage();requestDetailSoon();
            });
        });
    }
    private void recalibratePage(int page,float ratio){
        if(layout==null||page<0||page>=layout.size()||Math.abs(layout.height(page)-ratio)<.0001)return;
        float renderedWidth=pageWidth();double anchorOffset=scroll-layout.top(selectedPage);
        double anchorY=page==selectedPage?(horizontalPaging
                ?ReaderViewportMath.horizontalPageAnchor((float)layout.height(page)*renderedWidth,panY)
                :ReaderViewportMath.verticalAnchor(scroll,layout.top(page),layout.height(page),viewport())):0;
        layout=layout.withHeight(page,ratio);
        if(horizontalPaging&&page==selectedPage){
            // A whole-page view stays at the chosen fraction of the measured page.
            if(zoom>1)zoom=(float)ZoomLimits.clamp(renderedWidth/fittedWidth(selectedPage));
            panY=ReaderViewportMath.panY(ratio*pageWidth(),(float)anchorY);
        }
        if(!horizontalPaging)scroll=layout.clampScroll(page==selectedPage
                ?ReaderViewportMath.scroll(layout.top(page),ratio,viewport(),anchorY)
                :layout.top(selectedPage)+anchorOffset,viewport());
    }
    private void trimCache(){
        if(layout==null)return;int[] visible=visible();long bytes=0;for(PageState p:cache.values())if(p.bitmap!=null)bytes+=p.bitmap.getAllocationByteCount();
        long budget=PdfRenderPlan.previewBudget(Runtime.getRuntime().maxMemory());
        ArrayList<PageState> candidates=new ArrayList<>(cache.values());Collections.sort(candidates,(a,b)->Integer.compare(Math.abs(b.number-selectedPage),Math.abs(a.number-selectedPage)));
        int bitmapCount=0;for(PageState item:cache.values())if(item.bitmap!=null)bitmapCount++;
        for(PageState p:candidates){
            if(p==writing||p.number==selectedPage||p.number==slideTarget||p.number>=visible[0]&&p.number<=visible[1])continue;
            if(bitmapCount<=5&&bytes<=budget&&Math.abs(p.number-selectedPage)<=2)continue;
            if(p.bitmap!=null){bytes-=p.bitmap.getAllocationByteCount();p.bitmap=null;bitmapCount--;}
        }
        if(cache.size()>20)for(PageState p:candidates){if(cache.size()<=20)break;if(p!=writing&&p.number!=selectedPage&&p.number!=slideTarget&&p.bitmap==null&&!p.previewLoading)cache.remove(p.number);}
    }
    private static final class RenderedTile {final PdfRenderPlan.Tile tile;final Bitmap bitmap;RenderedTile(PdfRenderPlan.Tile tile,Bitmap bitmap){this.tile=tile;this.bitmap=bitmap;}}
    private void requestDetailSoon(){if(suspendRendering||disposed)return;removeCallbacks(detailRequest);postDelayed(detailRequest,150);}
    private void cancelDetailRequests(){detailGeneration++;detailPending.clear();detailFailed.clear();renderWorker.getQueue().clear();removeCallbacks(detailRequest);}
    private void requestDetail(){
        if(suspendRendering||disposed||layout==null||getWidth()<1||getHeight()<1||!detailPending.isEmpty())return;
        int[] range=visible();ArrayList<PdfRenderPlan.Tile> wanted=new ArrayList<>();
        long remaining=PdfRenderPlan.detailBudget(Runtime.getRuntime().maxMemory());
        for(int page=range[0];page<=range[1]&&wanted.size()<4;page++){
            PageState state=cache.get(page);if(state==null||state.bitmap==null||state.failed)continue;
            float w=pageWidth(),x=left(),y=top(page),ratio=(float)layout.height(page);
            int renderWidth=PdfRenderPlan.renderWidth(state.bitmap.getWidth(),w);if(renderWidth==0)continue;
            float visibleLeft=(0-x)/w,visibleTop=(0-y)/w,visibleRight=(getWidth()-x)/w,visibleBottom=(getHeight()-y)/w;
            List<PdfRenderPlan.Tile> plan=PdfRenderPlan.visible(page,renderWidth,ratio,visibleLeft,visibleTop,visibleRight,visibleBottom);
            int limit=PdfRenderPlan.fittingTiles(plan,remaining);
            for(int i=0;i<limit;i++){
                PdfRenderPlan.Tile tile=plan.get(i);
                remaining-=tile.bytes();
                // get() promotes retained visible tiles in the access-ordered LRU.
                if(detailCache.get(tile.key)==null&&!detailFailed.contains(tile.key)&&wanted.size()<4)wanted.add(tile);
            }
        }
        if(wanted.isEmpty()){trimDetailCache();return;}
        final int generation=++detailGeneration;for(PdfRenderPlan.Tile tile:wanted)detailPending.add(tile.key);
        try{renderWorker.execute(()->renderDetails(generation,wanted));}catch(RejectedExecutionException ignored){detailPending.clear();}
    }
    private void renderDetails(int generation,List<PdfRenderPlan.Tile> wanted){
        if(disposed||generation!=detailGeneration||Thread.currentThread().isInterrupted())return;
        ArrayList<RenderedTile> rendered=new ArrayList<>();
        try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(fd)){
            int opened=-1;PdfRenderer.Page source=null;
            try{
                for(PdfRenderPlan.Tile tile:wanted){
                    if(disposed||generation!=detailGeneration||Thread.currentThread().isInterrupted())break;
                    if(opened!=tile.key.page){if(source!=null)source.close();source=renderer.openPage(tile.key.page);opened=tile.key.page;}
                    Bitmap bitmap=null;try{
                        bitmap=Bitmap.createBitmap(tile.width,tile.height,Bitmap.Config.ARGB_8888);bitmap.eraseColor(Color.WHITE);
                        float scale=tile.key.renderWidth/(float)source.getWidth();Matrix matrix=new Matrix();
                        matrix.setValues(new float[]{scale,0,-tile.left,0,scale,-tile.top,0,0,1});
                        source.render(bitmap,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);rendered.add(new RenderedTile(tile,bitmap));bitmap=null;
                    }catch(RuntimeException|OutOfMemoryError problem){if(bitmap!=null)bitmap.recycle();break;}
                }
            }finally{if(source!=null)source.close();}
        }catch(Exception|OutOfMemoryError ignored){}
        main.post(()->{
            if(disposed||generation!=detailGeneration){for(RenderedTile item:rendered)if(!item.bitmap.isRecycled())item.bitmap.recycle();return;}
            for(PdfRenderPlan.Tile tile:wanted)detailPending.remove(tile.key);
            HashSet<PdfRenderPlan.Key> completed=new HashSet<>();for(RenderedTile item:rendered)completed.add(item.tile.key);for(PdfRenderPlan.Tile tile:wanted)if(!completed.contains(tile.key))detailFailed.add(tile.key);
            for(RenderedTile item:rendered){Bitmap previous=detailCache.put(item.tile.key,item.bitmap);if(previous!=null)detailBytes-=previous.getAllocationByteCount();detailBytes+=item.bitmap.getAllocationByteCount();}
            detailDrawList.clear();detailDrawListDirty=true;trimDetailCache();invalidate();requestDetailSoon();
        });
    }
    private void trimDetailCache(){
        long budget=PdfRenderPlan.detailBudget(Runtime.getRuntime().maxMemory());
        Iterator<Map.Entry<PdfRenderPlan.Key,Bitmap>> iterator=detailCache.entrySet().iterator();
        while(detailBytes>budget&&iterator.hasNext()){Map.Entry<PdfRenderPlan.Key,Bitmap> entry=iterator.next();Bitmap bitmap=entry.getValue();detailBytes-=bitmap.getAllocationByteCount();iterator.remove();detailDrawList.clear();detailDrawListDirty=true;}
    }
    // Once drawn, a bitmap can still belong to the render thread's display list.
    // Eviction drops our reference; GC releases pixels after the last renderer is done.
    private void clearDetailCache(){detailCache.clear();detailBytes=0;detailDrawList.clear();detailDrawListDirty=true;}
    private void persist(PageState p){persist(p,true);}
    private void persist(PageState p,boolean newEdit){
        if(newEdit)photos.history.clearRedo(p.number);
        if(disposed)return;
        InkHistoryRegistry.put(p.key,p.ink);List<InkPage.Stroke> snapshot=p.ink.strokes();long version=++p.revision;long storageRevision=InkStore.stage(p.key,snapshot);p.status="保存中";notifyHost();invalidate();
        worker.execute(()->{
            try{
                // A newer staged revision or a backup flush can retire this write before the worker starts.
                if(InkStore.saveStaged(directory,p.key,storageRevision))notifyInkSaved();
                main.post(()->{if(!disposed&&p.revision==version){p.status=InkStore.pending.containsKey(p.key)?"保存中":"已保存";notifyHost();}});
            }catch(IOException|RuntimeException problem){
                main.post(()->{if(!disposed&&p.revision==version&&p.ink.strokes()==snapshot&&InkStore.pending.containsKey(p.key)){
                    p.status="未保存，点此重试";notifyHost();host.error("批注保存失败，请检查空间并返回对应页点击状态重试");
                }});
            }
        });
    }
    void notifyInkSaved(){
        try{host.inkSaved(docId,System.currentTimeMillis());}catch(RuntimeException ignored){}
    }
    private void drawStroke(Canvas canvas,InkPage.Stroke stroke){
        InkStrokeRenderer.draw(canvas,pen,stroke);
    }
    private void drawDisplayStroke(Canvas canvas,InkPage.Stroke stroke){
        InkStrokeRenderer.draw(canvas,pen,stroke,nightPageDisplay?NightInk.display(stroke.color,NightPageDisplay.PAPER):stroke.color);
    }
    private void drawPage(Canvas c,int page,float x,float y,float w){
        float h=(float)(layout.height(page)*w);PageState p=cache.get(page);paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x1636291f);c.drawRect(x-dp(1),y+dp(2),x+w+dp(1),y+h+dp(3),paint);
        paint.setColor(nightPageDisplay?NightPageDisplay.PAPER:Color.WHITE);c.drawRect(x,y,x+w,y+h,paint);
        if(p==null||p.bitmap==null){paint.setColor(AppColors.MUTED);paint.setTextSize(dp(13));paint.setTextAlign(Paint.Align.CENTER);c.drawText(p!=null&&p.failed?"此页加载失败":"正在加载第 "+(page+1)+" 页",x+w/2,Math.max(dp(24),Math.min(getHeight()-dp(28),y+h/2)),paint);return;}
        drawPdfLayer(c,p,x,y,w,h,nightPageDisplay);c.save();c.translate(x,y);c.scale(w,w);c.clipRect(0,0,1,(float)layout.height(page));
        PdfObjectSelection moving=movingSelection&&p==writing&&hasInkSelection()?selection:null;
        photos.draw(c,page,x,y,w,moving,selectionX,selectionY);
        List<ReaderDocument.Markup> markups=markupByPage.get(page);if(markups!=null)for(ReaderDocument.Markup markup:markups)drawBoxes(c,markup.boxes,(markup.color&0x00ffffff)|0x55000000,false);
        List<ReaderDocument.TextBox> words=photos.history.text(page);
        for(int index=0;index<words.size();index++){
            ReaderDocument.TextBox saved=words.get(index);
            ReaderDocument.TextBox box=saved==touchedTextBox&&draggedText!=null?draggedText:saved;
            boolean shift=moving!=null&&moving.boxes.get(index);
            if(shift){c.save();c.translate(selectionX,selectionY);}
            PdfTextBoxes.draw(c,paint,box,nightPageDisplay?NightInk.display(box.color,NightPageDisplay.PAPER):box.color);
            if(shift)c.restore();
        }
        PdfTextSearch.Hit active=activeSearchHit>=0&&activeSearchHit<searchHits.size()?searchHits.get(activeSearchHit):null;List<PdfTextSearch.Hit> pageHits=searchByPage.get(page);
        if(pageHits!=null)for(PdfTextSearch.Hit hit:pageHits)drawBoxes(c,hit.boxes,hit==active?0x88f28c28:0x55f6c343,hit==active);
        if(textSelection!=null&&textSelection.page==page)drawBoxes(c,textSelection.boxes,0x663b82f6,true);
        if(moving!=null&&!moving.ink.isEmpty())drawMovingInk(c,moving,-x/w,-y/w,(getWidth()-x)/w,(getHeight()-y)/w);
        else p.inkDrawing.draw(c,pen,strokeCache,p==writing&&erased!=null?erased:p.ink.strokes(),-x/w,-y/w,(getWidth()-x)/w,(getHeight()-y)/w,nightPageDisplay,NightPageDisplay.PAPER);
        if(p==writing&&draft!=null&&draft.size()>0){
            if(preview.shape()!=null)drawDisplayStroke(c,preview.shape());
            else if(isShapeMode()){if(draft.size()>=2)drawDisplayStroke(c,draftShape());}
            else if(mode==TOOL_LASSO&&!lassoFree){
                int last=draft.size()-1;
                selectionBounds.set(Math.min(draft.x(0),draft.x(last)),Math.min(draft.y(0),draft.y(last)),
                        Math.max(draft.x(0),draft.x(last)),Math.max(draft.y(0),draft.y(last)));
                outline(c);
            }else if(nibEnabled||draft.size()>1||mode==TOOL_LASSO)preview.draw(draft,c,pen,nightPageDisplay?NightInk.display(draftColor,NightPageDisplay.PAPER):draftColor,draftWidth);
        }
        if(page==selectedPage&&hasInkSelection()){measureInkSelection();outline(c);}c.restore();
        photos.drawHandles(c,page,x,y,w);
    }
    private void drawMovingInk(Canvas canvas,PdfObjectSelection group,float left,float top,float right,float bottom){
        // Draw the cached geometry in the new coordinate space. Rebuild strokes only on release.
        for(int i=0;i<group.strokes.size();i++){
            InkPage.Stroke item=group.strokes.get(i);
            boolean selected=group.ink.get(i);
            float x=selected?selectionX:0,y=selected?selectionY:0;
            if(item.right+x+item.width<left||item.left+x-item.width>right
                    ||item.bottom+y+item.width<top||item.top+y-item.width>bottom)continue;
            if(selected){canvas.save();canvas.translate(x,y);}
            strokeCache.draw(canvas,pen,item,nightPageDisplay?NightInk.display(item.color,NightPageDisplay.PAPER):item.color);
            if(selected)canvas.restore();
        }
    }
    private void measureInkSelection(){
        selectionBounds.set(selection.l+selectionX-.008f,selection.t+selectionY-.008f,
                selection.r+selectionX+.008f,selection.b+selectionY+.008f);
    }
    private void outline(Canvas canvas){
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(Math.max(.001f,dp(1.5f)/pageWidth()));
        paint.setColor(AppColors.ACCENT);paint.setPathEffect(selectionDash);
        canvas.drawRoundRect(selectionBounds,.008f,.008f,paint);
        paint.setPathEffect(null);paint.setStyle(Paint.Style.FILL);
    }
    private void drawPdfLayer(Canvas c,PageState state,float x,float y,float w,float h,boolean night){
        // Base raster and detail tiles must share the same transform; annotations are drawn later.
        if(night)paint.setColorFilter(NightPageDisplay.PDF_FILTER);
        try{
        bitmapDestination.set(x,y,x+w,y+h);c.drawBitmap(state.bitmap,null,bitmapDestination,paint);
        if(detailDrawListDirty){detailDrawList.clear();detailDrawList.addAll(detailCache.entrySet());Collections.sort(detailDrawList,(a,b)->Integer.compare(a.getKey().renderWidth,b.getKey().renderWidth));detailDrawListDirty=false;}
        c.save();c.clipRect(x,y,x+w,y+h);
        for(Map.Entry<PdfRenderPlan.Key,Bitmap> entry:detailDrawList){PdfRenderPlan.Key key=entry.getKey();Bitmap bitmap=entry.getValue();
            if(key.page!=state.number||bitmap.isRecycled())continue;
            float left=x+key.column*PdfRenderPlan.TILE_SIZE*w/key.renderWidth,top=y+key.row*PdfRenderPlan.TILE_SIZE*w/key.renderWidth;
            float right=left+bitmap.getWidth()*w/key.renderWidth,bottom=top+bitmap.getHeight()*w/key.renderWidth;
            if(right<0||bottom<0||left>getWidth()||top>getHeight())continue;
            bitmapDestination.set(left,top,right,bottom);c.drawBitmap(bitmap,null,bitmapDestination,paint);detailCache.get(key);
        }c.restore();
        }finally{if(night)paint.setColorFilter(null);}
    }
    private void drawBoxes(Canvas canvas,List<ReaderDocument.Box> boxes,int color,boolean outline){
        paint.setStyle(Paint.Style.FILL);paint.setColor(color);for(ReaderDocument.Box box:boxes)canvas.drawRoundRect(box.left,box.top,box.right,box.bottom,.003f,.003f,paint);
        if(outline){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.0015f);paint.setColor(0xffd97718);for(ReaderDocument.Box box:boxes)canvas.drawRoundRect(box.left,box.top,box.right,box.bottom,.003f,.003f,paint);paint.setStyle(Paint.Style.FILL);}
    }
    @Override protected void onDraw(Canvas c){
        strokeCache.beginFrame();
        super.onDraw(c);paint.setStyle(Paint.Style.FILL);
        if(layout==null){paint.setColor(AppColors.MUTED);paint.setTextSize(dp(14));paint.setTextAlign(Paint.Align.CENTER);c.drawText(documentStatus,getWidth()/2f,getHeight()/2f,paint);return;}
        photos.beginFrame();
        int[] range=visible();float w=pageWidth(),x=left();
        if(horizontalPaging){c.save();c.clipRect(slideOffset,0,slideOffset+getWidth(),getHeight());}
        for(int page=range[0];page<=range[1];page++)drawPage(c,page,x+(horizontalPaging?slideOffset:0),top(page),w);
        if(horizontalPaging)c.restore();
        if(textSelection!=null&&pageText!=null&&textAnchorGlyph>=0&&textFocusGlyph>=0)drawTextSelectionHandles(c);
        if(horizontalPaging&&slideTarget>=0&&slideTarget!=selectedPage){
            float targetWidth=fittedWidth(slideTarget)*HorizontalPaging.zoomAfterTurn(zoom),slot=slideOffset+(slideTarget>selectedPage?getWidth():-getWidth()),targetX=(getWidth()-targetWidth)/2f+slot;
            c.save();c.clipRect(slot,0,slot+getWidth(),getHeight());
            drawPage(c,slideTarget,targetX,(getHeight()-(float)layout.height(slideTarget)*targetWidth)/2,targetWidth);
            c.restore();
        }
        photos.endFrame();
        if(hoverTip&&writing==null){
            float radius=hoverRubber?dp(eraserDiameter)/2:Math.max(dp(2),width*pageWidth()/2);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3));paint.setColor(Color.WHITE);c.drawCircle(cursorX,cursorY,radius,paint);
            paint.setStrokeWidth(dp(1.5f));paint.setColor(hoverRubber?AppColors.ACCENT_DARK:color);c.drawCircle(cursorX,cursorY,radius,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if(cursorVisible&&erased!=null){float radius=dp(eraserDiameter)/2;paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3));paint.setColor(Color.WHITE);c.drawCircle(cursorX,cursorY,radius,paint);paint.setStrokeWidth(dp(1.3f));paint.setColor(AppColors.ACCENT_DARK);c.drawCircle(cursorX,cursorY,radius,paint);paint.setStyle(Paint.Style.FILL);}
        if(picking&&sampleValid){
            float r=dp(25),cx=Math.max(r+dp(6),Math.min(getWidth()-r-dp(6),sampleX)),cy=sampleY-dp(64);
            if(cy<r+dp(8))cy=sampleY+dp(70);cy=Math.max(r+dp(8),Math.min(getHeight()-r-dp(26),cy));
            paint.setColor(Color.WHITE);c.drawCircle(cx,cy,r+dp(4),paint);paint.setColor(sampledColor);c.drawCircle(cx,cy,r,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(AppColors.INK);c.drawCircle(cx,cy,r,paint);paint.setStyle(Paint.Style.FILL);
            paint.setColor(AppColors.INK);c.drawRoundRect(cx-dp(40),cy+r+dp(6),cx+dp(40),cy+r+dp(27),dp(6),dp(6),paint);
            paint.setColor(Color.WHITE);paint.setTextSize(dp(11));paint.setTextAlign(Paint.Align.CENTER);c.drawText(String.format(Locale.ROOT,"#%06X",sampledColor&0xffffff),cx,cy+r+dp(21),paint);
            paint.setColor(Color.WHITE);paint.setStrokeWidth(dp(3));c.drawLine(sampleX-dp(8),sampleY,sampleX+dp(8),sampleY,paint);c.drawLine(sampleX,sampleY-dp(8),sampleX,sampleY+dp(8),paint);
            paint.setColor(AppColors.INK);paint.setStrokeWidth(dp(1));c.drawLine(sampleX-dp(8),sampleY,sampleX+dp(8),sampleY,paint);c.drawLine(sampleX,sampleY-dp(8),sampleX,sampleY+dp(8),paint);
        }
        zoomBadge.draw(c,getWidth(),getResources().getDisplayMetrics().density,zoom);
        drawEdges(c);
    }
    private float[] selectionHandle(int glyph,boolean leading){
        ReaderDocument.Box b=pageText.tokens.get(glyph).box;
        return new float[]{left()+(leading?b.left:b.right)*pageWidth(),top(pageText.page)+b.bottom*pageWidth()};
    }
    private void drawTextSelectionHandles(Canvas canvas){
        int first=Math.min(textAnchorGlyph,textFocusGlyph),last=Math.max(textAnchorGlyph,textFocusGlyph);
        drawTextSelectionHandle(canvas,selectionHandle(first,true),true);
        drawTextSelectionHandle(canvas,selectionHandle(last,false),false);
    }
    private void drawTextSelectionHandle(Canvas canvas,float[] point,boolean leading){
        float direction=leading?-1:1;
        paint.setColor(0xff2475d6);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));
        canvas.drawLine(point[0],point[1]-dp(17),point[0],point[1]+dp(5),paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(point[0]+direction*dp(6),point[1]+dp(9),dp(6),paint);
    }
    private void sampleColor(float screenX,float screenY){
        sampleX=screenX;sampleY=screenY;sampleValid=false;if(layout==null)return;
        double documentY=scroll+screenY/pageWidth();int page=horizontalPaging?selectedPage:layout.pageAt(documentY);PageState p=cache.get(page);
        float x=inkX(screenX),y=horizontalPaging?(screenY-top(page))/pageWidth():(float)(documentY-layout.top(page));
        if(p==null||p.bitmap==null||p.failed||x<0||x>1||y<0||y>layout.height(page)){invalidate();return;}
        // Sample the same rendered PDF + committed ink composition as the page canvas.
        Bitmap pixel=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        try{Canvas c=new Canvas(pixel);c.drawColor(Color.WHITE);float w=pageWidth();c.translate(0.5f-x*w,0.5f-y*w);
            drawPdfLayer(c,p,0,0,w,(float)layout.height(page)*w,false);
            c.scale(w,w);
            for(InkPage.Stroke s:p.ink.strokes())drawStroke(c,s);
            sampledColor=pixel.getPixel(0,0)|0xff000000;sampleValid=true;
        }finally{pixel.recycle();}invalidate();
    }
    private boolean pickingTouch(MotionEvent e){
        int action=e.getActionMasked(),changed=e.getActionIndex();
        int index=e.findPointerIndex(sampleInput.activeId);
        int route=sampleInput.route(action,e.getPointerId(changed),e.getToolType(changed),index>=0);
        if(route==InkInput.BEGIN){sampleColor(e.getX(changed),e.getY(changed));return true;}
        if(route==InkInput.CANCEL){sampleValid=false;invalidate();return true;}
        if(route==InkInput.MOVE)sampleColor(e.getX(index),e.getY(index));
        if(route==InkInput.END){
            sampleColor(e.getX(index),e.getY(index));
            if(sampleValid){int picked=sampledColor;cancelColorPick();host.colorPicked(picked);}else host.error("请在已加载的 PDF 页面内取色");
        }return true;
    }
    private float inkX(float x){return (x-left())/pageWidth();}
    private float inkY(float y){return (y-top(writing.number))/pageWidth();}
    private static boolean penEraser(MotionEvent event,int index){
        int tool=event.getToolType(index);
        return tool==MotionEvent.TOOL_TYPE_ERASER||(tool==MotionEvent.TOOL_TYPE_STYLUS
                &&(event.getButtonState()&MotionEvent.BUTTON_STYLUS_PRIMARY)!=0);
    }
    private boolean startInk(MotionEvent event,int index){
        float x=event.getX(index),y=event.getY(index),pressure=event.getPressure(index);
        long time=event.getEventTime();
        boolean eraser=penEraser(event,index);
        if(layout==null||mode==0)return false;stopFling();int page=horizontalPaging?selectedPage:layout.pageAt(scroll+y/pageWidth());PageState p=cache.get(page);
        if(p==null||!p.readable||p.bitmap==null||p.failed)return false;
        double localY=(y-top(page))/pageWidth();float localX=inkX(x);if(localX<0||localX>1||localY<0||localY>layout.height(page))return false;
        writing=p;hoverTip=false;penFilter.reset();penFilter.filter(time,x,y);pressureSamples.begin(pressure);selectedPage=page;cursorX=x;cursorY=y;cursorVisible=eraser||mode==3;notifyHost();
        editSnapshot=p.ink.strokes();
        if(eraser||mode==TOOL_LOCAL_ERASER){localEraseDraft=new InkPage(editSnapshot);erased=localEraseDraft.strokes();eraseX=localX;eraseY=(float)localY;cursorVisible=true;localErase(localX,(float)localY);}
        else if(mode==TOOL_ERASER){wholeErasing=true;erased=new ArrayList<>(editSnapshot);eraseX=localX;eraseY=(float)localY;erase(localX,(float)localY);}
        else if(mode==TOOL_LASSO){
            android.content.SharedPreferences prefs=getContext().getSharedPreferences("note_tools",Context.MODE_PRIVATE);
            lassoFree=prefs.getBoolean("lassoFreeform",true);
            lassoFilter=prefs.getInt("lassoFilter",NoteEditorOps.ALL);
            if(hasInkSelection())measureInkSelection();
            if(hasInkSelection()&&selectionBounds.contains(localX,(float)localY)){
                movingSelection=true;moveStartX=localX;moveStartY=(float)localY;selectionX=selectionY=0;
            }
            else{clearInkSelection();writing=p;draft=new InkStrokeRenderer.Live(false,true);draftColor=0xffd97718;draftWidth=Math.max(.0015f,width);point(localX,(float)localY,1);}
        }else{
            draft=new InkStrokeRenderer.Live(mode==TOOL_PEN||mode==TOOL_PENCIL,false);
            draftColor=mode==TOOL_MARKER?InkInput.markerColor(color):(color&0xffffff)|(mode==TOOL_PENCIL?0xb0000000:0xff000000);
            draftWidth=width;point(localX,(float)localY,pressure);
            if(!isShapeMode())preview.begin(event,index,draft,draftColor,draftWidth,pageWidth(),(float)layout.height(page));
        }
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&InkInput.isPen(event.getToolType(index))
                &&mode!=TOOL_LASSO)requestUnbufferedDispatch(event);
        invalidate();return true;
    }
    private void point(float x,float y,float pressure){
        if(draft==null||writing==null)return;
        x=Math.max(0,Math.min(1,x));
        y=Math.max(0,Math.min((float)layout.height(writing.number),y));
        draft.add(x,y,pressureValue(pressure));
    }
    private float pressureValue(float pressure){if(Float.isNaN(pressure)||Float.isInfinite(pressure))return 1;return Math.max(.15f,Math.min(1.5f,.2f+InkInput.pressure(pressure,pressureCurve)*.9f));}
    private void erase(float x,float y){if(erased==null)return;float radius=dp(eraserDiameter)/2/pageWidth();for(int i=erased.size()-1;i>=0;i--)if(InkPage.erasable(erased.get(i),markerEraser,onlyEraseRgb)&&InkPage.hit(erased.get(i),eraseX,eraseY,x,y,radius))erased.remove(i);eraseX=x;eraseY=y;}
    private void localErase(float x,float y){if(localEraseDraft!=null){
        float radius=dp(eraserDiameter)/2/pageWidth();
        try{if(localEraseDraft.erasePartial(eraseX,eraseY,x,y,radius,markerEraser,onlyEraseRgb,true))erased=localEraseDraft.strokes();}
        catch(IllegalArgumentException limit){host.error("本页笔迹较多，请缩小擦除范围或分次擦除");}
        eraseX=x;eraseY=y;
    }}
    private void moveSelection(float x,float y){
        if(!hasInkSelection())return;
        selectionX=selection.dx(x-moveStartX);selectionY=selection.dy(y-moveStartY);
    }
    private void inkPoint(float x,float y,float pressure){
        if(localEraseDraft!=null)localErase(x,y);
        else if(wholeErasing)erase(x,y);
        else if(mode==TOOL_LASSO){if(movingSelection)moveSelection(x,y);else point(x,y,1);}
        else if(isShapeMode()){if(draft!=null){x=Math.max(0,Math.min(1,x));y=Math.max(0,Math.min((float)layout.height(writing.number),y));draft.endShape(x,y);}}
        else point(x,y,pressure);
    }
    private void inkEvent(MotionEvent e,int index,boolean ending){
        if(writing==null||index<0)return;
        cursorX=e.getX(index);cursorY=e.getY(index);
        if(preview.shape()!=null){
            preview.move(e,index,ending,left(),top(writing.number),pageWidth());
            invalidate();return;
        }
        boolean smooth=stabilizer>0&&draft!=null&&mode!=TOOL_LASSO&&!isShapeMode()&&e.getToolType(index)==MotionEvent.TOOL_TYPE_STYLUS;
        for(int h=0;h<=e.getHistorySize();h++){
            boolean latest=h==e.getHistorySize();
            float x=latest?cursorX:e.getHistoricalX(index,h),y=latest?cursorY:e.getHistoricalY(index,h);
            float p=latest?e.getPressure(index):e.getHistoricalPressure(index,h);
            if(Float.isNaN(x)||Float.isInfinite(x)||Float.isNaN(y)||Float.isInfinite(y))continue;
            if(smooth&&!(latest&&ending)){
                penFilter.filter(latest?e.getEventTime():e.getHistoricalEventTime(h),x,y);
                x=(float)penFilter.x();y=(float)penFilter.y();
            }
            inkPoint(inkX(x),inkY(y),latest&&ending?pressureSamples.release(p):pressureSamples.move(p));
        }
        preview.move(e,index,ending,left(),top(writing.number),pageWidth());
        invalidate();
    }
    private void finishInput(){
        PageState page=writing;
        List<InkPage.Stroke> before=editSnapshot;
        boolean eraser=page!=null&&page.ink.strokes()==before&&(mode==TOOL_ERASER||mode==TOOL_LOCAL_ERASER);
        finishGesture();
        if(eraser&&page.ink.strokes()!=before)host.eraserFinished();
    }
    public void finishGesture(){
        if(disposed)return;
        if(photos.dragging())photos.cancel();
        palmEvents.resetRepeat();
        discardPendingFingerInk();twoFingerTap.reset();navigationActive=false;horizontalHidePending=false;
        if(writing!=null)try{
            if(movingSelection){
                if(!hasInkSelection()){clearInkSelection();host.error("本页批注已更改，请重新操作");}
                else if(Math.abs(selectionX)+Math.abs(selectionY)>1e-6f)
                    publishSelection(writing,selection.changed(PdfObjectSelection.Op.MOVE,selectionX,selectionY,0));
            }else if(erased!=null){
                if(writing.ink.strokes()!=editSnapshot){clearInkSelection();host.error("本页批注已更改，请重新操作");}
                else if(!erased.equals(editSnapshot)){
                    writing.ink.replace(erased);
                    persist(writing);
                }
            }
            else if(mode==TOOL_LASSO){
                if(draft!=null&&draft.size()>=(lassoFree?3:2))selectObjects(writing);
                else notifyHost();
            }
            else if(preview.shape()!=null){writing.ink.add(preview.shape());persist(writing);}
            else if(isShapeMode()&&draft!=null&&draft.size()>=2){writing.ink.add(draftShape());persist(writing);}
            else if(!isShapeMode()&&draft!=null&&draft.size()>0){writing.ink.add(draft.stroke(draftColor,draftWidth));persist(writing);}
        }
        catch(IllegalArgumentException e){host.error("本页批注已达到容量上限");}
        cancelInk();
    }
    private boolean isShapeMode(){return mode>=TOOL_LINE&&mode<=TOOL_ARROW;}
    private InkPage.Stroke draftShape(){
        int kind=mode==TOOL_LINE?InkPage.KIND_LINE:mode==TOOL_RECTANGLE?InkPage.KIND_RECTANGLE:mode==TOOL_ELLIPSE?InkPage.KIND_ELLIPSE:InkPage.KIND_ARROW;
        return InkPage.shape(kind,draftColor,draftWidth,draft.x(0),draft.y(0),draft.x(1),draft.y(1));
    }
    private void cancelInk(){cancelTouchDraft();cursorVisible=false;penRouter.reset();invalidate();}
    private void stopFling(){
        flingVelocity=0;removeCallbacks(flingFrame);cancelZoomAnimation();
        // A new tool or navigation command can interrupt the elastic return.
        if(zoom>ZoomLimits.MAX&&layout!=null){
            float anchorX=(pinchFocusX-left())/pageWidth();
            double anchorY=horizontalPaging?(pinchFocusY-top(selectedPage))/pageWidth():scroll+pinchFocusY/pageWidth();
            applyFocusedZoom((float)ZoomLimits.MAX,pinchFocusX,pinchFocusY,anchorX,anchorY);
        }
    }
    private void cancelZoomAnimation(){
        if(zoomAnimator!=null){android.animation.ValueAnimator running=zoomAnimator;zoomAnimator=null;running.removeAllUpdateListeners();running.removeAllListeners();running.cancel();}
    }
    private void applyFocusedZoom(float scale,float focusX,float focusY,float anchorX,double anchorY){
        zoom=scale;
        panX=focusX-getWidth()/2f+(0.5f-anchorX)*pageWidth();
        if(horizontalPaging)panY=focusY-(getHeight()-(float)layout.height(selectedPage)*pageWidth())/2-(float)anchorY*pageWidth();
        else scroll=anchorY-focusY/pageWidth();
        updateViewport();
    }
    /** Zooms about a point of the view, keeping the content under it in place. */
    private void animateZoom(float target,final float focusX,final float focusY){
        cancelZoomAnimation();if(layout==null||disposed)return;
        final float goal=(float)ZoomLimits.clamp(target);
        final float anchorX=(focusX-left())/pageWidth();
        final double anchorY=horizontalPaging?(focusY-top(selectedPage))/pageWidth():scroll+focusY/pageWidth();
        if(goal==zoom)return;
        cancelDetailRequests();
        android.animation.ValueAnimator animator=android.animation.ValueAnimator.ofFloat(zoom,goal);zoomAnimator=animator;
        animator.setDuration(NoteMotion.enabled(getContext())?220:0);animator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
        animator.addUpdateListener(a->{
            if(zoomAnimator!=a||disposed||layout==null)return;
            applyFocusedZoom((Float)a.getAnimatedValue(),focusX,focusY,anchorX,anchorY);
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){if(zoomAnimator==a){zoomAnimator=null;zoom=goal;updateViewport();}}});
        animator.start();
    }
    private void settleZoom(){if(zoom>ZoomLimits.MAX)animateZoom((float)ZoomLimits.MAX,pinchFocusX,pinchFocusY);}
    private android.widget.EdgeEffect edge(boolean top){
        if(edgeTop==null){edgeTop=new android.widget.EdgeEffect(getContext());edgeBottom=new android.widget.EdgeEffect(getContext());
            int tint=(AppColors.ACCENT&0x00ffffff)|0x66000000;edgeTop.setColor(tint);edgeBottom.setColor(tint);}
        return top?edgeTop:edgeBottom;
    }
    private void releaseEdges(){if(edgeTop==null)return;edgeTop.onRelease();edgeBottom.onRelease();if(!edgeTop.isFinished()||!edgeBottom.isFinished())postInvalidateOnAnimation();}
    private void drawEdges(Canvas c){
        if(edgeTop==null)return;boolean more=false;int w=getWidth(),h=getHeight();
        if(!edgeTop.isFinished()){edgeTop.setSize(w,h);more|=edgeTop.draw(c);}
        if(!edgeBottom.isFinished()){int saved=c.save();c.translate(-w,h);c.rotate(180,w,0);edgeBottom.setSize(w,h);more|=edgeBottom.draw(c);c.restoreToCount(saved);}
        if(more)postInvalidateOnAnimation();
    }
    private void advanceFling(){
        if(disposed||writing!=null||layout==null||horizontalPaging)return;long now=android.os.SystemClock.uptimeMillis();float dt=Math.min(0.04f,(now-lastFrame)/1000f);lastFrame=now;
        double before=scroll;scroll-=flingVelocity*dt/pageWidth();updateViewport();flingVelocity*=Math.exp(-4.8*dt);
        if(Math.abs(flingVelocity)>dp(25)&&Math.abs(scroll-before)>0.000001)postOnAnimation(flingFrame);
        else{
            // Reaching the first or last page at speed: let the edge absorb what is left of the fling.
            if(Math.abs(flingVelocity)>dp(300)&&Math.abs(scroll-before)<=0.000001){edge(flingVelocity>0).onAbsorb((int)Math.min(10000,Math.abs(flingVelocity)));postInvalidateOnAnimation();}
            stopFling();
        }
    }
    private void resetVelocity(){if(velocity!=null){velocity.recycle();velocity=null;}}
    private void addVelocity(MotionEvent e,int action,int index,boolean panOnly){
        if(velocity==null)return;
        float offsetX=e.getRawX()-e.getX(),offsetY=e.getRawY()-e.getY();
        MotionEvent raw;
        if(panOnly){
            // The pointer at index zero can be a resting palm. Track only the navigating fingertip.
            raw=MotionEvent.obtain(gestureDownTime,e.getEventTime(),action,e.getX(index)+offsetX,e.getY(index)+offsetY,0);
        }else{
            raw=MotionEvent.obtain(e);
            raw.offsetLocation(offsetX,offsetY);
        }
        velocity.addMovement(raw);raw.recycle();
    }
    private void discardPendingFingerInk(){for(MotionEvent event:pendingFingerInk)event.recycle();pendingFingerInk.clear();}
    private void reportDeferredScroll(){
        if(!horizontalHidePending)return;horizontalHidePending=false;
        if(!disposed)host.readingScrolled();
    }
    private void flushPendingFingerInk(){
        if(pendingFingerInk.isEmpty())return;MotionEvent first=pendingFingerInk.get(0);
        touchWriting=startInk(first,0);
        if(touchWriting)for(int i=1;i<pendingFingerInk.size();i++)inkEvent(pendingFingerInk.get(i),0,false);
        discardPendingFingerInk();
    }
    private boolean textSelectionTouch(MotionEvent event){
        int action=event.getActionMasked();if(pageText==null)return true;
        if(action==MotionEvent.ACTION_DOWN){stopFling();cancelPageAnimation();float x=(event.getX()-left())/pageWidth(),y=(event.getY()-top(pageText.page))/pageWidth();
            if(pageText.tokens.isEmpty())return true;
            float handle=dp(24);
            boolean pickedHandle=false;
            if(textSelection!=null&&textAnchorGlyph>=0&&textFocusGlyph>=0){
                int first=Math.min(textAnchorGlyph,textFocusGlyph),last=Math.max(textAnchorGlyph,textFocusGlyph);
                float[] start=selectionHandle(first,true),end=selectionHandle(last,false);
                float startDistance=(float)Math.hypot(event.getX()-start[0],event.getY()-start[1]);
                float endDistance=(float)Math.hypot(event.getX()-end[0],event.getY()-end[1]);
                if(startDistance<handle||endDistance<handle){pickedHandle=true;textFocusGlyph=startDistance<=endDistance?first:last;textAnchorGlyph=startDistance<=endDistance?last:first;}
            }
            if(!pickedHandle){
                if(x<0||x>1||y<0||layout==null||y>layout.height(pageText.page))return true;
                textAnchorGlyph=PdfTextGeometry.nearestGlyph(pageText.tokens,x,y);
            }
            textStartX=textEndX=x;textStartY=textEndY=y;textSelectionDragging=true;textDraggingHandle=pickedHandle;
            if(pickedHandle){textHandleDownX=x;textHandleDownY=y;textHandleGlyph=pageText.tokens.get(textFocusGlyph).box;}
            else{ textHandleGlyph=null;textFocusGlyph=textAnchorGlyph;updateTextSelection();}return true;}
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_CANCEL){textSelectionDragging=false;textDraggingHandle=false;textHandleGlyph=null;return true;}
        if(!textSelectionDragging)return true;
        if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){float x=(event.getX()-left())/pageWidth(),y=(event.getY()-top(pageText.page))/pageWidth();
            if(!textDraggingHandle||Math.hypot((x-textStartX)*pageWidth(),(y-textStartY)*pageWidth())>dp(3)){
                if(textDraggingHandle&&textHandleGlyph!=null){float[] adjusted=PdfTextGeometry.dragPoint(x,y,textHandleDownX,textHandleDownY,textHandleGlyph);textEndX=adjusted[0];textEndY=adjusted[1];}
                else {textEndX=x;textEndY=y;}
                updateTextSelection();
            }
            if(action==MotionEvent.ACTION_UP){textSelectionDragging=false;textDraggingHandle=false;textHandleGlyph=null;if(textSelection!=null&&textSelectionListener!=null)textSelectionListener.selected(textSelection);performClick();}return true;}
        return true;
    }
    private void updateTextSelection(){
        if(textAnchorGlyph<0||pageText.tokens.isEmpty()){textSelection=null;invalidate();return;}
        textFocusGlyph=PdfTextGeometry.nearestGlyph(pageText.tokens,textEndX,textEndY);
        int first=Math.min(textAnchorGlyph,textFocusGlyph),last=Math.max(textAnchorGlyph,textFocusGlyph);
        int start=pageText.tokens.get(first).start,end=pageText.tokens.get(last).end;
        textSelection=new TextSelection(pageText.page,pageText.text.substring(start,end),PdfTextGeometry.boxesForRange(pageText.tokens,first,last));invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(layout==null||disposed)return true;int action=e.getActionMasked(),changed=e.getActionIndex();
        if(action==MotionEvent.ACTION_DOWN)undoNotice.dismiss();
        PalmEvents.Owner owner = palmEvents.route(e);
        if(owner==PalmEvents.Owner.IGNORED)return true;
        boolean touchAllowed = owner == PalmEvents.Owner.FINGERS;
        boolean mayRecognize = editObjects && twoFingerUndoEnabled && palmEvents.canTrackTap() && penRouter.activeId < 0
                && !placingText && !picking && !textSelecting && !photos.dragging() && pageAnimator == null;
        if (mayRecognize && palmEvents.trackTap(e, twoFingerTap)) {
            discardPendingFingerInk();cancelInk();stopFling();resetVelocity();navigationActive=false;blockUntilDown=true;
            if(palmEvents.acceptsUndo(twoFingerTap,e.getEventTime(),twoFingerTwice))undo(true);
            return true;
        }
        if(!mayRecognize){twoFingerTap.reset();palmEvents.resetRepeat();}
        if(owner==PalmEvents.Owner.PAN){
            if(photos.dragging())photos.cancel();
            int panAction=palmEvents.panAction();
            if(panAction!=MotionEvent.ACTION_CANCEL){
                if(panAction==MotionEvent.ACTION_DOWN){
                    undoNotice.dismiss();cancelPageAnimation();cancelTouchDraft();lastTapTime=0;
                }
                return fingerGesture(e,panAction,palmEvents.panIndex(),true);
            }
        }
        if (!touchAllowed) {
            pinch.reset();stopFling();resetVelocity();navigationActive=false;horizontalHidePending=false;
            int changedId = e.getPointerId(changed);
            boolean canceledPen = PalmEvents.palmCanceled(e) && InkInput.isPen(e.getToolType(changed))
                    && (penRouter.activeId == changedId || penRouter.activeId < 0);
            if (owner != PalmEvents.Owner.PEN || action == MotionEvent.ACTION_CANCEL || canceledPen) {
                discardPendingFingerInk();cancelInk();cancelPageAnimation();releaseEdges();
                if(photos.dragging())photos.cancel();
                blockUntilDown=true;penNavigation=false;lastTapTime=0;cancelTextDrag();
                textSelectionDragging=false;textDraggingHandle=false;textHandleGlyph=null;
                if(picking){sampleInput.reset();sampleValid=false;}
                if(action==MotionEvent.ACTION_CANCEL)cancelTextPlacement();
                return true;
            }
        }
        if(placingText){
            boolean pen=owner==PalmEvents.Owner.PEN;
            if(!pen&&action==MotionEvent.ACTION_POINTER_DOWN){
                // Two fingers may switch to a pinch. A palm beside a pen may not.
                cancelTextPlacement();twoFingerTap.reset();blockUntilDown=false;
            }else{
                boolean lifted=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP;
                if(lifted&&(!pen||InkInput.isPen(e.getToolType(changed)))){
                    float localX=e.getX(changed),localY=e.getY(changed);
                    int page=horizontalPaging?selectedPage:layout.pageAt(scroll+localY/pageWidth());
                    float x=(localX-left())/pageWidth(),y=(localY-top(page))/pageWidth();
                    if(x>=0&&x<=1&&y>=0&&y<=layout.height(page)&&textBoxListener!=null){
                        placingText=false;selectedPage=page;textBoxListener.placed(page,x,y);
                    }else host.error("请点击页面内放置文字");
                }
                return true;
            }
        }
        if(editObjects&&photoTouch(e,action,changed,owner==PalmEvents.Owner.PEN))return true;
        if(editObjects&&handleTextDrag(e,action))return true;
        if(pageAnimator!=null){
            if(owner==PalmEvents.Owner.PEN&&InkInput.isPen(e.getToolType(changed))
                    &&(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN)){
                // Commit the intended page before taking ink, never drop the first
                // pen stroke just because the last frames of the turn are playing.
                pageAnimator.end();
            }else{twoFingerTap.reset();blockUntilDown=true;return true;}
        }
        if(picking){twoFingerTap.reset();discardPendingFingerInk();return pickingTouch(e);}
        if(textSelecting){twoFingerTap.reset();discardPendingFingerInk();return textSelectionTouch(e);}
        int penIndex=e.findPointerIndex(penRouter.activeId);int route=penRouter.route(action,e.getPointerId(changed),e.getToolType(changed),true,penIndex>=0);
        if(route!=InkInput.TOUCH){
            twoFingerTap.reject();discardPendingFingerInk();navigationActive=false;horizontalHidePending=false;stopFling();resetVelocity();
            if(route==InkInput.BEGIN){cancelPageAnimation();cancelTouchDraft();penNavigation=mode==TOOL_BROWSE;
                downX=lastX=e.getX(changed);downY=lastY=e.getY(changed);axis=0;
                if(!penNavigation)startInk(e,changed);}
            else if(route==InkInput.MOVE){if(penNavigation)panPen(e,penIndex);else inkEvent(e,penIndex,false);}
            else if(route==InkInput.END){
                if(!penNavigation)inkEvent(e,penIndex,true);
                else if(axis==0&&penIndex>=0&&Math.hypot(e.getX(penIndex)-downX,e.getY(penIndex)-downY)<dp(7))
                    tapPhoto(e.getX(penIndex),e.getY(penIndex));
                penNavigation=false;finishInput();blockUntilDown=true;
            }
            else if(route==InkInput.CANCEL){cancelInk();blockUntilDown=true;}return true;
        }
        if(!touchAllowed)return true;
        return fingerGesture(e,action,0,false);
    }
    private boolean fingerGesture(MotionEvent e,int action,int index,boolean panOnly){
        float localX=e.getX(index),localY=e.getY(index);
        float rawX=localX+(e.getRawX()-e.getX()),rawY=localY+(e.getRawY()-e.getY());
        if(action==MotionEvent.ACTION_DOWN){
            pinch.reset();
            discardPendingFingerInk();blockUntilDown=false;multi=false;axis=0;scrollReported=false;horizontalHidePending=false;scrolledPixels=0;navigationActive=true;
            stopFling();resetVelocity();velocity=VelocityTracker.obtain();gestureDownTime=e.getEventTime();addVelocity(e,action,index,panOnly);
            downX=lastX=rawX;downY=lastY=rawY;gestureViewY=rawY-localY;downPage=selectedPage;initialPan=panX;initialMaxPan=maxPan();
            if(!panOnly&&!penOnly&&mode!=0){
                if(twoFingerUndoEnabled&&twoFingerTap.firstPending())pendingFingerInk.add(MotionEvent.obtain(e));
                else touchWriting=startInk(e,0);
            }return true;
        }
        if(blockUntilDown){if(action==MotionEvent.ACTION_UP){navigationActive=false;reportDeferredScroll();}else if(action==MotionEvent.ACTION_CANCEL)horizontalHidePending=false;return true;}
        if(action==MotionEvent.ACTION_POINTER_DOWN){
            discardPendingFingerInk();cancelPageAnimation();cancelDetailRequests();cancelInk();multi=true;resetVelocity();releaseEdges();cancelZoomAnimation();zoomRaw=zoom;lastTapTime=0;
            float ox=e.getRawX()-e.getX(),oy=e.getRawY()-e.getY();
            pinch.begin(e.getPointerId(0),e.getPointerId(1),e.getX(0)+ox,e.getY(0)+oy,e.getX(1)+ox,e.getY(1)+oy);return true;
        }
        if(action==MotionEvent.ACTION_POINTER_UP){pinch.reset();blockUntilDown=true;navigationActive=false;settleZoom();return true;}
        if(!panOnly&&e.getPointerCount()>=2&&action==MotionEvent.ACTION_MOVE){
            // Do not make tiny zoom/position changes while this can still be an undo tap.
            float ox=e.getRawX()-e.getX(),oy=e.getRawY()-e.getY();
            if(!pinch.move(e.getPointerId(0),e.getPointerId(1),e.getX(0)+ox,e.getY(0)+oy,e.getX(1)+ox,e.getY(1)+oy,twoFingerTap.pairPending()))return true;
            float fx=pinch.x,fy=pinch.y;
            double anchorY=horizontalPaging?(pinch.oldY-oy-top(selectedPage))/pageWidth():scroll+(pinch.oldY-oy)/pageWidth();float anchorX=(pinch.oldX-ox-left())/pageWidth();
            zoomRaw=Math.max((float)ZoomLimits.MIN,Math.min(60f,zoomRaw*pinch.scale));pinchFocusX=fx-ox;pinchFocusY=fy-oy;
            gestureViewY=oy;applyFocusedZoom(ZoomLimits.pdfPinchScale(zoomRaw),pinchFocusX,pinchFocusY,anchorX,anchorY);return true;
        }
        addVelocity(e,action,index,panOnly);
        if(action==MotionEvent.ACTION_MOVE){
            if(!pendingFingerInk.isEmpty()){
                pendingFingerInk.add(MotionEvent.obtain(e));
                if(twoFingerTap.firstPending())return true;
                flushPendingFingerInk();if(touchWriting)return true;
            }
            if(touchWriting){inkEvent(e,0,false);return true;}
            float deltaX=rawX-lastX,deltaY=rawY-lastY,totalX=rawX-downX,totalY=rawY-downY;
            if(axis==0&&Math.hypot(totalX,totalY)>dp(7))axis=Math.abs(totalX)>Math.abs(totalY)*1.2?1:2;
            if(axis!=0){
                double before=scroll;float beforePanY=panY;
                if(horizontalPaging){
                    int direction=ReaderNavigation.horizontalPage(totalX,totalY,dp(7),initialPan,initialMaxPan);
                    if(axis==1&&direction!=0){
                        int target=HorizontalPaging.target(downPage,count,totalX,totalY,dp(7),initialPan,initialMaxPan);
                        slideTarget=target==selectedPage?-1:target;slideOffset=Math.max(-getWidth(),Math.min(getWidth(),totalX))*(target==selectedPage?0.22f:1);
                        requestPage();invalidate();
                    }else{panX+=deltaX;panY+=deltaY;updateViewport();}
                }else{if(zoom>1.001f)panX+=deltaX;boolean vertical=axis==2||zoom>1.001f;if(vertical)scroll-=deltaY/pageWidth();updateViewport();
                    // Dragging past the first or last page: the edge gives instead of stopping dead.
                    float unused=vertical?-deltaY-(float)((scroll-before)*pageWidth()):0;
                    if(axis==2&&Math.abs(unused)>.5f&&getHeight()>0){float across=Math.max(0,Math.min(1,localX/Math.max(1,getWidth())));
                        if(unused<0)edge(true).onPull(-unused/getHeight(),across);else edge(false).onPull(unused/getHeight(),1-across);postInvalidateOnAnimation();}}
                if(axis==2&&e.getToolType(index)==MotionEvent.TOOL_TYPE_FINGER&&!scrollReported){
                    scrolledPixels+=horizontalPaging?Math.abs(panY-beforePanY):Math.abs((float)(scroll-before)*pageWidth());
                    if(scrolledPixels>=dp(24)){
                        scrollReported=true;
                        // Single-page fitting depends on the available height; resizing during
                        // a zoomed drag would change the page scale under the fingers.
                        horizontalHidePending=true;
                    }
                }
            }
            lastX=rawX;lastY=rawY;gestureViewY=rawY-localY;return true;
        }
        if(action==MotionEvent.ACTION_UP){
            navigationActive=false;flushPendingFingerInk();releaseEdges();
            if(touchWriting){inkEvent(e,0,true);finishInput();resetVelocity();return true;}
            float x=rawX-downX,y=rawY-downY;
            if(!panOnly&&axis==0&&!multi&&Math.hypot(x,y)<dp(7)&&tapPhoto(localX,localY)){
                resetVelocity();performClick();return true;
            }
            // Double tap with a finger: zoom in on the tapped spot, or back to fit.
            if(!panOnly&&axis==0&&!multi&&e.getToolType(0)==MotionEvent.TOOL_TYPE_FINGER&&e.getEventTime()-gestureDownTime<250&&Math.hypot(x,y)<dp(12)){
                if(e.getEventTime()-lastTapTime<320&&Math.hypot(e.getX()-lastTapX,e.getY()-lastTapY)<dp(40)){lastTapTime=0;animateZoom(Math.abs(zoom-1)<.08f?2f:1f,e.getX(),e.getY());}
                else{lastTapTime=e.getEventTime();lastTapX=e.getX();lastTapY=e.getY();}
            }else lastTapTime=0;
            if(horizontalPaging&&axis==1&&!multi&&slideOffset!=0){
                float threshold=Math.min(dp(64),getWidth()*0.18f);
                if(velocity!=null){velocity.computeCurrentVelocity(1000,dp(5000));float vx=velocity.getXVelocity();if(Math.abs(vx)>dp(650)&&vx*x>0)threshold=dp(20);}
                int target=HorizontalPaging.target(downPage,count,x,y,threshold,initialPan,initialMaxPan);
                // Pulling past the first or last page springs back; a tick says there is nothing further.
                if(target==downPage&&Math.abs(x)>threshold&&(downPage==0&&x>0||downPage==count-1&&x<0))performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                animatePage(target);
            }
            else if(!horizontalPaging&&axis==2&&velocity!=null&&!multi){velocity.computeCurrentVelocity(1000,dp(5000));flingVelocity=velocity.getYVelocity();if(Math.abs(flingVelocity)>dp(100)){lastFrame=android.os.SystemClock.uptimeMillis();postOnAnimation(flingFrame);}}
            resetVelocity();if(!panOnly)performClick();reportDeferredScroll();return true;
        }return true;
    }
    // Keep the active pen router while discarding any interrupted finger preview.
    private void panPen(MotionEvent event,int index){
        if(index<0)return;float x=event.getX(index),y=event.getY(index);
        if(axis==0&&Math.hypot(x-downX,y-downY)>dp(7)){axis=2;lastX=x;lastY=y;}
        if(axis!=0){if(horizontalPaging){panX+=x-lastX;panY+=y-lastY;}else{if(zoom>1.001f)panX+=x-lastX;scroll-=(y-lastY)/pageWidth();}updateViewport();}
        lastX=x;lastY=y;
    }
    @Override public android.view.PointerIcon onResolvePointerIcon(MotionEvent event,int index){
        if(android.os.Build.VERSION.SDK_INT<24)return null;
        if(!nibEnabled&&InkInput.isPen(event.getToolType(index)))
            return android.view.PointerIcon.getSystemIcon(getContext(),android.view.PointerIcon.TYPE_NULL);
        return super.onResolvePointerIcon(event,index);
    }
    @Override public boolean onHoverEvent(MotionEvent event){
        boolean stylus=InkInput.isPen(event.getToolType(0));
        boolean rubber=mode==TOOL_LOCAL_ERASER||mode==TOOL_ERASER||penEraser(event,0);
        boolean preview=stylus&&layout!=null&&!disposed&&!picking&&mode!=TOOL_BROWSE&&mode!=TOOL_LASSO
            &&nibEnabled&&event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT;
        if(preview&&writing==null){cursorX=event.getX();cursorY=event.getY();hoverRubber=rubber;}
        if(preview||hoverTip){hoverTip=preview;invalidate();}
        if(InkInput.isPen(event.getToolType(0)) && palmEvents.hover(event)){stopFling();pinch.reset();
            if(penRouter.activeId<0){discardPendingFingerInk();cancelTouchDraft();cancelPageAnimation();blockUntilDown=true;navigationActive=false;horizontalHidePending=false;}}
        return super.onHoverEvent(event);
    }
    private void cancelTouchDraft(){discardPendingFingerInk();preview.reset();writing=null;draft=null;erased=null;localEraseDraft=null;wholeErasing=false;editSnapshot=null;movingSelection=false;selectionX=selectionY=0;touchWriting=false;}
    @Override public boolean performClick(){super.performClick();return true;}
    public void pause(){cancelTextDrag();undoNotice.dismiss();finishGesture();palmEvents.reset();stopFling();cancelPageAnimation();cancelColorPick();}
    public void dispose(){
        if(disposed)return;
        pause();disposed=true;photos.trim();photos.history.setWriter(null);cancelDetailRequests();renderWorker.shutdownNow();
        resetVelocity();cache.clear();clearDetailCache();strokeCache.clear();
        worker.execute(this::releasePreviews);
    }
}
