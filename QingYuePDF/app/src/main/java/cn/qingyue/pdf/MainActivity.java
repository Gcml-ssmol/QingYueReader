package cn.qingyue.pdf;

import android.app.*;
import android.os.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;

import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends ThemedActivity {
    private int BG,INK,MUTED,ACCENT;
    private static final int PICK=10,CREATE_BACKUP=11,OPEN_BACKUP=12,EXPORT_PDF=13,EXPORT_PNG=14,PICK_PDF_TEXT=15,OPEN_SETTINGS=16;
    private int pendingSettingsAction;
    private boolean settingsHostResumed;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final ConcurrentHashMap<String,PendingImportOffer> pendingImportOffers=new ConcurrentHashMap<>();
    private static final Set<String> deletingIds=ConcurrentHashMap.newKeySet();
    private final ArrayList<LibraryItem> docs=new ArrayList<>();
    private final ArrayList<LibraryFolder> libraryFolders=new ArrayList<>();
    private final ArrayList<LibraryItem> visibleDocs=new ArrayList<>();
    private final LinkedHashSet<String> selectedIds=new LinkedHashSet<>();
    private LinearLayout root, batchBar;
    private ListView list;
    private LibraryListAdapter libraryAdapter;
    private LinearLayout folderHost;
    private LinearLayout folderRows;
    private LibrarySidebar folderNavigation;
    private String folderStamp="";
    private LinearLayout libraryRoot,libraryHero,libraryChipRow,libraryListHeading;
    private View libraryHeaderContent;
    private EditText librarySearch;
    private boolean renderedTrash,suppressFilterWatch;
    private String renderedWarning="",renderedFolder="";
    private LibraryThumbnailLoader thumbnails;
    private TextView counter, pageLabel, readerStatus;
    private IconButton prev, next;
    private final ArrayList<IconButton> inkButtons=new ArrayList<>();
    private IconButton undoButton,redoButton,stylusButton;
    private IconButton colorButton;
    private View readerHeader;
    // The reader chrome floats above a reading area whose size never depends on the title bar.
    private LinearLayout readerChrome,readerStrips,readerBody;
    private View readerChromeSpacer;
    private IconButton headerToggle;
    private boolean headerCollapsed,twoFingerUndo=true,twoFingerUndoTwice,horizontalPaging;
    private PdfSearchDialog searchDialog;
    private ReaderActions readerActions;
    private DocumentEditLease editLease;
    private IconButton pdfSidebarToggle;
    private AdaptiveToolbar pdfEditStrip;
    private PdfSelectionTools pdfSelection;
    private IconButton pdfEditToggle;
    private boolean pdfToolsExpanded;
    private boolean pdfOpening;
    private PdfInsertJob inserting;
    private static final ConcurrentHashMap<String,PdfInsertJob> INSERTIONS=new ConcurrentHashMap<>();
    private static final class PdfInsertJob {
        final String documentId;final int oldPage;final PdfPagePlan plan;
        volatile boolean finished;volatile PdfPageInsertion.Result result;volatile Throwable failure;
        volatile java.lang.ref.WeakReference<MainActivity> owner=new java.lang.ref.WeakReference<>(null);
        PdfInsertJob(String id,int page,PdfPagePlan plan){documentId=id;oldPage=page;this.plan=plan;}
    }
    private PdfPageSidebar pdfPageSidebar;
    private LinearLayout pdfReadingBody;
    private boolean pdfPagesExpanded;
    private Dialog exportProgress;
    private String exportDocumentId,pdfTextDocumentId,pickerFingerprint;
    private Bundle pendingPdfText;
    private int exportFrom,exportTo;
    private boolean exportSigned;
    private Uri pendingPickerDestination;
    private int pendingPickerKind;
    private Dialog documentDialog,readerDialog;
    private DocumentDialogs.TaskDialog importDialog;
    private String readerQuery="";
    private PopupWindow toolPopup;
    private int inkMode=0,lastPenMode=1,inkColor=ToolPreferences.BLACK;
    private float inkWidth=0.006f;
    private float markerWidth=0.03f,ballpointWidth=0.006f,pencilWidth=0.008f,eraserSize=28f,localEraserSize=28f;
    private final float[] shapeWidths=new float[10];
    private final ArrayList<Integer> recentColors=new ArrayList<>();
    private boolean stylusOnly=true;
    private SharedPreferences gesturePreferences;
    private PdfReaderView pdfView;
    private LibraryItem current;
    private int requestedPage, generation,visibleFolderCount;
    private boolean dead,initialized,librarySaveAllowed=true,batchMode,trashMode,reloadLibraryOnResume;
    private String filter="";
    private String selectedFolder="",selectedTag="",lastOpenedNoteId="",libraryWarning="",libraryRevision="";
    private String libraryAnchorId="",libraryAnchorScope="",renderedLibraryScope="";
    private int libraryAnchorPosition,libraryAnchorTop;
    private PdfReaderView.ViewportSnapshot pendingReaderViewport;
    private String pendingReaderViewportId="";
    private final Handler pageSaveHandler=new Handler(Looper.getMainLooper());
    private boolean pageSavePending;
    private final Runnable pendingPageSave=()->{if(current!=null&&!dead&&pageSavePending&&inserting==null)persistPageAsync();};
    private int pageSaveSequence;
    private static final String PDF_VIEWPORT_KEY="pdfViewport.";
    private String pendingImportOfferId="";
    private Bundle pendingStartupState;
    private boolean favoritesOnly;
    private LibraryQuery.Sort librarySort=LibraryQuery.Sort.MODIFIED;
    private ImportSession importSession;
    private final ImportSession.Listener importListener=this::importChanged;
    private DocumentDialogs.TaskDialog backupDialog;
    private BackupCoordinator.Session backupSession;
    private static final int EXPORT_SAFETY=17;
    private BackupManager.SafetyCopy pendingSafety;
    private final BackupCoordinator.Listener backupListener=this::backupChanged;
    private static final class PendingImportOffer {
        final Uri uri;final String text,name;final boolean convertible;
        PendingImportOffer(Uri uri,String text,String name,boolean convertible){this.uri=uri;this.text=text;this.name=name;this.convertible=convertible;}
    }

    private static final int STUDY_IMAGE=741,PDF_IMAGE=742;
    private Bundle pdfImageTarget;
    private IconButton pdfImageButton,pdfImageSelect,pdfImageTrash;
    private View pdfBrowseStrip,pdfImageStrip;
    private StudyWorkspace study;
    private Bundle pendingStudy;
    private StudyWorkspace.Session retainedStudy;
    private String studyImageNote,studyImagePage;
    private Uri studyImageUri;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        retainedStudy=(StudyWorkspace.Session)getLastNonConfigurationInstance();
        if(state!=null){
            pdfImageTarget=state.getBundle("pdfImageTarget");
            pendingStudy=state.getBundle("study");
            studyImageNote=state.getString("studyImageNote");studyImagePage=state.getString("studyImagePage");
            studyImageUri=state.getParcelable("studyImageUri");
        }
        CrashDiagnostics.markStage("启动");
        pendingStartupState=state;
        if(state!=null)pendingSettingsAction=state.getInt("settingsAction",0);
        if(state!=null&&state.containsKey("safetyName"))pendingSafety=new BackupManager.SafetyCopy(
                state.getString("safetyName"),state.getLong("safetyBytes"),state.getLong("safetyModified"));
        if(state!=null){pendingPickerDestination=state.getParcelable("pendingPickerDestination");pendingPickerKind=state.getInt("pendingPickerKind");}
        BG=AppColors.BACKGROUND;INK=AppColors.INK;MUTED=AppColors.MUTED;ACCENT=AppColors.ACCENT_DARK;
        thumbnails=new LibraryThumbnailLoader(this);
        gesturePreferences=GesturePreferences.open(this);
        readGesturePreferences();
        horizontalPaging=getPreferences(0).getBoolean("horizontalPaging",false);
        inkColor=ToolPreferences.color(getPreferences(0),"pen","inkColor",ToolPreferences.BLACK);
        inkWidth=ToolSize.clamp(1,getPreferences(0).getFloat("penSize",0.006f));
        markerWidth=ToolSize.clamp(2,getPreferences(0).getFloat("markerSize",0.03f));
        ballpointWidth=ToolSize.clamp(1,getPreferences(0).getFloat("ballpointSize",0.006f));
        pencilWidth=ToolSize.clamp(1,getPreferences(0).getFloat("pencilSize",0.008f));
        eraserSize=ToolSize.clamp(3,getPreferences(0).getFloat("eraserSize",28f));
        localEraserSize=ToolSize.clamp(3,getPreferences(0).getFloat("localEraserSize",28f));
        for(int mode=6;mode<=9;mode++)shapeWidths[mode]=ToolSize.clamp(1,getPreferences(0).getFloat(ToolPreferences.pdfSizeKey(mode),0.006f));
        try{JSONArray history=new JSONArray(getPreferences(0).getString("recentColors","[]"));for(int i=0;i<Math.min(6,history.length());i++)recentColors.add(history.getInt(i)|0xff000000);}catch(JSONException ignored){}
        setupRoot();TextView starting=text("正在检查资料库…",15,INK);starting.setGravity(Gravity.CENTER);root.addView(starting,new LinearLayout.LayoutParams(-1,0,1));
        final Context app=getApplicationContext();
        worker.execute(()->{String notice="";try{PdfPageInsertion.awaitRecovery(app);}catch(IOException recoveryFailure){notice="页面调整恢复未完成："+safeMessage(recoveryFailure);}ImportCoordinator.cleanupStale(app);try{TrashManager.RecoveryResult recovered=TrashManager.recoverPending(app);if(recovered.rolledBack>0)notice="已恢复 "+recovered.rolledBack+" 个未完成的删除事务";if(recovered.retained>0)notice="有 "+recovered.retained+" 个删除事务需要手动检查，原文件已保留";}catch(IOException recoveryFailure){notice="删除事务自动恢复未完成，暂存文件已保留";}final String message=notice;final LibraryStore.State ready=LibraryStore.loadFresh(app);runOnUiThread(()->{if(!dead){applyLibraryState(ready);finishStartup(state,message);}});});
    }
    private void finishStartup(Bundle state,String deleteRecoveryNotice){
        initialized=true;
        pendingStartupState=null;
        if(state!=null){libraryAnchorId=state.getString("libraryAnchorId","");libraryAnchorScope=state.getString("libraryAnchorScope","");libraryAnchorPosition=state.getInt("libraryAnchorPosition",0);libraryAnchorTop=state.getInt("libraryAnchorTop",0);
            lastPenMode=state.getInt("lastPenMode",1);pendingReaderViewportId=state.getString("readerViewportId","");if(!pendingReaderViewportId.isEmpty())pendingReaderViewport=new PdfReaderView.ViewportSnapshot(state.getInt("readerViewportPage",0),state.getFloat("readerViewportZoom",1),state.getFloat("readerViewportX",.5f),state.getFloat("readerViewportY",.5f),state.getBoolean("readerViewportHorizontal",false));}
        showLibrary(false,true);if(!deleteRecoveryNotice.isEmpty())toast(deleteRecoveryNotice);boolean internalJump=handleInternalJump(getIntent());
        if(state!=null&&!internalJump) {
            filter=state.getString("libraryFilter","");selectedFolder=state.getString("libraryFolder","");selectedTag=state.getString("libraryTag","");
            if(!selectedFolder.isEmpty()&&!LibrarySidebar.UNFILED.equals(selectedFolder)&&libraryFolder(selectedFolder)==null){
                String oldName=selectedFolder;selectedFolder="";
                for(LibraryFolder folder:libraryFolders)if(folder.parentId.isEmpty()&&folder.name.equals(oldName)){selectedFolder=folder.id;break;}
            }
            favoritesOnly=state.getBoolean("libraryFavorites",false);trashMode=state.getBoolean("libraryTrash",false);batchMode=state.getBoolean("libraryBatch",false);
            try{librarySort=LibraryQuery.Sort.valueOf(state.getString("librarySort",LibraryQuery.Sort.MODIFIED.name()));}catch(Exception ignored){}
            ArrayList<String> selected=state.getStringArrayList("librarySelection");if(selected!=null)selectedIds.addAll(selected);
            String id=state.getString("doc");
            for(LibraryItem d:docs) if(d.id.equals(id)&&!d.isTrashed()) { open(d); break; }
            if(current!=null){setHeaderCollapsed(state.getBoolean("headerCollapsed",false));readerQuery=state.getString("readerQuery","");}
            pickerFingerprint=state.getString("pickerFingerprint");
            pendingPdfText=state.getBundle("textDraft");pdfTextDocumentId=state.getString("pdfTextDocumentId");exportDocumentId=state.getString("exportDocumentId");exportFrom=state.getInt("exportFrom");exportTo=state.getInt("exportTo");exportSigned=state.getBoolean("exportSigned");
            String importId=state.getString("importSession");if(importId!=null)attachImport(ImportCoordinator.find(importId));
            pendingImportOfferId=state.getString("pendingImportOffer","");
            if(current==null)showLibrary();
            if(importSession==null&&!pendingImportOfferId.isEmpty())showPendingImportOffer();
        } else if(!internalJump) {
            resumeNewestImport();if(!openSourceIntent(getIntent()))handleIncomingIntent(getIntent());
        }
        String backupId=state==null?null:state.getString("backupSession");
        BackupCoordinator.Session retained=BackupCoordinator.find(backupId);
        if(retained==null)retained=BackupCoordinator.latest();
        attachBackup(retained);
        if(state!=null&&!internalJump)openSourceIntent(getIntent());
        drainPickerResult();
        dispatchSettingsAction();
        root.postDelayed(this::promptNewFaultReport, 1200);
        root.postDelayed(this::promptNewFaultReport, 4000);
    }
    private int dp(float n) {return NoteDialogs.dp(this,n);}
    private GradientDrawable shape(int color,int radius) {
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));
        if(!AppColors.isClassic()&&radius>0&&color==AppColors.SURFACE)g.setStroke(dp(1),AppColors.BORDER);
        return g;
    }
    private TextView text(String s,int sp,int color) {
        return NoteDialogs.label(this,s,sp,color);
    }
    private Button button(String s, boolean primary) {
        Button b=new Button(this);b.setText(s);b.setTextSize(14);b.setAllCaps(false);
        b.setTextColor(primary?AppColors.ON_ACCENT:ACCENT);b.setBackground(shape(primary?AppColors.ACCENT:AppColors.isClassic()?AppColors.SOFT:AppColors.SURFACE,14));
        b.setMinHeight(dp(48));b.setMinimumHeight(dp(48)); b.setPadding(dp(16),0,dp(16),0);return b;
    }
    private void animateScreenChrome() {
        View screen = root;
        screen.post(() -> { if (root == screen) NoteMotion.enter(screen); });
    }
    private LinearLayout column() {return NoteDialogs.column(this);}
    private LinearLayout row() {return NoteDialogs.row(this);}
    private void space(LinearLayout l,int height) {View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(height)));}
    private void setupRoot() {
        root=column();root.setBackground(current==null?new WarmBackdrop(false):shape(AppColors.SURFACE,0));
        root.setFocusableInTouchMode(true);
        final int side=current==null?dp(20):0;final int vertical=current==null?dp(12):0;
        root.setPadding(side,vertical,side,0);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(side+i.getSystemWindowInsetLeft(),vertical+i.getSystemWindowInsetTop(),
                    side+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i.consumeSystemWindowInsets();
        });
        setContentView(root);root.requestApplyInsets();
    }
    private void showLibrary() { showLibrary(false); }
    private void showLibrary(boolean afterDelete) {showLibrary(afterDelete,false);}
    private void showLibrary(boolean afterDelete,boolean startup) {
        if(inserting!=null&&!inserting.finished){toast("正在插入页面，请稍候");return;}
        if(study!=null&&!study.flush())return;
        if(!startup){
            if(retainedStudy!=null){retainedStudy.release();retainedStudy=null;}
            pendingStudy=null;
        }
        // Already on the library: filters, sorting and folders update in place instead of rebuilding the screen.
        if(libraryShowing()){refreshLibraryInPlace(afterDelete);return;}
        CrashDiagnostics.markStage(afterDelete?"删除刷新":"资料库");
        if(libraryAdapter!=null){libraryAdapter.dispose();libraryAdapter=null;}
        flushPageSave();LibraryItem closingDocument=current;
        View focused=getCurrentFocus();if(focused!=null)focused.clearFocus();
        captureLibraryAnchor();generation++;releaseView();pdfOpening=false;current=null;setupRoot();
        if(closingDocument!=null)scheduleModifiedRefresh(closingDocument);
        boolean wideLibrary=useLibrarySidebar();
        LinearLayout content=column();content.setPadding(0,dp(6),0,dp(12));
        boolean stackedHeader=getResources().getConfiguration().screenWidthDp-(wideLibrary?278:0)<360||getResources().getConfiguration().fontScale>1.3f;
        LinearLayout header=stackedHeader?column():row();LinearLayout titles=column();LinearLayout brand=row();
        TextView name=text("晴阅",AppColors.isClassic()?31:24,INK);name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);brand.addView(name);
        if(AppColors.isClassic()){TextView pdfTag=text("阅读 · 笔记",12,ACCENT);pdfTag.setTypeface(null,1);pdfTag.setPadding(dp(9),dp(4),dp(9),dp(4));pdfTag.setBackground(shape(AppColors.SOFT,8));LinearLayout.LayoutParams tag=new LinearLayout.LayoutParams(-2,-2);tag.leftMargin=dp(10);brand.addView(pdfTag,tag);}
        titles.addView(brand);if(AppColors.isClassic()&&!wideLibrary){space(titles,4);titles.addView(text("文档与笔记",13,MUTED));}header.addView(titles,stackedHeader?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        if(!AppColors.isClassic()&&!trashMode){LinearLayout actions=libraryHeaderActions();LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-2,-2);if(stackedHeader)ap.topMargin=dp(8);header.addView(actions,ap);}
        else{TextView local=text("本地 · 离线",11,ACCENT);local.setPadding(dp(13),dp(8),dp(13),dp(8));local.setBackground(shape(AppColors.SOFT,18));LinearLayout.LayoutParams localParams=new LinearLayout.LayoutParams(-2,-2);if(stackedHeader)localParams.topMargin=dp(10);header.addView(local,localParams);}
        content.addView(header);space(content,wideLibrary?8:trashMode?10:12);
        if(!libraryWarning.isEmpty()){
            LinearLayout warning=row();warning.setPadding(dp(13),dp(10),dp(9),dp(10));warning.setBackground(shape(0xffffeadf,14));TextView message=text(libraryWarning,12,0xff9b463c);message.setMaxLines(3);warning.addView(message,new LinearLayout.LayoutParams(0,-2,1));
            Button repair=button("扫描修复",false);repair.setMinHeight(dp(40));repair.setMinimumHeight(dp(40));repair.setOnClickListener(v->rebuildLibrary());warning.addView(repair,new LinearLayout.LayoutParams(-2,-2));content.addView(warning);space(content,12);
        }
        libraryHero=column();content.addView(libraryHero);rebuildLibraryHero();
        if(!trashMode&&AppColors.isClassic()){LinearLayout createRow=row();Button note=button("＋ 新建笔记",true);note.setOnClickListener(v->createNote());createRow.addView(note,new LinearLayout.LayoutParams(0,-2,1));
            Button add=button("导入",false);add.setBackground(shape(AppColors.SURFACE,15));add.setOnClickListener(v->pick());LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(0,-2,1);ap.leftMargin=dp(8);createRow.addView(add,ap);
            content.addView(createRow);space(content,11);}
        folderRows=column();
        LinearLayout searchBox=row();searchBox.setPadding(dp(9),0,dp(14),0);searchBox.setBackground(shape(AppColors.SURFACE,17));IconButton searchIcon=new IconButton(this,"search","搜索文档");searchIcon.setClickable(false);searchIcon.setFocusable(false);searchBox.addView(searchIcon,new LinearLayout.LayoutParams(dp(38),dp(46)));
        EditText search=new EditText(this);librarySearch=search;search.setSingleLine(true);search.setTextSize(14);search.setTextColor(INK);search.setHint(trashMode?"搜索最近删除":"搜索名称、文件夹或标签");search.setHintTextColor(MUTED);search.setBackgroundColor(Color.TRANSPARENT);search.setPadding(dp(3),0,0,0);search.setText(filter);search.setSelection(search.length());searchBox.addView(search,new LinearLayout.LayoutParams(0,dp(50),1));content.addView(searchBox);space(content,10);
        if(!trashMode){Button exportCenter=button("导出中心  ·  查看 EPUB 任务",false);exportCenter.setTextSize(13);
            exportCenter.setOnClickListener(v->startActivity(new Intent(this,ExportCenterActivity.class)));
            content.addView(exportCenter);space(content,10);}
        if(!trashMode){HorizontalScrollView chips=new HorizontalScrollView(this);chips.setHorizontalScrollBarEnabled(false);libraryChipRow=row();libraryChipRow.setPadding(0,0,dp(8),0);rebuildLibraryChips();chips.addView(libraryChipRow);content.addView(chips);space(content,9);}else libraryChipRow=null;
        libraryListHeading=row();rebuildListHeading();content.addView(libraryListHeading);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){if(suppressFilterWatch)return;filter=s.toString();populate();}public void afterTextChanged(Editable e){}});
        batchBar=row();batchBar.setPadding(dp(10),dp(6),dp(8),dp(6));batchBar.setBackground(shape(AppColors.SOFT,14));Button batchAction=button("整理所选",true);batchAction.setOnClickListener(v->showBatchActions());batchBar.addView(batchAction,new LinearLayout.LayoutParams(0,-2,1));Button selectAll=button("全选当前",false);selectAll.setOnClickListener(v->{for(LibraryItem item:visibleDocs)selectedIds.add(item.id);populate();});LinearLayout.LayoutParams sap=new LinearLayout.LayoutParams(-2,-2);sap.leftMargin=dp(8);batchBar.addView(selectAll,sap);content.addView(batchBar);space(content,7);
        content.addView(folderRows);space(content,6);
        list=new ListView(this);list.setDivider(null);list.setDividerHeight(dp(10));list.setSelector(new ColorDrawable(Color.TRANSPARENT));list.setClipToPadding(false);list.setPadding(0,0,0,dp(24));list.addHeaderView(content,null,false);libraryAdapter=new LibraryListAdapter(list,trashMode);list.setAdapter(libraryAdapter);
        folderNavigation=new LibrarySidebar(this,wideLibrary,(folder,trash)->{selectedFolder=folder;filter="";trashMode=trash;if(trash){favoritesOnly=false;selectedTag="";}batchMode=false;selectedIds.clear();showLibrary();});
        folderHost=column();folderStamp="";View folders=folderHost;
        if(wideLibrary){LinearLayout body=row();body.setGravity(Gravity.TOP);LinearLayout.LayoutParams side=new LinearLayout.LayoutParams(dp(220),-1);side.rightMargin=dp(18);body.addView(folders,side);body.addView(list,new LinearLayout.LayoutParams(0,-1,1));root.addView(body,new LinearLayout.LayoutParams(-1,0,1));}
        else{folders.setMinimumHeight(dp(48));root.addView(folders,new LinearLayout.LayoutParams(-1,-2));root.addView(list,new LinearLayout.LayoutParams(-1,0,1));}
        if(AppColors.isClassic()){
        LinearLayout settingsDock=row();
        settingsDock.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        settingsDock.setPadding(0,dp(5),0,dp(5));
        IconButton settings=icon("gear","设置",v->showLibraryTools());
        settings.setBackground(shape(AppColors.SURFACE,18));
        settings.setElevation(dp(3));
        settingsDock.addView(settings,new LinearLayout.LayoutParams(dp(54),dp(54)));
        root.addView(settingsDock,new LinearLayout.LayoutParams(-1,dp(64)));
        }else root.addView(libraryDock(),new LinearLayout.LayoutParams(-1,-2));
        populate();restoreLibraryAnchor();renderedLibraryScope=libraryScope();root.requestFocus();attachImport(importSession);animateScreenChrome();
        libraryRoot=root;libraryHeaderContent=content;renderedTrash=trashMode;renderedWarning=libraryWarning;renderedFolder=selectedFolder;
    }
    private boolean libraryShowing(){
        return current==null&&pdfView==null&&!pdfOpening&&libraryRoot!=null&&libraryRoot==root&&list!=null&&libraryAdapter!=null
                &&renderedTrash==trashMode&&renderedWarning.equals(libraryWarning);
    }
    private void refreshLibraryInPlace(boolean afterDelete){
        CrashDiagnostics.markStage(afterDelete?"删除刷新":"资料库");
        String before=renderedLibraryScope;boolean folderChanged=!renderedFolder.equals(selectedFolder);
        boolean scopeChanged=!before.equals(libraryScope());
        if(scopeChanged)captureLibraryAnchor(before);
        generation++;
        rebuildLibraryHero();rebuildLibraryChips();rebuildListHeading();
        if(librarySearch!=null&&!librarySearch.getText().toString().equals(filter)){
            suppressFilterWatch=true;try{librarySearch.setText(filter);librarySearch.setSelection(librarySearch.length());}finally{suppressFilterWatch=false;}
        }
        populate();
        renderedLibraryScope=libraryScope();renderedFolder=selectedFolder;
        if(scopeChanged){
            if(renderedLibraryScope.equals(libraryAnchorScope))restoreLibraryAnchor();
            else if(list.getFirstVisiblePosition()>0)list.setSelectionFromTop(0,0);
        }
        if(folderChanged)animateLibraryList();
        attachImport(importSession);
    }
    /** Folder navigation moves only the folder cards and document rows; the rest of the screen stays put. */
    private void animateLibraryList(){
        if(list==null||!NoteMotion.enabled(this))return;
        final ListView target=list;final View header=libraryHeaderContent;
        if(folderRows!=null)NoteMotion.enter(folderRows);
        target.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                target.getViewTreeObserver().removeOnPreDrawListener(this);
                if(list==target)for(int i=0;i<target.getChildCount();i++){View child=target.getChildAt(i);if(child!=header)NoteMotion.enter(child);}
                return true;
            }
        });
    }
    private void rebuildLibraryHero(){
        LinearLayout host=libraryHero;if(host==null)return;host.removeAllViews();
        boolean wideLibrary=useLibrarySidebar();
        int activeCount=0;LibraryItem recent=null;for(LibraryItem d:docs)if(!d.isTrashed()){activeCount++;if(recent==null||d.opened>recent.opened)recent=d;}
        if(trashMode){TextView title=text("最近删除",18,INK);title.setTypeface(null,1);host.addView(title);space(host,12);}
        else if(!AppColors.isClassic()){
            host.addView(activeCount==0?readingHero(null,wideLibrary):compactContinue(recent));space(host,10);
        }else if(activeCount==0){
            LinearLayout hero=column();hero.setPadding(dp(18),dp(15),dp(18),dp(17));hero.setBackground(new WarmBackdrop(true));LinearLayout heroRow=row();FolderArtView art=new FolderArtView(this);heroRow.addView(art,new LinearLayout.LayoutParams(dp(76),dp(82)));
            LinearLayout copy=column();copy.setPadding(dp(14),0,0,0);TextView welcome=text("你的随身文档库",21,INK);welcome.setTypeface(null,1);copy.addView(welcome);space(copy,7);copy.addView(text("读一份文档，记下一点灵感。",13,MUTED));heroRow.addView(copy,new LinearLayout.LayoutParams(0,-2,1));hero.addView(heroRow);space(hero,8);hero.addView(text("文档、笔记与批注默认只保存在本机",11,MUTED));host.addView(hero);space(host,12);
        } else if(recent!=null&&!wideLibrary){
            final LibraryItem resume=recent;LinearLayout continueCard=row();continueCard.setPadding(dp(14),dp(10),dp(10),dp(10));continueCard.setBackground(shape(AppColors.SOFT,16));
            LinearLayout copy=column();TextView caption=text("继续上次",11,ACCENT);caption.setTypeface(null,1);copy.addView(caption);TextView resumeName=text(resume.name,15,INK);resumeName.setTypeface(null,1);resumeName.setSingleLine(true);resumeName.setEllipsize(TextUtils.TruncateAt.END);copy.addView(resumeName);continueCard.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
            IconButton go=icon("right","打开 "+resume.name,v->open(resume));continueCard.addView(go,new LinearLayout.LayoutParams(dp(48),dp(48)));continueCard.setOnClickListener(v->open(resume));host.addView(continueCard);space(host,11);
        }
    }
    private void rebuildLibraryChips(){
        LinearLayout chipRow=libraryChipRow;if(chipRow==null)return;chipRow.removeAllViews();
            if(!AppColors.isClassic()){Button all=chip("全部资料",selectedFolder.isEmpty()&&!favoritesOnly&&selectedTag.isEmpty()&&filter.isEmpty(),v->{favoritesOnly=false;filter="";selectedTag="";selectedFolder="";showLibrary();});LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-2,dp(40));ap.rightMargin=dp(7);chipRow.addView(all,ap);}
            chipRow.addView(chip(favoritesOnly?"★ 已收藏":"☆ 收藏",favoritesOnly,v->{favoritesOnly=!favoritesOnly;showLibrary();}));
            LinearLayout.LayoutParams tg=new LinearLayout.LayoutParams(-2,dp(40));tg.leftMargin=dp(7);Button tagChip=chip(selectedTag.isEmpty()?"标签":"标签 · "+selectedTag,!selectedTag.isEmpty(),v->chooseTag());chipRow.addView(tagChip,tg);
            LinearLayout.LayoutParams searchp=new LinearLayout.LayoutParams(-2,dp(40));searchp.leftMargin=dp(7);chipRow.addView(chip("搜索正文",false,v->openGlobalSearch()),searchp);
            LinearLayout.LayoutParams clearp=new LinearLayout.LayoutParams(-2,dp(40));clearp.leftMargin=dp(7);Button clear=chip("清除筛选",false,v->{favoritesOnly=false;filter="";selectedTag="";showLibrary();});chipRow.addView(clear,clearp);
    }
    private void rebuildListHeading(){
        LinearLayout listHeading=libraryListHeading;if(listHeading==null)return;listHeading.removeAllViews();
        counter=text("",14,INK);counter.setTypeface(null,1);listHeading.addView(counter,new LinearLayout.LayoutParams(0,dp(42),1));
        if(!trashMode){Button sort=chip(sortLabel(),false,v->chooseSort());listHeading.addView(sort,new LinearLayout.LayoutParams(-2,dp(40)));Button batch=chip(batchMode?"完成":"批量",batchMode,v->{batchMode=!batchMode;if(!batchMode)selectedIds.clear();showLibrary();});LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,dp(40));bp.leftMargin=dp(6);listHeading.addView(batch,bp);}
    }

    private LinearLayout libraryHeaderActions(){
        LinearLayout actions=row();actions.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        addIcon(actions,icon("search","搜索所有资料正文",v->openGlobalSearch()));
        addIcon(actions,icon("plus","新建笔记",v->createNote()));
        addIcon(actions,icon("import","导入文档",v->pick()));
        addIcon(actions,icon("more","资料库工具与设置",v->showLibraryTools()));
        return actions;
    }

    private View compactContinue(LibraryItem recent){
        LinearLayout card=row();card.setPadding(dp(12),dp(9),dp(8),dp(9));card.setBackground(shape(AppColors.SURFACE,14));
        LinearLayout copy=column();TextView eyebrow=text("继续阅读",11,ACCENT);eyebrow.setTypeface(null,Typeface.BOLD);copy.addView(eyebrow);
        TextView title=text(recent.name,16,INK);title.setTypeface(null,Typeface.BOLD);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title);
        copy.addView(text(recent.isNote()?"继续记录 · "+Math.max(1,recent.page+1)+" 页":"第 "+Math.max(1,recent.page+1)+" / "+Math.max(1,recent.pages)+" 页",13,MUTED));
        card.addView(copy,new LinearLayout.LayoutParams(0,-2,1));IconButton go=icon("right","打开 "+recent.name,v->open(recent));card.addView(go,new LinearLayout.LayoutParams(dp(48),dp(48)));
        card.setContentDescription("继续阅读，"+recent.name);card.setOnClickListener(v->open(recent));return card;
    }

    private View readingHero(LibraryItem recent,boolean wide){
        LinearLayout hero=column();hero.setPadding(dp(18),dp(18),dp(18),dp(16));hero.setBackground(new WarmBackdrop(true));
        LinearLayout top=row(),copy=column();TextView title=text("你的文档与笔记",wide?23:20,INK);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);copy.addView(title);space(copy,6);
        copy.addView(text("打开资料，继续阅读。",13,INK));space(copy,10);
        TextView detail=text("文档、笔记与批注保存在本机。",11,MUTED);detail.setLineSpacing(dp(3),1f);copy.addView(detail);
        top.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        boolean largeText=getResources().getConfiguration().fontScale>1.3f;
        // Keep this panel typographic so it matches the rest of the workspace.
        hero.addView(top);space(hero,12);LinearLayout actions=largeText?column():row();
        Button resume=button(recent==null?"导入第一份文档":"继续阅读  ›",true);resume.setTextSize(13);resume.setPadding(dp(8),0,dp(8),0);resume.setOnClickListener(v->{if(recent==null)pick();else open(recent);});
        if(recent!=null)resume.setContentDescription("继续打开 "+recent.name);
        actions.addView(resume,largeText?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1.3f));
        Button note=button("＋ 新建笔记",false);note.setTextSize(12);note.setPadding(dp(4),0,dp(4),0);note.setOnClickListener(v->createNote());LinearLayout.LayoutParams np=largeText?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1.1f);if(largeText)np.topMargin=dp(7);else np.leftMargin=dp(7);actions.addView(note,np);
        if(recent!=null){Button add=button("导入",false);add.setTextSize(12);add.setPadding(dp(4),0,dp(4),0);add.setOnClickListener(v->pick());LinearLayout.LayoutParams ap=largeText?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,.8f);if(largeText)ap.topMargin=dp(7);else ap.leftMargin=dp(7);actions.addView(add,ap);}
        hero.addView(actions);return hero;
    }
    private View libraryDock(){
        LinearLayout dock=row();dock.setPadding(dp(3),dp(5),dp(3),dp(3));dock.setBackground(shape(AppColors.SURFACE,22));
        dock.setMinimumHeight(dp(70));
        dockItem(dock,"book","资料库",!trashMode,()->{trashMode=false;batchMode=false;selectedFolder="";selectedTag="";filter="";favoritesOnly=false;selectedIds.clear();showLibrary();});
        dockItem(dock,"search","全库搜索",false,this::openGlobalSearch);
        dockItem(dock,"trash","最近删除",trashMode,()->{trashMode=true;batchMode=false;favoritesOnly=false;filter="";selectedFolder="";selectedTag="";selectedIds.clear();showLibrary();});
        dockItem(dock,"gear","设置",false,this::showLibraryTools);return dock;
    }
    private void dockItem(LinearLayout parent,String kind,String label,boolean selected,Runnable action){
        LinearLayout cell=column();cell.setGravity(Gravity.CENTER);cell.setClickable(true);cell.setFocusable(true);cell.setContentDescription(label);cell.setSelected(selected);cell.setOnClickListener(v->action.run());
        IconButton glyph=new IconButton(this,kind,label);glyph.setTint(selected?AppColors.ACCENT:AppColors.MUTED);glyph.setClickable(false);glyph.setFocusable(false);glyph.setLongClickable(false);glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);cell.addView(glyph,new LinearLayout.LayoutParams(dp(36),dp(36)));
        TextView text=text(label,10,selected?AppColors.ACCENT_DARK:MUTED);text.setTypeface(null,selected?Typeface.BOLD:Typeface.NORMAL);text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);cell.addView(text);
        text.setGravity(Gravity.CENTER);
        cell.setMinimumHeight(dp(60));parent.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
    }
    private boolean useLibrarySidebar(){
        android.content.res.Configuration window=getResources().getConfiguration();
        return window.screenWidthDp >= (window.fontScale > 1.3f ? 840 : 600);
    }
    private void populate() {
        if(current!=null||list==null)return;ArrayList<LibraryItem> source=new ArrayList<>();for(LibraryItem item:docs)if(item.isTrashed()==trashMode)source.add(item);
        refreshFolderNavigation();
        boolean searching=!filter.trim().isEmpty();
        LibraryQuery.Filter wanted=new LibraryQuery.Filter().keyword(filter).folderId(!trashMode&&!searching&&!LibrarySidebar.UNFILED.equals(selectedFolder)?selectedFolder:"").rootOnly(!trashMode&&!searching&&selectedFolder.isEmpty()).unfiledOnly(!trashMode&&!searching&&LibrarySidebar.UNFILED.equals(selectedFolder)).tag(selectedTag).favoriteOnly(favoritesOnly).includeTrashed(true);
        visibleDocs.clear();visibleDocs.addAll(LibraryQuery.apply(source,wanted,librarySort));
        refreshFolderRows();
        counter.setText((trashMode?"最近删除":"我的资料")+"  ·  "+(visibleFolderCount>0?visibleFolderCount+" 个文件夹 · ":"")+visibleDocs.size()+" 份资料");
        selectedIds.retainAll(idsOf(docs));batchBar.setVisibility(batchMode&&!visibleDocs.isEmpty()?View.VISIBLE:View.GONE);if(libraryAdapter!=null)libraryAdapter.publish(visibleDocs,!docs.isEmpty());
    }
    private void refreshFolderNavigation(){
        if(folderHost==null||folderNavigation==null)return;
        StringBuilder stamp=new StringBuilder(selectedFolder).append('|').append(trashMode);
        for(LibraryItem item:docs)stamp.append('|').append(item.id).append(':').append(item.folderId).append(':').append(item.isTrashed());
        for(LibraryFolder folder:libraryFolders)stamp.append('|').append(folder.id).append(':').append(folder.parentId).append(':').append(folder.name);
        String next=stamp.toString();if(next.equals(folderStamp))return;folderStamp=next;
        folderHost.removeAllViews();folderHost.addView(folderNavigation.build(docs,libraryFolders,selectedFolder,trashMode),new LinearLayout.LayoutParams(-1,-1));
    }
    private LibraryFolder libraryFolder(String id){for(LibraryFolder folder:libraryFolders)if(folder.id.equals(id))return folder;return null;}
    private String folderPath(String id){
        ArrayList<String> names=new ArrayList<>();HashSet<String> seen=new HashSet<>();
        while(id!=null&&!id.isEmpty()&&seen.add(id)){LibraryFolder folder=libraryFolder(id);if(folder==null)break;names.add(0,folder.name);id=folder.parentId;}
        return android.text.TextUtils.join(" › ",names);
    }
    private void refreshFolderRows(){
        visibleFolderCount=0;if(folderRows==null)return;folderRows.removeAllViews();if(trashMode)return;
        LinearLayout heading=row();
        if(!selectedFolder.isEmpty()&&!LibrarySidebar.UNFILED.equals(selectedFolder)){
            LibraryFolder currentFolder=libraryFolder(selectedFolder);
            Button up=chip("‹ 返回上一级",false,v->{selectedFolder=currentFolder==null?"":currentFolder.parentId;showLibrary();});heading.addView(up);
            TextView crumb=text("全部资料 › "+folderPath(selectedFolder),14,INK);crumb.setSingleLine(true);crumb.setEllipsize(TextUtils.TruncateAt.START);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=dp(9);heading.addView(crumb,cp);
        }else if(selectedFolder.isEmpty()){
            TextView crumb=text("全部资料",16,INK);crumb.setTypeface(null,1);heading.addView(crumb,new LinearLayout.LayoutParams(0,-2,1));
        }else{
            TextView crumb=text("未分类",16,INK);crumb.setTypeface(null,1);heading.addView(crumb,new LinearLayout.LayoutParams(0,-2,1));
        }
        if(!LibrarySidebar.UNFILED.equals(selectedFolder)){
            Button create=chip("＋ 文件夹",false,v->createLibraryFolder());heading.addView(create);
        }
        folderRows.addView(heading);space(folderRows,8);
        if(LibrarySidebar.UNFILED.equals(selectedFolder)||!filter.trim().isEmpty())return;
        ArrayList<LibraryFolder> children=new ArrayList<>();for(LibraryFolder folder:libraryFolders)if(folder.parentId.equals(selectedFolder))children.add(folder);
        children.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        visibleFolderCount=children.size();
        for(LibraryFolder folder:children){
            LinearLayout card=row();card.setPadding(dp(14),dp(7),dp(7),dp(7));card.setBackground(shape(AppColors.SURFACE,15));
            TextView name=text("📁  "+folder.name,15,INK);name.setTypeface(null,1);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);card.addView(name,new LinearLayout.LayoutParams(0,dp(43),1));name.setGravity(Gravity.CENTER_VERTICAL);
            IconButton more=icon("more","管理文件夹",v->manageLibraryFolder(folder));card.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
            card.setOnClickListener(v->{selectedFolder=folder.id;showLibrary();});folderRows.addView(card);space(folderRows,7);
        }
    }
    private boolean folderNameValid(String name,String parentId,String exceptId){
        if(!LibraryItem.hasVisibleText(name)||name.length()>100){toast("文件夹名称需为 1 至 100 个字符");return false;}
        for(LibraryFolder other:libraryFolders)if(other.parentId.equals(parentId)&&!other.id.equals(exceptId)&&other.name.equalsIgnoreCase(name)){toast("同级已有同名文件夹");return false;}
        return true;
    }
    private void createLibraryFolder(){
        if(!ensureWritable())return;
        String parent=selectedFolder;
        EditText input=new EditText(this);input.setSingleLine(true);input.setHint("文件夹名称");
        new AlertDialog.Builder(this).setTitle("新建文件夹").setView(input).setNegativeButton("取消",null).setPositiveButton("创建",(dialog,which)->{
            String name=input.getText().toString().trim();if(!folderNameValid(name,parent,""))return;
            libraryFolders.add(new LibraryFolder(UUID.randomUUID().toString(),parent,name));if(save())showLibrary();
        }).show();
    }
    private void renameLibraryFolder(LibraryFolder folder){
        if(!ensureWritable())return;
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(folder.name);input.setSelection(input.length());
        new AlertDialog.Builder(this).setTitle("重命名文件夹").setView(input).setNegativeButton("取消",null).setPositiveButton("保存",(dialog,which)->{
            String name=input.getText().toString().trim();if(!folderNameValid(name,folder.parentId,folder.id))return;
            folder.name=name;for(LibraryItem item:docs)if(folder.id.equals(item.folderId))item.folder=name;
            if(save())showLibrary();
        }).show();
    }
    private void manageLibraryFolder(LibraryFolder folder){
        new AlertDialog.Builder(this).setTitle(folder.name).setItems(new String[]{"重命名","移动文件夹","删除空文件夹"},(dialog,index)->{
            if(index==0)renameLibraryFolder(folder);
            else if(index==1)moveLibraryFolder(folder);
            else if(ensureWritable()){
                final String expected=libraryRevision,parent=folder.parentId,id=folder.id;final int viewGeneration=generation;final Context app=getApplicationContext();
                worker.execute(()->{LibraryStore.State ready;String error=null;
                    try{ready=LibraryStore.deleteEmptyFolder(app,id,expected);}catch(IOException|RuntimeException failure){error=safeMessage(failure);ready=LibraryStore.loadFresh(app);}
                    final LibraryStore.State result=ready;final String problem=error;
                    runOnUiThread(()->{if(dead||viewGeneration!=generation)return;applyLibraryState(result);showLibrary();
                        toast(problem==null?"文件夹已删除，最近删除中的资料仍可恢复到"+(parent.isEmpty()?"未分类":"上一级"):problem);});
                });
            }
        }).setNegativeButton("取消",null).show();
    }
    private void moveLibraryFolder(LibraryFolder folder){
        if(!ensureWritable())return;ArrayList<LibraryFolder> choices=new ArrayList<>();
        for(LibraryFolder candidate:libraryFolders){String id=candidate.id;boolean descendant=false;
            while(!id.isEmpty()){if(id.equals(folder.id)){descendant=true;break;}LibraryFolder parent=libraryFolder(id);if(parent==null)break;id=parent.parentId;}
            if(!descendant)choices.add(candidate);
        }
        choices.sort((a,b)->folderPath(a.id).compareToIgnoreCase(folderPath(b.id)));
        ArrayList<String> names=new ArrayList<>();names.add("全部资料（顶层）");for(LibraryFolder choice:choices)names.add(folderPath(choice.id));
        new AlertDialog.Builder(this).setTitle("移动文件夹到").setItems(names.toArray(new String[0]),(dialog,index)->{
            String parent=index==0?"":choices.get(index-1).id;if(!folderNameValid(folder.name,parent,folder.id))return;
            folder.parentId=parent;if(save())showLibrary();
        }).setNegativeButton("取消",null).show();
    }
    private void chooseDocumentFolder(Collection<LibraryItem> selected){
        if(!ensureWritable())return;
        ArrayList<LibraryFolder> choices=new ArrayList<>(libraryFolders);choices.sort((a,b)->folderPath(a.id).compareToIgnoreCase(folderPath(b.id)));
        ArrayList<String> names=new ArrayList<>();names.add("未分类");for(LibraryFolder folder:choices)names.add(folderPath(folder.id));
        new AlertDialog.Builder(this).setTitle("移动到文件夹").setItems(names.toArray(new String[0]),(dialog,index)->{
            LibraryFolder target=index==0?null:choices.get(index-1);long now=System.currentTimeMillis();
            for(LibraryItem item:selected){item.folderId=target==null?"":target.id;item.folder=target==null?"":target.name;item.modified=now;}
            if(save()){selectedIds.clear();batchMode=false;showLibrary();}
        }).setNegativeButton("取消",null).show();
    }
    private void assignLegacyFolderName(LibraryItem item,String name){
        String clean=name==null?"":name.trim();
        if(clean.isEmpty()){item.folder="";item.folderId="";return;}
        LibraryFolder found=null;for(LibraryFolder folder:libraryFolders)if(folder.parentId.isEmpty()&&folder.name.equals(clean)){found=folder;break;}
        if(found==null){found=new LibraryFolder(UUID.randomUUID().toString(),"",clean);libraryFolders.add(found);}
        item.folder=clean;item.folderId=found.id;
    }
    private String metadata(LibraryItem d){String base=d.isNote()?("infinite".equals(d.paper)?"无限画布":d.paper)+" · "+("grid".equals(d.template)?"网格":"ruled".equals(d.template)?"横线":"空白"):d.pages+" 页 · "+size(d.size)+("PDF".equals(d.format)?"":" · 文字排版");if(!d.folder.isEmpty())base+=" · "+(d.folderId.isEmpty()?d.folder:folderPath(d.folderId));if(d.favorite)base+=" · ★";return base;}
    private void createNote(){
        if(!ensureWritable())return;
        trackDocumentDialog(NoteDialogs.create(this,(name,template,paper)->{
            LibraryItem d=new LibraryItem();d.id=UUID.randomUUID().toString();d.name=name;d.originalName=name;d.hash="";d.type="note";d.format="NOTE";d.template=template;d.paper=paper;d.pages=1;d.created=d.modified=d.opened=System.currentTimeMillis();
            LibraryFolder destination=libraryFolder(selectedFolder);if(destination!=null){d.folderId=destination.id;d.folder=destination.name;}
            try{NoteStore.create(this,d.id,template,paper);docs.add(d);if(!save()){docs.remove(d);NoteStore.delete(this,d.id);return;}populate();open(d);}catch(IOException e){trackDocumentDialog(ReaderDialogs.message(this,"创建失败","无法保存笔记，请检查本机可用空间。",true));}
        }));
    }
    private String size(long bytes) {return bytes<1048576?String.format(Locale.CHINA,"%.0f KB",bytes/1024.0):String.format(Locale.CHINA,"%.1f MB",bytes/1048576.0);}
    private File file(LibraryItem d) {return new File(getFilesDir(),d.id+".pdf");}
    private void load() {applyLibraryState(LibraryStore.load(this));}
    private void applyLibraryState(LibraryStore.State state){
        String activeId=current==null?null:current.id;
        docs.clear();docs.addAll(state.items);libraryFolders.clear();libraryFolders.addAll(state.folders);librarySaveAllowed=state.allowSave;libraryWarning=state.warning;libraryRevision=state.revision;
        if(activeId!=null){current=null;for(LibraryItem item:docs)if(activeId.equals(item.id)&&!item.isTrashed()){current=item;break;}}
    }
    private String libraryScope(){return selectedFolder+"\u0001"+selectedTag+"\u0001"+filter+"\u0001"+favoritesOnly+"\u0001"+trashMode+"\u0001"+librarySort.name();}
    private void captureLibraryAnchor(){
        if(current!=null||!renderedLibraryScope.equals(libraryScope()))return;
        captureLibraryAnchor(libraryScope());
    }
    /** Records the scroll position of the list as currently rendered, under the scope it was rendered for. */
    private void captureLibraryAnchor(String scope){
        if(list==null||list.getWindowToken()==null||current!=null)return;
        int first=list.getFirstVisiblePosition(),headers=list.getHeaderViewsCount();
        libraryAnchorPosition=first;libraryAnchorTop=list.getChildCount()==0?0:list.getChildAt(0).getTop();
        int index=first-headers;libraryAnchorId=index>=0&&index<visibleDocs.size()?visibleDocs.get(index).id:"";
        libraryAnchorScope=scope;
    }
    private void restoreLibraryAnchor(){
        if(list==null||!libraryScope().equals(libraryAnchorScope))return;
        final ListView target=list;int position=libraryAnchorPosition;
        if(!libraryAnchorId.isEmpty())for(int i=0;i<visibleDocs.size();i++)if(libraryAnchorId.equals(visibleDocs.get(i).id)){position=target.getHeaderViewsCount()+i;break;}
        final int row=Math.max(0,Math.min(position,target.getCount()-1)),top=libraryAnchorTop;
        target.post(()->{if(list==target&&current==null)target.setSelectionFromTop(row,top);});
    }
    private void schedulePageSave(){pageSavePending=true;pageSaveHandler.removeCallbacks(pendingPageSave);pageSaveHandler.postDelayed(pendingPageSave,450);}
    private void flushPageSave(){
        pageSaveHandler.removeCallbacks(pendingPageSave);
        if(current==null||pdfOpening||inserting!=null)return;
        rememberViewport();
        if(pageSavePending)persistPageAsync();
    }
    private void rememberViewport(){
        if(pdfView==null||current==null||!pdfView.hasViewport())return;
        PdfReaderView.ViewportSnapshot view=pdfView.captureViewport();
        String value=new ReaderViewportMath.SavedPosition(view.zoom,view.anchorX,view.anchorY)
                .encode(current.hash,current.size,current.pages,view.page,view.horizontalPaging);
        getPreferences(0).edit().putString(PDF_VIEWPORT_KEY+current.id,value).apply();
    }
    private void restoreReaderViewport(LibraryItem doc,boolean explicitPage){
        PdfReaderView.ViewportSnapshot retained=doc.id.equals(pendingReaderViewportId)?pendingReaderViewport:null;
        pendingReaderViewport=null;pendingReaderViewportId="";
        if(explicitPage)return;
        if(retained!=null&&retained.horizontalPaging==horizontalPaging){
            pdfView.restoreViewport(retained);return;
        }
        ReaderViewportMath.SavedPosition saved=ReaderViewportMath.SavedPosition.decode(
                getPreferences(0).getString(PDF_VIEWPORT_KEY+doc.id,null),doc.hash,doc.size,doc.pages,doc.page,horizontalPaging);
        if(saved!=null)pdfView.restoreViewport(new PdfReaderView.ViewportSnapshot(
                doc.page,saved.zoom,saved.x,saved.y,horizontalPaging));
    }
    // Queue in the same order as lease release, document open and page insertion.
    // Never wait for a disk write or swap out the active LibraryItem on the UI thread.
    private void persistPageAsync(){
        if(current==null||!pageSavePending)return;
        final String id=current.id;
        final int page=requestedPage,sequence=++pageSaveSequence,ownerGeneration=generation;
        final Context app=getApplicationContext();
        pageSavePending=false;
        worker.execute(()->{
            try{
                // A subsequent open or return to the library refreshes the entire
                // validated index. Never adopt a revision without the matching data.
                LibraryStore.updatePage(app,id,page);
            }catch(IOException|RuntimeException failure){
                runOnUiThread(()->{
                    if(dead)return;
                    if(ownerGeneration==generation&&sequence==pageSaveSequence&&current!=null&&id.equals(current.id))pageSavePending=true;
                    toast("阅读位置未保存："+safeMessage(failure));
                });
            }
        });
    }
    private boolean save() {
        if(!librarySaveAllowed){load();refreshAfterReload();return false;}try{libraryRevision=LibraryStore.saveIfRevision(this,libraryRevision,docs,libraryFolders);return true;}catch(LibraryStore.StaleIndexException stale){load();refreshAfterReload();toast("资料库已在后台更新，本次改动未保存");return false;}catch(IOException|RuntimeException e){load();refreshAfterReload();toast("资料库保存失败，请检查本机空间");return false;}
    }
    private void refreshAfterReload(){if(pdfView!=null&&current==null){showLibrary();return;}if(current==null)populate();}
    private void pick() {
        if(!canStartImport())return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","application/epub+zip","application/msword","application/vnd.openxmlformats-officedocument.wordprocessingml.document","text/plain","application/octet-stream"});
        try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException e){toast("没有可用的系统文件选择器");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==PDF_IMAGE){
            Uri image=result==RESULT_OK?NoteImageImport.selected(data):null;
            if(image==null||pdfImageTarget==null){
                pdfImageTarget=null;
                if(result==RESULT_OK)toast("无法读取所选图片，请从相册或文件重新选择");
            }else{
                pdfImageTarget.putParcelable("uri",image);
                drainPickerResult();
            }
            return;
        }
        if(request==STUDY_IMAGE){
            studyImageUri=result==RESULT_OK?NoteImageImport.selected(data):null;
            if(studyImageUri==null){
                studyImageNote=studyImagePage=null;
                if(result==RESULT_OK)toast("无法读取所选图片，请从相册或文件重新选择");
            }
            deliverStudyImage();
            return;
        }
        if(request==OPEN_SETTINGS){
            if(result==RESULT_OK&&data!=null)pendingSettingsAction=data.getIntExtra(AppearanceActivity.ACTION,0);
            return;
        }
        if(result!=RESULT_OK||data==null||data.getData()==null){
            if(request==EXPORT_SAFETY)pendingSafety=null;
            return;
        }
        if(request!=PICK&&request!=CREATE_BACKUP&&request!=OPEN_BACKUP&&request!=EXPORT_SAFETY&&request!=EXPORT_PDF&&request!=EXPORT_PNG&&request!=PICK_PDF_TEXT)return;
        pendingPickerKind=request;pendingPickerDestination=data.getData();
        drainPickerResult();
    }
    private static String pdfFingerprint(LibraryItem doc){
        return doc==null?null:ReaderPickerPolicy.fingerprint(doc.id,doc.hash,doc.size,doc.pages);
    }
    private boolean ownsReader(LibraryItem original){
        return !dead&&original!=null&&current!=null&&pdfFingerprint(original).equals(pdfFingerprint(current));
    }
    private boolean readerPickerPending(){
        return pendingPickerKind==PICK_PDF_TEXT||pendingPickerKind==EXPORT_PDF||pendingPickerKind==EXPORT_PNG;
    }
    private void clearPickerResult(){pendingPickerKind=0;pendingPickerDestination=null;}
    private void pickPdfImage(boolean files){
        if(current==null||pdfView==null||readerActions==null||pdfImageTarget!=null)return;
        if(!readerActions.metadataWritable()){toast("批注尚未就绪，请检查顶部状态");return;}
        pdfView.pause();
        ReaderDocument.Box area=pdfView.photoArea();
        if(area==null){toast("请等待页面加载完成后插入图片");return;}
        Bundle target=new Bundle();
        target.putString("fingerprint",pdfFingerprint(current));target.putInt("page",pdfView.page());
        target.putFloatArray("area",new float[]{area.left,area.top,area.right,area.bottom});
        pdfImageTarget=target;
        if(!NoteImageImport.open(this,PDF_IMAGE,files)){
            pdfImageTarget=null;toast("未找到相册或文件选择器");
        }
    }
    private void deliverPdfImage(){
        Bundle target=pdfImageTarget;
        if(target==null)return;
        Uri source=target.getParcelable("uri");
        if(source==null)return;
        ReaderActions actions=readerActions;
        switch(ReaderPickerPolicy.decide(target.getString("fingerprint"),pdfFingerprint(current),pdfOpening||inserting!=null,
                actions!=null,actions!=null&&actions.metadataReady())){
            case WAIT_READER:return;
            case WAIT_METADATA:actions.whenMetadataReady(this::drainPickerResult);return;
            case REJECT:pdfImageTarget=null;toast("原 PDF 已关闭或内容已变化，请重新选择图片");return;
            case DELIVER:break;
        }
        if(!actions.metadataWritable()){
            pdfImageTarget=null;toast("无法读取原批注，请点顶部状态重试");return;
        }
        if(!actions.importingPhoto()){actions.preparePhoto(source,this::drainPickerResult);return;}
        if(!actions.photoReady())return;
        int page=target.getInt("page");
        float[] a=target.getFloatArray("area");
        pdfImageTarget=null;
        actions.finishPhoto(page,new ReaderDocument.Box(a[0],a[1],a[2],a[3]),()->{
            setPdfToolsExpanded(true);selectInkMode(0);
        });
    }
    private void drainPickerResult(){
        if(!initialized||dead||!settingsHostResumed||isFinishing()||!paletteIsCurrent())return;
        deliverPdfImage();
        if(pendingPickerDestination==null)return;
        int kind=pendingPickerKind;Uri destination=pendingPickerDestination;
        if(readerPickerPending()){
            String expected=kind==PICK_PDF_TEXT?pdfTextDocumentId:exportDocumentId;
            if(pickerFingerprint!=null&&!pickerFingerprint.equals(pdfFingerprint(current))){
                clearPickerResult();toast("PDF 内容已变化，请重新选择文件");return;
            }
            // A restored Activity may receive a picker result before the edit lease
            // or the metadata is ready. Keep both the target and URI in the Bundle.
            switch(ReaderPickerPolicy.decide(expected,current==null?null:current.id,pdfOpening||inserting!=null,
                    readerActions!=null,readerActions!=null&&readerActions.metadataReady())){
                case WAIT_READER:return;
                case WAIT_METADATA:readerActions.whenMetadataReady(this::drainPickerResult);return;
                case REJECT:clearPickerResult();toast("原 PDF 已关闭，请重新选择文件");return;
                case DELIVER:break;
            }
        }
        clearPickerResult();
        if(kind==PICK)offerImport(destination);
        else if(kind==CREATE_BACKUP)startBackupExport(destination);
        else if(kind==OPEN_BACKUP)startBackupRestore(destination);
        else if(kind==EXPORT_SAFETY)exportSafetyCopy(destination);
        else if(kind==EXPORT_PDF||kind==EXPORT_PNG)completeExportPicker(kind,destination);
        else if(kind==PICK_PDF_TEXT)readPdfTextFile(destination);
    }
    private void showPdfTextTools(){
        if(readerActions==null||current==null)return;
        selectInkMode(0);readerActions.showAddText();
    }
    private void choosePdfTextFile(){
        if(current==null||readerActions==null)return;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain");
        try{pdfTextDocumentId=current.id;pickerFingerprint=pdfFingerprint(current);startActivityForResult(intent,PICK_PDF_TEXT);}
        catch(ActivityNotFoundException missing){toast("没有可用的系统文件选择器");}
    }
    private Bundle capturePdfText(){
        if(readerActions==null||current==null)return pendingPdfText;
        Bundle state=readerActions.captureText();
        if(state==null)return pendingPdfText;
        state.putString("fingerprint",pdfFingerprint(current));
        return state;
    }
    private void resumePdfText(){
        if(pendingPdfText==null||!settingsHostResumed||readerActions==null||current==null)return;
        if(!pdfFingerprint(current).equals(pendingPdfText.getString("fingerprint"))){pendingPdfText=null;return;}
        final ReaderActions actions=readerActions;
        actions.whenMetadataReady(()->{
            if(dead||!settingsHostResumed||actions!=readerActions||pendingPdfText==null)return;
            Bundle state=pendingPdfText;pendingPdfText=null;
            setPdfToolsExpanded(true);selectInkMode(0);actions.restoreText(state);
        });
    }
    private void readPdfTextFile(Uri uri){
        final ReaderActions actions=readerActions;final LibraryItem doc=current;
        if(actions==null||doc==null){toast("请先打开需要添加文字的 PDF");return;}
        final Context app=getApplicationContext();toast("正在读取 TXT…");
        worker.execute(()->{try(InputStream input=app.getContentResolver().openInputStream(uri)){
            final String value=PdfTextImport.read(input);runOnUiThread(()->{
                if(dead||readerActions!=actions||current==null||!doc.id.equals(current.id))return;
                actions.whenMetadataReady(()->{if(!dead&&readerActions==actions){setPdfToolsExpanded(true);selectInkMode(0);actions.showAddText(value);}});
            });
        }catch(IOException|RuntimeException problem){runOnUiThread(()->{if(!dead&&readerActions==actions)toast("TXT 读取失败："+(problem.getMessage()==null?"请检查文件编码或重新选择":problem.getMessage()));});}});
    }
    private void completeExportPicker(int kind,Uri destination){
        final ReaderActions actions=readerActions;final LibraryItem doc=current;
        if(doc==null||actions==null||!doc.id.equals(exportDocumentId)||exportFrom<0||exportTo>doc.pages||exportFrom>=exportTo||(kind==EXPORT_PNG&&exportTo!=exportFrom+1)){toast("原文档已关闭，请重新发起导出");return;}
        actions.whenMetadataReady(()->{if(dead||readerActions!=actions||current==null||!current.id.equals(doc.id))return;if(!actions.metadataWritable()){toast("书签与高亮读取失败，本次无法完整导出");return;}startReaderExport(kind,destination);});
    }
    private void offerImport(Uri uri){if(!canStartImport())return;String name=displayName(uri);String mime=null;try{mime=getContentResolver().getType(uri);}catch(RuntimeException ignored){}boolean convertible=!"application/pdf".equals(mime)&&!name.toLowerCase(Locale.ROOT).endsWith(".pdf");beginImportOffer(new PendingImportOffer(uri,null,name,convertible));}
    private String displayName(Uri uri){String name="未命名文档";try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&!c.isNull(0))name=c.getString(0);}catch(Exception ignored){}return name;}
    private Button chip(String label,boolean active,View.OnClickListener listener){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextSize(12);b.setTextColor(active?AppColors.ON_ACCENT:ACCENT);b.setMinHeight(dp(38));b.setMinimumHeight(dp(38));b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(12),0,dp(12),0);b.setBackground(shape(active?AppColors.ACCENT:AppColors.SURFACE,18));b.setOnClickListener(listener);return b;}
    private String sortLabel(){switch(librarySort){case OPENED:return "最近打开";case NAME:return "名称";case CREATED:return "导入时间";default:return "最近修改";}}
    private void chooseSort(){String[] labels={"最近修改","最近打开","名称","导入时间"};LibraryQuery.Sort[] values={LibraryQuery.Sort.MODIFIED,LibraryQuery.Sort.OPENED,LibraryQuery.Sort.NAME,LibraryQuery.Sort.CREATED};new AlertDialog.Builder(this).setTitle("排序方式").setItems(labels,(d,which)->{librarySort=values[which];showLibrary();}).setNegativeButton("取消",null).show();}
    private void chooseTag(){TreeSet<String> values=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);for(LibraryItem item:docs)if(!item.isTrashed())values.addAll(item.tags);chooseMetadata("选择标签",new ArrayList<>(values));}
    private void chooseMetadata(String title,List<String> values){ArrayList<String> choices=new ArrayList<>();choices.add("全部");choices.addAll(values);new AlertDialog.Builder(this).setTitle(title).setItems(choices.toArray(new String[0]),(d,which)->{selectedTag=which==0?"":choices.get(which);showLibrary();}).setNegativeButton("取消",null).show();}
    private Set<String> idsOf(Collection<LibraryItem> items){HashSet<String> ids=new HashSet<>();for(LibraryItem item:items)ids.add(item.id);return ids;}
    private boolean ensureWritable(){if(!initialized){toast("资料库正在检查，请稍候");return false;}if(librarySaveAllowed)return true;trackDocumentDialog(ReaderDialogs.message(this,"资料库需要修复","索引原文已保留。请先使用“扫描修复”，确认本机文件后再新增或修改资料。",true));return false;}
    private void showBatchActions(){if(!ensureWritable())return;if(selectedIds.isEmpty()){toast("请先选择文档");return;}trackDocumentDialog(DocumentDialogs.batchActions(this,selectedIds.size(),()->{long now=System.currentTimeMillis();for(LibraryItem item:docs)if(selectedIds.contains(item.id)){item.favorite=true;item.modified=now;}finishBatch();},()->{ArrayList<LibraryItem> chosen=new ArrayList<>();for(LibraryItem item:docs)if(selectedIds.contains(item.id))chosen.add(item);chooseDocumentFolder(chosen);},()->{long now=System.currentTimeMillis();for(LibraryItem item:docs)if(selectedIds.contains(item.id)){thumbnails.invalidate(item.id);TrashManager.moveToTrash(item,now);}finishBatch();}));}
    private void finishBatch(){finishBatch(false);}
    private void finishBatch(boolean afterDelete){save();selectedIds.clear();batchMode=false;showLibrary(afterDelete);}
    private void openGlobalSearch(){reloadLibraryOnResume=true;startActivity(new Intent(this,GlobalSearchActivity.class));}
    private void showLibraryTools() {
        startActivityForResult(new Intent(this, AppearanceActivity.class), OPEN_SETTINGS);
    }
    @Override protected void onPostResume() {
        super.onPostResume();
        settingsHostResumed = true;
        if(study!=null)study.resume();
        if(pdfView!=null)pdfView.resumeDrawing();
        resumePdfText();drainPickerResult();
        dispatchSettingsAction();
    }
    // Results can arrive before the library is loaded or just before a theme recreation.
    private void dispatchSettingsAction() {
        if (pendingSettingsAction == 0 || !settingsHostResumed || !initialized
                || !paletteIsCurrent() || isFinishing() || dead || current != null) return;
        int action = pendingSettingsAction;
        pendingSettingsAction = 0;
        switch (action) {
            case AppearanceActivity.SEARCH: openGlobalSearch(); break;
            case AppearanceActivity.TRASH:
                trashMode=true; batchMode=false; favoritesOnly=false; selectedFolder="";
                selectedTag=""; selectedIds.clear(); showLibrary(); break;
            case AppearanceActivity.BACKUP: chooseBackupDestination(); break;
            case AppearanceActivity.RESTORE: chooseBackupSource(); break;
            case AppearanceActivity.SAFETY: showSafetyCopies(); break;
            case AppearanceActivity.REPAIR: rebuildLibrary(); break;
            case AppearanceActivity.REPORT: showFaultReport(); break;
            case AppearanceActivity.ABOUT: trackDocumentDialog(DocumentDialogs.about(this)); break;
        }
    }
    private void promptNewFaultReport(){
        if(dead||isFinishing()||!CrashDiagnostics.claimNewFatalPrompt(this))return;
        new AlertDialog.Builder(this).setTitle("发现上次运行的故障记录")
                .setMessage("可在资料库工具中随时查看或复制故障记录。")
                .setNegativeButton("稍后",null)
                .setPositiveButton("查看",(dialog,which)->showFaultReport()).show();
    }
    private void showFaultReport(){
        String report=CrashDiagnostics.read(this);
        if(report==null||report.isEmpty())report="暂无故障记录";
        final String copy=report;
        CrashDiagnostics.markRead(this);
        new AlertDialog.Builder(this).setTitle("故障记录")
                .setMessage(report)
                .setNegativeButton("关闭",null)
                .setPositiveButton("复制",(dialog,which)->{
                    android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                    if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("晴阅故障记录",copy));toast("已复制故障记录");}
                }).show();
    }
    private void chooseBackupDestination(){if(!ensureWritable())return;Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("application/zip");intent.putExtra(Intent.EXTRA_TITLE,"晴阅整库备份-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmm",Locale.CHINA).format(new Date())+".qyb");try{startActivityForResult(intent,CREATE_BACKUP);}catch(ActivityNotFoundException e){toast("没有可用的系统文件选择器");}}
    private void chooseBackupSource(){Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/zip","application/octet-stream","application/vnd.qingyue.backup+zip"});try{startActivityForResult(intent,OPEN_BACKUP);}catch(ActivityNotFoundException e){toast("没有可用的系统文件选择器");}}
    private void showSafetyCopies(){
        final Context app=getApplicationContext();
        worker.execute(()->{
            try{
                List<BackupManager.SafetyCopy> copies=BackupManager.safetyCopies(app);
                long total=0;
                String[] labels=new String[copies.size()];
                java.text.SimpleDateFormat date=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.CHINA);
                for(int i=0;i<copies.size();i++){
                    BackupManager.SafetyCopy copy=copies.get(i);total+=copy.bytes;
                    labels[i]=date.format(new Date(copy.modified))+"  ·  "+size(copy.bytes);
                }
                final String title="安全副本 · "+copies.size()+" 份 · "+size(total);
                runOnUiThread(()->{
                    if(dead||isFinishing())return;
                    if(copies.isEmpty()){
                        trackDocumentDialog(ReaderDialogs.message(this,"暂无安全副本","从备份恢复资料库前，晴阅会自动保存一份本机副本。",false));
                        return;
                    }
                    trackDocumentDialog(new AlertDialog.Builder(this).setTitle(title)
                            .setItems(labels,(d,i)->safetyActions(copies.get(i),labels[i]))
                            .setNegativeButton("关闭",null).show());
                });
            }catch(IOException problem){runOnUiThread(()->{if(!dead)toast(safeMessage(problem));});}
        });
    }
    private void safetyActions(BackupManager.SafetyCopy selected,String label){
        trackDocumentDialog(new AlertDialog.Builder(this).setTitle(label).setMessage(selected.name)
                .setPositiveButton("导出",(d,w)->{
                    pendingSafety=selected;
                    Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,selected.name);
                    try{startActivityForResult(intent,EXPORT_SAFETY);}
                    catch(ActivityNotFoundException e){pendingSafety=null;toast("没有可用的系统文件选择器");}
                }).setNeutralButton("删除",(d,w)->trackDocumentDialog(new AlertDialog.Builder(this)
                        .setTitle("永久删除这份安全副本？")
                        .setMessage(label+"\n"+selected.name+"\n仅删除本机的这份副本，当前资料库不受影响。此操作无法撤销。")
                        .setNegativeButton("取消",null).setPositiveButton("永久删除",(dialog,which)->deleteSafetyCopy(selected)).show()))
                .setNegativeButton("返回",(d,w)->showSafetyCopies()).show());
    }
    private void deleteSafetyCopy(BackupManager.SafetyCopy selected){
        final Context app=getApplicationContext();
        worker.execute(()->{
            try{
                BackupManager.deleteSafetyCopy(app,selected);
                runOnUiThread(()->{if(!dead){toast("已删除安全副本");showSafetyCopies();}});
            }catch(IOException problem){runOnUiThread(()->{if(!dead)toast(safeMessage(problem));});}
        });
    }
    private void exportSafetyCopy(Uri destination){
        final Context app=getApplicationContext();
        final BackupManager.SafetyCopy selected=pendingSafety;pendingSafety=null;
        try{attachBackup(BackupCoordinator.start(BackupCoordinator.Kind.SAFETY,(progress,cancel)->
                BackupManager.exportSafetyCopy(app,selected,destination,progress,cancel)));
        }catch(IllegalStateException busy){attachBackup(BackupCoordinator.latest());toast("已有备份任务正在运行");}
    }
    private void startBackupExport(Uri destination){
        final Context app=getApplicationContext();
        try{attachBackup(BackupCoordinator.start(BackupCoordinator.Kind.BACKUP,(progress,cancel)->
                BackupManager.exportTo(app,destination,progress,cancel)));
        }catch(IllegalStateException busy){attachBackup(BackupCoordinator.latest());toast("已有备份任务正在运行");}
    }
    private void startBackupRestore(Uri source){if(!ensureWritable())return;
        new AlertDialog.Builder(this).setTitle("从备份恢复？").setMessage("晴阅会先创建本机安全副本，可在「设置 → 恢复前安全副本」中导出或清理。遇到编号冲突时保留当前资料，并新增“恢复副本”。").setNegativeButton("取消",null).setPositiveButton("校验并恢复",(d,w)->{
            final Context app=getApplicationContext();
            try{attachBackup(BackupCoordinator.start(BackupCoordinator.Kind.RESTORE,(progress,cancel)->BackupManager.restoreFrom(app,source,BackupManager.ConflictPolicy.KEEP_BOTH,progress,cancel)));}
            catch(IllegalStateException busy){attachBackup(BackupCoordinator.latest());toast("已有备份任务正在运行");}
        }).show();
    }
    private void attachBackup(BackupCoordinator.Session session){
        if(backupSession==session){if(session!=null)session.attach(backupListener);return;}
        if(backupSession!=null)backupSession.detach(backupListener);
        dismissBackupDialog();backupSession=session;
        if(session!=null)session.attach(backupListener);
    }
    private void backupChanged(BackupCoordinator.Session session,BackupCoordinator.Snapshot snapshot){
        if(dead||session!=backupSession)return;
        if(snapshot.state==BackupCoordinator.State.RUNNING){
            String title=snapshot.kind==BackupCoordinator.Kind.SAFETY?"导出安全副本":
                    snapshot.kind==BackupCoordinator.Kind.BACKUP?"导出整库备份":"恢复整库备份";
            if(backupDialog==null)backupDialog=DocumentDialogs.task(this,title,"正在准备…",session::cancel);
            String message=snapshot.cancellationRequested?"正在取消…":snapshot.detail.isEmpty()?"处理中…":snapshot.detail;
            if(snapshot.totalEntries>0)message+=" · "+snapshot.completedEntries+" / "+snapshot.totalEntries;
            backupDialog.update(title,message,snapshot.percent());
            backupDialog.setCancellationEnabled(!snapshot.cancellationRequested);
            return;
        }
        dismissBackupDialog();backupSession=null;session.detach(backupListener);BackupCoordinator.forget(session.id());
        if(snapshot.state==BackupCoordinator.State.COMPLETED){
            BackupManager.Result result=snapshot.result;
            if(snapshot.kind==BackupCoordinator.Kind.RESTORE){requestLibraryReload("");toast("已恢复 "+result.itemCount+" 项资料"+(result.conflictCopies>0?"，保留 "+result.conflictCopies+" 个冲突副本":""));}
            else if(snapshot.kind==BackupCoordinator.Kind.SAFETY)toast("安全副本已导出 · "+size(result.bytes));
            else toast("备份已保存 · "+result.itemCount+" 项资料");
        }else if(snapshot.state==BackupCoordinator.State.CANCELED)toast("已取消"+(snapshot.kind==BackupCoordinator.Kind.RESTORE?"恢复":"导出"));
        else trackDocumentDialog(ReaderDialogs.message(this,snapshot.kind==BackupCoordinator.Kind.RESTORE?"恢复失败":"导出失败",safeMessage(snapshot.error),true));
    }
    private void dismissBackupDialog(){if(backupDialog!=null){backupDialog.dismiss();backupDialog=null;}}
    private void rebuildLibrary(){new AlertDialog.Builder(this).setTitle("扫描并修复资料库？").setMessage("将保留损坏索引副本，并根据本机 PDF 与笔记重建可打开项目。无法识别的原文件不会被删除。").setNegativeButton("取消",null).setPositiveButton("开始扫描",(d,w)->{final ArrayList<LibraryItem> hints=new ArrayList<>();for(LibraryItem item:docs)hints.add(item.copy());final DocumentDialogs.TaskDialog progress=DocumentDialogs.task(this,"扫描资料库","正在检查本机文件…",null);worker.execute(()->{try{LibraryStore.State state=LibraryStore.rebuild(getApplicationContext(),hints);runOnUiThread(()->{if(dead)return;progress.dismiss();applyLibraryState(state);showLibrary();toast("已重建 "+state.items.size()+" 个项目");});}catch(Exception e){runOnUiThread(()->{if(dead)return;progress.dismiss();trackDocumentDialog(ReaderDialogs.message(this,"修复失败",safeMessage(e),true));});}});}).show();}
    private void permanentDelete(LibraryItem item){
        final String id=item.id;if(!deletingIds.add(id)){toast("这项资料正在删除，请稍候");return;}
        CrashDiagnostics.markStage("删除准备");
        thumbnails.invalidate(id);
        worker.execute(()->{try{
            final Context app=getApplicationContext();
            TrashManager.Deletion.CommitResult cleanup=LibraryDeletion.delete(app,item);
            final String notice=cleanup.cleanupComplete?"已彻底删除":"已删除；清理将在稍后重试";
            final LibraryStore.State ready=LibraryStore.loadFresh(app);
            runOnUiThread(()->{try{if(dead)return;CrashDiagnostics.markStage("删除刷新");applyLibraryState(ready);showLibrary(true);toast(notice);}finally{deletingIds.remove(id);}});
        }catch(Exception e){
            CrashDiagnostics.record(getApplicationContext(),"文档删除失败",e);
            final String message=safeMessage(e);final LibraryStore.State ready=LibraryStore.loadFresh(getApplicationContext());runOnUiThread(()->{try{if(dead)return;CrashDiagnostics.markStage("删除刷新");applyLibraryState(ready);showLibrary(true);trackDocumentDialog(ReaderDialogs.message(this,"删除失败",message,true));}finally{deletingIds.remove(id);}});
        }});
    }
    private String safeMessage(Throwable failure){String message=failure==null?null:failure.getMessage();return message==null||message.trim().isEmpty()?"操作未完成，请检查本机存储后重试。":message;}

    private LibraryItem findDocument(String id){
        for(LibraryItem item:docs)if(item.id.equals(id))return item;
        return null;
    }
    private boolean handleInternalJump(Intent intent){
        if(intent==null||!intent.hasExtra("docId"))return false;
        LibraryItem target=findDocument(intent.getStringExtra("docId"));
        int page=(int)Math.max(0,Math.min(Integer.MAX_VALUE,longExtra(intent,"page",0)));
        long notePageId=longExtra(intent,"notePageId",0);
        setIntent(new Intent(this,MainActivity.class));
        if(target==null||target.isTrashed()){
            toast(target==null?"来源文档已不存在":"来源文档位于最近删除，请先恢复");return true;
        }
        if(target.isNote()){
            target.opened=System.currentTimeMillis();if(!save())return true;
            lastOpenedNoteId=target.id;
            Intent note=new Intent(this,NoteActivity.class).putExtra("id",target.id).putExtra("name",target.name).putExtra("page",page);
            if(notePageId>0)note.putExtra("notePageId",notePageId);
            startActivity(note);NoteMotion.applyActivityTransition(this,true);
        }else open(target,page,null);
        return true;
    }
    private long longExtra(Intent intent,String key,long fallback){if(intent==null||intent.getExtras()==null)return fallback;Object value=intent.getExtras().get(key);if(value instanceof Number)return ((Number)value).longValue();if(value instanceof String)try{return Long.parseLong(((String)value).trim());}catch(NumberFormatException ignored){}return fallback;}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(!initialized||inserting!=null&&!inserting.finished)return;
        final int viewGeneration=generation;final Context app=getApplicationContext();worker.execute(()->{LibraryStore.State ready=LibraryStore.loadFresh(app);runOnUiThread(()->{
            if(dead||viewGeneration!=generation||getIntent()!=intent)return;applyLibraryState(ready);showLibrary();
            if(!handleInternalJump(intent)&&!openSourceIntent(intent))handleIncomingIntent(intent);
        });});}
    private boolean openSourceIntent(Intent intent){
        if(intent==null||!Intent.ACTION_VIEW.equals(intent.getAction())||intent.getData()==null||!"qingyue".equals(intent.getData().getScheme()))return false;
        setIntent(new Intent(this,MainActivity.class));
        try{ReaderSourceLink source=ReaderSourceLink.parse(intent.getDataString());for(LibraryItem doc:docs)if(!doc.isNote()&&doc.id.equals(source.documentId)){
            if(doc.isTrashed()){toast("来源文档位于最近删除，请先恢复");return true;}
            if(source.page>=doc.pages){toast("来源页面已不存在");return true;}
            open(doc,source.page,source);return true;
        }toast("来源文档已不在本机文档库");}catch(IllegalArgumentException invalid){toast("来源链接无效");}return true;
    }
    private void handleIncomingIntent(Intent intent){if(intent==null)return;Uri uri=null;CharSequence shared=null;if(Intent.ACTION_VIEW.equals(intent.getAction()))uri=intent.getData();else if(Intent.ACTION_SEND.equals(intent.getAction())){uri=intent.getParcelableExtra(Intent.EXTRA_STREAM);if(uri==null)shared=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);}if(uri!=null)offerImport(uri);else if(shared!=null&&canStartImport()){String name="分享文字-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmm",Locale.CHINA).format(new Date())+".txt";beginImportOffer(new PendingImportOffer(null,shared.toString(),name,true));}setIntent(new Intent(this,MainActivity.class));}
    private boolean canStartImport(){if(!ensureWritable())return false;if(importSession!=null){toast("已有文档正在导入或写入资料库");return false;}if(!pendingImportOfferId.isEmpty()){toast("请先处理当前导入请求");return false;}return true;}
    private void beginImportOffer(PendingImportOffer offer){String id=UUID.randomUUID().toString();pendingImportOffers.put(id,offer);pendingImportOfferId=id;showPendingImportOffer();}
    private void showPendingImportOffer(){final String id=pendingImportOfferId;final PendingImportOffer offer=pendingImportOffers.get(id);if(offer==null){pendingImportOfferId="";return;}final boolean[] accepted={false};Dialog dialog=DocumentDialogs.importOptions(this,offer.name,offer.convertible,(keep,options)->{accepted[0]=true;pendingImportOffers.remove(id);if(id.equals(pendingImportOfferId))pendingImportOfferId="";if(!canStartImport())return;if(offer.uri!=null)attachImport(ImportCoordinator.startUri(getApplicationContext(),offer.uri,keep,options));else attachImport(ImportCoordinator.startText(getApplicationContext(),offer.text,offer.name,keep,options));});documentDialog=dialog;dialog.setOnDismissListener(v->{if(documentDialog==dialog)documentDialog=null;if(!accepted[0]&&!dead){pendingImportOffers.remove(id);if(id.equals(pendingImportOfferId))pendingImportOfferId="";}});}
    private void resumeNewestImport(){for(ImportSession session:ImportCoordinator.sessions()){attachImport(session);return;}}
    private void attachImport(ImportSession session){if(importSession==session){if(session!=null)session.attach(importListener);return;}if(importSession!=null)importSession.detach(importListener);dismissImportDialog();importSession=session;if(session!=null)session.attach(importListener);}
    private void importChanged(ImportSession session,ImportSession.Snapshot snapshot){if(dead||session!=importSession)return;if(snapshot.phase==ImportSession.Phase.READY){ImportSession.Claim claim=session.claim();if(claim!=null)commitImport(claim);return;}if(snapshot.phase==ImportSession.Phase.COMPLETED){dismissImportDialog();ImportCoordinator.forget(session.id());importSession=null;requestLibraryReload("");toast(snapshot.completionMessage.isEmpty()?"导入成功":snapshot.completionMessage);return;}if(snapshot.phase==ImportSession.Phase.FAILED||snapshot.phase==ImportSession.Phase.CANCELED){dismissImportDialog();ImportCoordinator.forget(session.id());importSession=null;if(snapshot.phase==ImportSession.Phase.FAILED)trackDocumentDialog(ReaderDialogs.message(this,"导入失败",snapshot.error.isEmpty()?snapshot.message:snapshot.error,true));else toast("已取消导入");return;}showImportProgress(session,snapshot);}
    private void showImportProgress(ImportSession session,ImportSession.Snapshot snapshot){if(importDialog==null)importDialog=DocumentDialogs.task(this,"正在导入",snapshot.message,session::cancel);String stage;switch(snapshot.phase){case COPYING:stage="复制到本机";break;case EXTRACTING:stage="提取文字";break;case CONVERTING:stage="生成阅读页面";break;case VALIDATING:stage="校验文档";break;case CLAIMED:stage="写入资料库";break;default:stage="准备导入";}String detail=snapshot.message;if(snapshot.unit==ImportSession.Unit.BYTES&&snapshot.completed>0)detail+=" · "+size(snapshot.completed);else if(snapshot.unit==ImportSession.Unit.PAGES&&snapshot.completed>0)detail+=" · "+snapshot.completed+" 页";importDialog.setCancellationEnabled(snapshot.phase!=ImportSession.Phase.CLAIMED);importDialog.update(stage,detail,snapshot.percent());}
    private void dismissImportDialog(){if(importDialog!=null){importDialog.dismiss();importDialog=null;}}
    private void commitImport(ImportSession.Claim claim){showImportProgress(importSession,importSession.snapshot());final Context app=getApplicationContext();worker.execute(()->{synchronized(BackupManager.TRANSACTION_LOCK){final ArrayList<File> created=new ArrayList<>();final String[] completion={"导入成功"};try{ImportSession.Result result=claim.result;LibraryStore.mutate(app,items->{LibraryItem duplicate=null;for(LibraryItem old:items)if(!old.isNote()&&!result.hash.isEmpty()&&result.hash.equalsIgnoreCase(old.hash)){File oldPdf=new File(app.getFilesDir(),old.id+".pdf");if(!oldPdf.exists()||readablePdf(oldPdf)){duplicate=old;break;}}long now=System.currentTimeMillis();if(duplicate!=null){File existing=new File(app.getFilesDir(),duplicate.id+".pdf");boolean repaired=!existing.isFile();if(repaired){copyFile(result.pdf,existing);created.add(existing);duplicate.pages=result.pages;duplicate.page=Math.max(0,Math.min(duplicate.page,result.pages-1));duplicate.size=result.size;duplicate.format=result.format;duplicate.modified=now;}if(result.originalAttachment!=null&&duplicate.attachment.isEmpty()){String safe=safeAttachmentName(result.originalAttachmentName);File dir=new File(LibraryStore.attachmentsDirectory(app),duplicate.id);
                // An existing PDF may already own a pdf-images directory. Roll back only the new source file.
                File original=new File(dir,safe);copyFile(result.originalAttachment,original);created.add(original);duplicate.attachment=duplicate.id+"/"+safe;duplicate.originalName=result.originalAttachmentName;}boolean restored=duplicate.isTrashed();if(restored)TrashManager.restore(duplicate,now);completion[0]=restored?"文档已存在，已从最近删除恢复":repaired?"已修复缺失的文档原文":"文档已存在";return;}String id=result.id;File finalPdf=new File(app.getFilesDir(),id+".pdf");if(finalPdf.exists())throw new IOException("导入编号冲突，请重试");copyFile(result.pdf,finalPdf);created.add(finalPdf);String attachment="";if(result.originalAttachment!=null){String safe=safeAttachmentName(result.originalAttachmentName);File dir=new File(LibraryStore.attachmentsDirectory(app),id);if(dir.exists()||!dir.mkdirs())throw new IOException("无法保存原文件附件");created.add(dir);File original=new File(dir,safe);copyFile(result.originalAttachment,original);attachment=id+"/"+safe;}LibraryItem item=new LibraryItem();item.id=id;item.name=result.name;item.originalName=result.originalAttachmentName.isEmpty()?result.name:result.originalAttachmentName;item.hash=result.hash;item.pages=result.pages;item.page=0;item.size=result.size;item.format=result.format;item.created=item.modified=item.opened=now;item.attachment=attachment;items.add(item);});claim.complete(completion[0]);}catch(Exception failure){boolean rolledBack=true;for(int i=created.size()-1;i>=0;i--)rolledBack&=deleteTreeQuietly(created.get(i));String message=safeMessage(failure)+(rolledBack?"":"；部分新文件未能清理，请使用扫描修复检查");claim.fail(message);}}});}
    private boolean readablePdf(File value){try(ParcelFileDescriptor descriptor=ParcelFileDescriptor.open(value,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(descriptor)){return renderer.getPageCount()>0;}catch(Exception|LinkageError ignored){return false;}}
    private void copyFile(File source,File target)throws IOException{
        if(!source.isFile()||source.length()>200L*1024*1024)throw new IOException("导入暂存文件无效或超过 200 MB");
        File parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("无法创建目标目录");
        // Import staging and the library live under the same app-private filesDir. The prepared
        // file is already durable; rename keeps the index lock free of a long copy and fsync.
        if(target.exists()||!source.renameTo(target))throw new IOException("无法提交 "+target.getName());
    }
    private String safeAttachmentName(String value){String name=value==null?"original.bin":value.replace('\\','_').replace('/','_').replace(':','_').trim();if(name.isEmpty())name="original.bin";if(name.length()>120)name=name.substring(name.length()-120);if(name.equals(".")||name.equals("..")||name.equalsIgnoreCase("pdf-images"))name="original.bin";return name;}
    private boolean deleteTreeQuietly(File file){if(file==null||!file.exists())return true;boolean success=true;if(file.isDirectory()){File[] children=file.listFiles();if(children==null)success=false;else for(File child:children)success&=deleteTreeQuietly(child);}return file.delete()&&success;}

    private final class LibraryListAdapter extends BaseAdapter {
        private final ListView ownerList;
        private final boolean showingTrash;
        private final ArrayList<RowHolder> rows=new ArrayList<>();
        private List<LibraryItem> snapshot=Collections.emptyList();
        private boolean disposed,hasLibraryItems;
        LibraryListAdapter(ListView ownerList,boolean showingTrash){this.ownerList=ownerList;this.showingTrash=showingTrash;}
        void publish(List<LibraryItem> items,boolean hasItems){
            if(disposed)return;
            snapshot=new ArrayList<>(items);
            hasLibraryItems=hasItems;
            notifyDataSetChanged();
        }
        void dispose(){
            if(disposed)return;
            disposed=true;
            android.widget.ListAdapter attached=ownerList.getAdapter();
            if(attached==this||(attached instanceof android.widget.WrapperListAdapter &&
                    ((android.widget.WrapperListAdapter)attached).getWrappedAdapter()==this))ownerList.setAdapter(null);
            snapshot=Collections.emptyList();
            for(RowHolder holder:rows){if(holder.token!=null){holder.token.cancel();holder.token=null;}holder.image.setImageDrawable(null);}
            rows.clear();
        }
        @Override public int getCount(){return disposed?0:snapshot.isEmpty()&&visibleFolderCount>0?0:Math.max(1,snapshot.size());}
        @Override public LibraryItem getItem(int position){return disposed||position<0||position>=snapshot.size()?null:snapshot.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public boolean isEnabled(int position){return getItem(position)!=null;}
        @Override public View getView(int position,View recycled,ViewGroup parent){
            LibraryItem item=getItem(position);if(item==null){if(recycled!=null&&recycled.getTag() instanceof RowHolder){RowHolder old=(RowHolder)recycled.getTag();if(old.token!=null)old.token.cancel();}return emptyRow();}
            RowHolder holder;if(recycled==null||!(recycled.getTag() instanceof RowHolder)){holder=createRow();recycled=holder.card;recycled.setTag(holder);}else holder=(RowHolder)recycled.getTag();
            bindRow(holder,item);return recycled;
        }
        private View emptyRow(){LinearLayout empty=column();empty.setGravity(Gravity.CENTER);empty.setPadding(dp(16),dp(28),dp(16),dp(34));FolderArtView art=new FolderArtView(MainActivity.this);empty.addView(art,new LinearLayout.LayoutParams(dp(82),dp(82)));space(empty,9);TextView title=text(showingTrash?"最近删除是空的":!hasLibraryItems?"从一份文档或一本笔记开始":"没有匹配的资料",17,INK);title.setGravity(Gravity.CENTER);empty.addView(title);space(empty,6);TextView hint=text(showingTrash?"移入最近删除的资料会显示在这里":!hasLibraryItems?"点击上方“新建笔记”或“导入”":"试试清除筛选或更换关键词",12,MUTED);hint.setGravity(Gravity.CENTER);empty.addView(hint);return empty;}
        private RowHolder createRow(){RowHolder h=new RowHolder();rows.add(h);h.card=row();h.card.setPadding(dp(11),dp(AppColors.isClassic()?11:8),dp(7),dp(AppColors.isClassic()?11:8));
            h.coverFrame=new FrameLayout(MainActivity.this);h.image=new ImageView(MainActivity.this);h.image.setScaleType(ImageView.ScaleType.CENTER_CROP);h.image.setVisibility(View.GONE);h.coverFrame.addView(h.image,new FrameLayout.LayoutParams(-1,-1));h.fallback=text("PDF",13,ACCENT);h.fallback.setGravity(Gravity.CENTER);h.fallback.setTypeface(null,1);h.fallback.setBackground(AppColors.isClassic()?new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xffffeddd,0xffffd0aa}):shape(AppColors.SOFT,10));h.coverFrame.addView(h.fallback,new FrameLayout.LayoutParams(-1,-1));h.card.addView(h.coverFrame,new LinearLayout.LayoutParams(dp(AppColors.isClassic()?64:48),dp(AppColors.isClassic()?84:66)));
            LinearLayout copy=column();copy.setPadding(dp(13),dp(1),dp(8),0);h.title=text("",16,INK);h.title.setTypeface(null,1);h.title.setMaxLines(2);h.title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(h.title);space(copy,2);h.meta=text("",13,MUTED);h.meta.setSingleLine(true);h.meta.setEllipsize(TextUtils.TruncateAt.END);copy.addView(h.meta);space(copy,2);h.detail=text("",13,ACCENT);h.detail.setSingleLine(true);h.detail.setEllipsize(TextUtils.TruncateAt.END);copy.addView(h.detail);space(copy,2);h.tags=text("",12,MUTED);h.tags.setSingleLine(true);h.tags.setEllipsize(TextUtils.TruncateAt.END);copy.addView(h.tags);h.card.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
            h.more=icon("more","管理文档",v->{});h.more.setBackground(shape(AppColors.isClassic()?AppColors.SOFT:Color.TRANSPARENT,12));h.card.addView(h.more,new LinearLayout.LayoutParams(dp(48),dp(48)));return h;}
        private void bindRow(RowHolder h,LibraryItem item){if(h.token!=null)h.token.cancel();h.boundId=item.id;h.image.setImageDrawable(null);h.image.setVisibility(View.GONE);h.fallback.setVisibility(View.VISIBLE);h.fallback.setText(item.isNote()?"笔记":item.format);
            boolean selected=selectedIds.contains(item.id);GradientDrawable background=shape(selected?(AppColors.isClassic()?0xffffead8:AppColors.SOFT):AppColors.SURFACE,AppColors.isClassic()?19:15);background.setStroke(dp(selected?2:1),selected?AppColors.ACCENT:AppColors.isClassic()?0x60efdcc9:AppColors.BORDER);h.card.setBackground(background);h.card.setContentDescription((selected?"已选择，":"")+item.name+"，"+metadata(item));
            h.title.setText((item.favorite?"★ ":"")+item.name);h.meta.setText(metadata(item));
            if(item.isTrashed())h.detail.setText("删除于 "+formatTime(item.trashedAt));else h.detail.setText(item.isNote()?"继续记录 · 修改于 "+formatTime(item.modified):"继续阅读 · 第 "+(item.page+1)+" 页");
            StringBuilder labels=new StringBuilder();for(int i=0;i<Math.min(2,item.tags.size());i++){if(labels.length()>0)labels.append("  ·  ");labels.append('#').append(item.tags.get(i));}if(item.tags.size()>2)labels.append("  +").append(item.tags.size()-2);h.tags.setText(labels.length()==0?(item.attachment.isEmpty()?"本机资料":"已保留原文件附件"):labels.toString());
            h.tags.setVisibility(!AppColors.isClassic()&&labels.length()==0&&item.attachment.isEmpty()?View.GONE:View.VISIBLE);
            h.more.setContentDescription(item.isTrashed()?"管理最近删除的 "+item.name:"管理 "+item.name);h.more.setOnClickListener(v->manage(item));h.card.setOnClickListener(v->{if(batchMode&&!trashMode){toggleSelected(item);}else if(item.isTrashed())manage(item);else open(item);});h.card.setOnLongClickListener(v->{if(trashMode)return false;batchMode=true;selectedIds.add(item.id);populate();return true;});
            h.token=thumbnails.request(item,dp(64),dp(84),(token,bitmap)->{if(libraryAdapter!=this||h.token!=token||token.isCancelled()||!item.id.equals(h.boundId))return;if(bitmap!=null){h.image.setImageBitmap(bitmap);h.image.setVisibility(View.VISIBLE);h.fallback.setVisibility(View.GONE);}});
        }
    }
    private void toggleSelected(LibraryItem item){if(!selectedIds.remove(item.id))selectedIds.add(item.id);populate();}
    private String formatTime(long time){if(time<=0)return "未知";return new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(time));}
    private static final class RowHolder {LinearLayout card;FrameLayout coverFrame;ImageView image;TextView fallback,title,meta,detail,tags;IconButton more;String boundId;LibraryThumbnailLoader.Token token;}
    private void manage(LibraryItem d) {
        if(d.isTrashed()){
            final LibraryItem confirmed=d.copy();
            trackDocumentDialog(DocumentDialogs.trashActions(this,d.name,d.trashedAt,()->{if(!ensureWritable())return;TrashManager.restore(d,System.currentTimeMillis());save();showLibrary();},()->trackDocumentDialog(DocumentDialogs.confirmPermanent(this,confirmed.name,()->permanentDelete(confirmed)))));
            return;
        }
        trackDocumentDialog(DocumentDialogs.libraryActions(this,d.name,metadata(d),d.page+1,d.pages,d.isNote(),d.format,d.favorite,d.folder,d.tags,
            ()->open(d),
            ()->trackDocumentDialog(DocumentDialogs.rename(this,d.name,name->{if(!ensureWritable())return;d.name=name;d.modified=System.currentTimeMillis();save();populate();})),
            ()->new AlertDialog.Builder(this).setTitle("整理资料").setItems(new String[]{"移动到文件夹","编辑文件夹名称与标签"},(dialog,which)->{
                if(which==0)chooseDocumentFolder(Collections.singletonList(d));
                else trackDocumentDialog(DocumentDialogs.organize(this,d.folder,d.tags,(folder,tags)->{if(!ensureWritable())return;assignLegacyFolderName(d,folder);d.tags.clear();d.tags.addAll(LibraryItem.cleanedTags(tags));d.modified=System.currentTimeMillis();save();showLibrary();}));
            }).show(),
            ()->{if(!ensureWritable())return;d.favorite=!d.favorite;d.modified=System.currentTimeMillis();save();populate();},
            ()->{if(!ensureWritable())return;CrashDiagnostics.markStage("删除准备");thumbnails.invalidate(d.id);TrashManager.moveToTrash(d,System.currentTimeMillis());selectedIds.remove(d.id);if(save())showLibrary(true);}));
    }
    private void trackDocumentDialog(Dialog dialog){documentDialog=dialog;dialog.setOnDismissListener(v->{if(documentDialog==dialog)documentDialog=null;});}
    private IconButton icon(String kind,String label,View.OnClickListener action){
        IconButton b=new IconButton(this,kind,label);b.setOnClickListener(action);return b;
    }
    private void addIcon(LinearLayout row,IconButton button){row.addView(button,new LinearLayout.LayoutParams(UiMetrics.touch(this),UiMetrics.touch(this)));}
    private void open(LibraryItem item){open(item,-1,null);}
    private void open(LibraryItem item,int page,ReaderSourceLink excerpt) {
        if(item==null||item.isTrashed())return;
        captureLibraryAnchor();
        if(inserting!=null&&!inserting.finished&&!item.isNote()){toast("正在插入页面，请稍候");return;}
        if(page>=0&&current!=null&&current.id.equals(item.id)&&pdfView!=null){
            int target=Math.max(0,Math.min(page,current.pages-1));
            if(excerpt==null)pdfView.jumpTo(target);else pdfView.jumpToSource(target,excerpt);
            return;
        }
        if(study!=null&&!study.flush())return;
        if(current!=null)flushPageSave();
        final LibraryItem d=findDocument(item.id);
        if(d==null||d.isTrashed())return;
        if(d.isNote()){
            final Context app=getApplicationContext();
            long opened=System.currentTimeMillis();lastOpenedNoteId=d.id;
            worker.execute(()->{
                try{
                    LibraryStore.mutate(app,items->{
                        for(LibraryItem note:items)if(d.id.equals(note.id)&&note.isNote()&&!note.isTrashed()){
                            note.opened=Math.max(note.opened,opened);return;
                        }
                    });
                }catch(IOException|RuntimeException failure){
                    runOnUiThread(()->{if(!dead)toast("未能更新最近打开时间");});
                }
            });
            startActivity(new Intent(this,NoteActivity.class).putExtra("id",d.id).putExtra("name",d.name));
            NoteMotion.applyActivityTransition(this,true);
            return;
        }
        generation++;releaseView();current=d;readerQuery="";headerCollapsed=false;
        requestedPage=page<0?d.page:Math.max(0,Math.min(page,d.pages-1));
        PdfInsertJob retained=INSERTIONS.get(d.id);
        if(retained!=null){attachInsertion(retained);return;}
        pdfOpening=true;showReaderWait("正在打开文档…","正在准备页面与批注");
        final int openingGeneration=generation;final Context app=getApplicationContext();
        worker.execute(()->{
            DocumentEditLease acquired=null;Throwable failure=null;
            LibraryStore.State refreshed=null;
            try{
                acquired=DocumentEditLease.acquire(app,d.id);
                refreshed=LibraryStore.mutate(app,items->{
                    for(LibraryItem doc:items)if(doc.id.equals(d.id)&&!doc.isNote()&&!doc.isTrashed()){
                        doc.opened=System.currentTimeMillis();
                        if(page>=0)doc.page=Math.max(0,Math.min(page,doc.pages-1));
                        return;
                    }
                    throw new IOException("文档已从资料库移除");
                });
            }catch(IOException|RuntimeException problem){
                if(acquired!=null){acquired.close();acquired=null;}
                failure=problem;
            }
            final DocumentEditLease ready=acquired;final Throwable problem=failure;
            final LibraryStore.State opened=refreshed;
            runOnUiThread(()->{
                if(dead||generation!=openingGeneration||current==null||!current.id.equals(d.id)){if(ready!=null)ready.close();return;}
                pdfOpening=false;
                if(problem!=null){showReaderOpenFailure(safeMessage(problem));return;}
                editLease=ready;applyLibraryState(opened);
                requestedPage=current.page;
                buildReader(current,page>=0,excerpt);
            });
        });
    }
    private void buildReader(LibraryItem d,boolean explicitPage,ReaderSourceLink excerpt){
        CrashDiagnostics.markStage("阅读器");setupRoot();final String openId=d.id;final int openGeneration=generation;
        LinearLayout header=row();header.setPadding(dp(8),dp(AppColors.isClassic()?3:9),dp(8),dp(AppColors.isClassic()?3:9));header.setBackgroundColor(AppColors.isClassic()?AppColors.SURFACE:AppColors.BACKGROUND);
        addIcon(header,icon("back","返回文档库",v->showLibrary()));
        LinearLayout titles=column();titles.setPadding(dp(6),0,0,0);
        TextView title=text(d.name,15,INK);title.setTypeface(null,1);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);titles.addView(title);
        readerStatus=text("准备文档…",10,MUTED);readerStatus.setSingleLine(true);readerStatus.setEllipsize(TextUtils.TruncateAt.END);
        readerStatus.setOnClickListener(v->{
            if(pdfView==null)return;
            if(pdfView.isPickingColor())pdfView.cancelColorPick();
            else if(readerActions==null||!readerActions.retryMetadata())pdfView.retry();
        });
        titles.addView(readerStatus);
        header.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        TextView pair=text("边读边记",14,AppColors.ACCENT_DARK);
        pair.setSingleLine(true);pair.setGravity(Gravity.CENTER);pair.setPadding(dp(10),0,dp(10),0);
        pair.setBackground(shape(AppColors.SOFT,12));
        header.addView(pair,new LinearLayout.LayoutParams(-2,dp(48)));
        addIcon(header,icon("more","更多操作与设置",v->readerMenu()));readerHeader=header;
        FrameLayout stage=new FrameLayout(this);
        readerBody=column();readerChromeSpacer=new View(this);readerBody.addView(readerChromeSpacer,new LinearLayout.LayoutParams(-1,0));
        stage.addView(readerBody,new FrameLayout.LayoutParams(-1,-1));
        readerChrome=column();readerChrome.setBackgroundColor(AppColors.SURFACE);readerChrome.setClickable(true);
        readerChrome.addView(header);readerStrips=column();readerChrome.addView(readerStrips,new LinearLayout.LayoutParams(-1,-2));
        stage.addView(readerChrome,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        study=new StudyWorkspace(this,d,worker,stage,pair,new StudyWorkspace.Host(){
            @Override public void readingMode(){
                pdfToolsExpanded=false;selectInkMode(0);updatePdfEditStrip();setHeaderCollapsed(false);
            }
            @Override public void libraryChanged(String id){
                if(dead)return;
                requestLibraryReload(id);deliverStudyImage();
            }
            @Override public void jump(ReaderSourceLink link){
                LibraryItem source=findDocument(link.documentId);
                if(source==null||source.isTrashed()){toast("来源文档不存在或已移入最近删除");return;}
                open(source,link.page,link);
            }
            @Override public ReaderSourceLink currentSource(){return readerActions.currentSource();}
            @Override public void imagePicker(String id,String page,boolean files){
                if(studyImageNote!=null)return;
                studyImageNote=id;studyImagePage=page;
                if(!NoteImageImport.open(MainActivity.this,STUDY_IMAGE,files)){
                    studyImageNote=studyImagePage=null;
                    toast("设备没有可用的相册或文件选择器");
                }
            }
        });
        root.addView(study,new LinearLayout.LayoutParams(-1,0,1));
        readerStrips.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(view==readerStrips&&bottom-top!=oldBottom-oldTop)reserveReaderChrome();
        });
        header.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(bottom-top!=oldBottom-oldTop&&readerHeader==view)placeReaderChrome(false);
        });
        annotationTools();
        FrameLayout canvas=new FrameLayout(this);
        pdfView=new PdfReaderView(this,file(d),getFilesDir(),d.id,d.pages,d.page,worker,new PdfReaderView.Host(){
            @Override public void changed(int page){if(dead||generation!=openGeneration||current==null||!openId.equals(current.id))return;requestedPage=page;if(pdfPageSidebar!=null)pdfPageSidebar.setCurrentPage(page);if(current.page!=page){current.page=page;schedulePageSave();}updateInkTools();}
            @Override public void error(String message){if(!dead)toast(message);}
            @Override public void photosChanged(java.util.List<ReaderDocument.Photo> photos){
                if(!dead&&generation==openGeneration&&pdfPageSidebar!=null)pdfPageSidebar.setPhotos(photos);
            }
            @Override public void eraserFinished(){
                if(!dead&&generation==openGeneration&&(inkMode==3||inkMode==4)&&InkOptions.returnPen(gesturePreferences))selectInkMode(lastPenMode);
            }
            @Override public void colorPicked(int picked){if(dead||current==null||!openId.equals(current.id))return;if(ToolPreferences.pdfToolName(inkMode)==null)selectInkMode(1);inkColor=picked;rememberColor();applyTool();toast("已提取 "+hex(inkColor));}
            @Override public void readingScrolled(){if(!dead&&current!=null&&openId.equals(current.id))setHeaderCollapsed(true);}
            @Override public void inkSaved(String documentId,long modifiedAtMillis){try{if(!LibraryStore.touchModified(getApplicationContext(),documentId,modifiedAtMillis))return;runOnUiThread(()->{if(dead)return;for(LibraryItem item:docs)if(item.id.equals(documentId)){item.modified=Math.max(item.modified,modifiedAtMillis);break;}if(thumbnails!=null)thumbnails.invalidate(documentId);});}catch(IOException failure){runOnUiThread(()->{if(!dead)toast("批注已保存，但资料库修改时间暂未更新");});}}
        });
        InkOptions.bind(pdfView);
        pdfView.setNightPageDisplay(UiDisplayMode.nightPage(this));
        readerActions=new ReaderActions(this,pdfView,file(d),getFilesDir(),d.id,d.name,d.pages);
        readerActions.onMetadataStatus(this::updateInkTools);
        pdfSelection=new PdfSelectionTools(this,pdfView,readerActions.transfer,new PdfSelectionTools.Host(){
            public void dialog(Dialog dialog){trackReaderDialog(dialog);}
            public void lasso(){selectInkMode(PdfReaderView.TOOL_LASSO);}
            public int color(){return inkColor;}
        });
        readerActions.setPageInsertion(this::showPdfInsertionOptions);
        readerActions.setTextPicker(this::choosePdfTextFile);
        readerActions.setSourceConsumer(this::sendSourceToNote);
        readerActions.setAdvancedToolSelection(tool->{if(pdfView!=null&&current!=null&&current.id.equals(openId)){selectInkMode(tool);if(tool==4)penSettings(tool,colorButton);}});
        applyReaderUndoGesture();
        pdfView.setHorizontalPaging(horizontalPaging);
        restoreReaderViewport(d,explicitPage);
        if(excerpt!=null)pdfView.jumpToSource(d.page,excerpt);
        canvas.addView(pdfView,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout pager=row();pager.setPadding(dp(4),dp(AppColors.isClassic()?0:5),dp(4),dp(AppColors.isClassic()?0:5));pager.setBackground(shape(AppColors.SURFACE,AppColors.isClassic()?24:16));pager.setElevation(dp(AppColors.isClassic()?4:1));
        prev=icon("up","上一页，也可向右滑动",v->render(requestedPage-1));next=icon("down","下一页，也可向左滑动",v->render(requestedPage+1));addIcon(pager,prev);
        pageLabel=text((d.page+1)+" / "+d.pages,12,INK);pageLabel.setGravity(Gravity.CENTER);pageLabel.setMinWidth(dp(60));pageLabel.setPadding(dp(8),0,dp(8),0);pageLabel.setContentDescription("当前页码，点击跳页");pageLabel.setOnClickListener(v->jump());pager.addView(pageLabel,new LinearLayout.LayoutParams(-2,dp(48)));addIcon(pager,next);
        if(AppColors.isClassic()){FrameLayout.LayoutParams overlay=new FrameLayout.LayoutParams(-2,dp(48),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);overlay.bottomMargin=dp(12);canvas.addView(pager,overlay);}
        else{pageLabel.setTextColor(ACCENT);pageLabel.setTextSize(14);pageLabel.setMinWidth(dp(112));pageLabel.setBackground(shape(AppColors.SOFT,12));prev.setRotation(-90);next.setRotation(-90);pager.setGravity(Gravity.CENTER);}
        pdfPagesExpanded=getPreferences(0).getBoolean("pdfPagesExpanded",true);
        pdfReadingBody=row();pdfReadingBody.setGravity(Gravity.TOP);
        pdfPageSidebar=new PdfPageSidebar(this,file(d),d.id,d.pages,d.page,page->{if(pdfView!=null&&current!=null&&openId.equals(current.id))pdfView.jumpTo(page);},this::showPdfInsertionOptions,()->{if(readerActions!=null)readerActions.showNavigator();},this::showPdfPageManager,()->setPdfSidebarExpanded(false));
        pdfReadingBody.addView(pdfPageSidebar,new LinearLayout.LayoutParams(dp(112),-1));pdfReadingBody.addView(canvas,new LinearLayout.LayoutParams(0,-1,1));readerBody.addView(pdfReadingBody,new LinearLayout.LayoutParams(-1,0,1));
        pdfReadingBody.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->updatePdfSidebar());updatePdfSidebar();
        if(!AppColors.isClassic()){
            LinearLayout footerRow=row();footerRow.addView(pager,new LinearLayout.LayoutParams(0,-1,1));
            LinearLayout.LayoutParams footer=new LinearLayout.LayoutParams(-1,dp(60));footer.setMargins(dp(12),dp(5),dp(12),dp(8));readerBody.addView(footerRow,footer);
        }
        if(pendingStudy!=null&&openId.equals(pendingStudy.getString("pdf"))){
            pdfToolsExpanded=pendingStudy.getBoolean("annotate",false);
            inkMode=pdfToolsExpanded?pendingStudy.getInt("pdfTool",0):0;
            inkColor=pendingStudy.getInt("pdfColor",inkColor);updatePdfEditStrip();
        }
        applyTool();updatePagingControls();updateInkTools();setHeaderCollapsed(headerCollapsed);animateScreenChrome();
        study.restore(pendingStudy,retainedStudy);pendingStudy=null;retainedStudy=null;
        resumePdfText();drainPickerResult();
    }
    private void showReaderWait(String title,String detail){
        setupRoot();LinearLayout waiting=column();waiting.setGravity(Gravity.CENTER);waiting.setPadding(dp(28),dp(24),dp(28),dp(24));
        ProgressBar spinner=new ProgressBar(this);waiting.addView(spinner,new LinearLayout.LayoutParams(dp(40),dp(40)));space(waiting,20);
        TextView heading=text(title,18,INK);heading.setGravity(Gravity.CENTER);waiting.addView(heading);space(waiting,12);
        TextView hint=text(detail,14,MUTED);hint.setGravity(Gravity.CENTER);waiting.addView(hint);root.addView(waiting,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void showReaderOpenFailure(String message){
        if(readerPickerPending())clearPickerResult();
        setupRoot();LinearLayout panel=column();panel.setPadding(dp(24),dp(24),dp(24),dp(24));panel.addView(text("文档暂时无法打开",18,INK));space(panel,12);panel.addView(text(message,14,MUTED));space(panel,20);
        Button back=button("返回资料库",false);back.setOnClickListener(v->showLibrary());panel.addView(back);root.addView(panel);
    }
    private void showPdfInsertionOptions(int page){
        if(dead||current==null||pdfView==null||readerActions==null||inserting!=null)return;
        if(readerActions.editingFiles()){toast("图片正在处理，请稍后再加页");return;}
        if(readerActions.exporting()){toast("正在导出，请完成或取消导出后再插入页面");return;}
        final LibraryItem doc=current;final PdfReaderView target=pdfView;final int count=doc.pages;
        if(page<0||page>=count)return;target.pause();dismissToolPopup();closeReaderDialog();
        trackReaderDialog(PageInsertionDialog.show(this,page,count,index->{
            if(!ownsReader(doc)||pdfView!=target||current.pages!=count)return;
            if(readerActions==null||readerActions.exporting()){toast("正在导出，请稍后再插入页面");return;}
            try{beginPdfChange(doc,PdfPagePlan.insert(count,index));}
            catch(IOException e){toast(safeMessage(e));}
        }));
    }
    private void showPdfPageManager(){
        if(dead||current==null||pdfView==null||readerActions==null||inserting!=null)return;
        if(readerActions.editingFiles()||readerActions.exporting()){toast("请等待图片插入或导出完成");return;}
        final LibraryItem doc=current;
        final PdfReaderView target=pdfView;
        target.pause();dismissToolPopup();closeReaderDialog();
        PdfManagedPages pages=new PdfManagedPages(this,file(doc),doc.id,doc.pages,target,readerActions.metadata(),plan->{
            if(pdfView==target&&ownsReader(doc))beginPdfChange(doc,plan);
        });
        trackReaderDialog(NotePageManager.open(this,pages,false));
    }
    private void beginPdfChange(LibraryItem doc,PdfPagePlan plan){
        if(inserting!=null||!ownsReader(doc)||pdfView==null||readerActions==null||doc.pages!=plan.before())return;
        if(readerActions.editingFiles()||readerActions.exporting()){toast("请等待图片插入或导出完成");return;}
        if(study!=null){
            if(!study.flush())return;
            Bundle state=new Bundle();study.store(state);pendingStudy=state.getBundle("study");
        }
        final PdfInsertJob job=new PdfInsertJob(doc.id,pdfView.page(),plan);
        PdfInsertJob running=INSERTIONS.putIfAbsent(doc.id,job);
        if(running!=null){toast("这份文档正在调整页面，请稍候");return;}
        flushPageSave();generation++;releaseView();pdfOpening=false;attachInsertion(job);
        final Context app=getApplicationContext();
        worker.execute(()->{
            try{job.result=PdfPageInsertion.edit(app,job.documentId,job.plan);}
            catch(IOException|RuntimeException|OutOfMemoryError problem){job.failure=problem;}
            finally{job.finished=true;new Handler(Looper.getMainLooper()).post(()->{MainActivity owner=job.owner.get();if(owner!=null)owner.finishPdfInsertion(job);});}
        });
    }
    private void attachInsertion(PdfInsertJob job){
        inserting=job;job.owner=new java.lang.ref.WeakReference<>(this);
        if(job.finished){finishPdfInsertion(job);return;}
        showReaderWait("正在"+job.plan.description()+"…","正在同步批注和书签。大文档处理可能需要一些时间，请稍候。");
    }
    private void finishPdfInsertion(PdfInsertJob job){
        if(dead||!job.finished||inserting!=job||current==null||!job.documentId.equals(current.id))return;
        inserting=null;INSERTIONS.remove(job.documentId,job);job.owner=new java.lang.ref.WeakReference<>(null);
        if(thumbnails!=null)thumbnails.invalidate(job.documentId);
        pageSavePending=false;pageSaveHandler.removeCallbacks(pendingPageSave);
        final int viewGeneration=generation;final String id=job.result==null?job.documentId:job.result.documentId;
        worker.execute(()->{LibraryStore.State ready=LibraryStore.loadFresh(getApplicationContext());runOnUiThread(()->{
            if(dead||generation!=viewGeneration||current==null||!job.documentId.equals(current.id))return;
            applyLibraryState(ready);LibraryItem updated=null;
            for(LibraryItem item:docs)if(id.equals(item.id)&&!item.isTrashed()){updated=item;break;}
            if(updated==null){current=null;showLibrary();toast("文档状态已变化，请在资料库重新打开");return;}
            updated.page=Math.max(0,Math.min(updated.pages-1,job.result==null?job.oldPage:job.result.insertedPage));
            open(updated,updated.page,null);toast(job.failure==null?"已"+job.plan.description()+" · 当前第 "+(updated.page+1)+" 页":safeMessage(job.failure));
        });});
    }
    private static final int[] PDF_QUICK_MODES = {1,10,11,2,4,0,5,6,7,8,9,3};
    private void annotationTools(){
        LinearLayout toolbar=row();
        toolbar.setPadding(0,dp(2),0,dp(2));
        int height = AppColors.isClassic() ? 48 : Math.max(62,
                35 + (int)Math.ceil(UiMetrics.sp(this,16)/getResources().getDisplayMetrics().density));
        inkButtons.clear();
        String[] kinds={"pen","ballpoint","pencil","marker","eraser","hand","lasso","line","rectangle","circle","arrow","wholeEraser"};
        String[] captions={"钢笔","圆珠笔","铅笔","荧光笔","橡皮","移动","套索","直线","矩形","圆形","箭头","整笔擦"};
        String[] labels={"钢笔，再次点击调节","圆珠笔，再次点击调节","铅笔，再次点击调节",
                "荧光笔，再次点击调节","局部橡皮，再次点击调节","浏览或手指滚动","套索选择，点按两次设置自由或矩形套索","直线","矩形","圆形","箭头","整笔擦除"};
        int[] quickModes=PDF_QUICK_MODES;
        for(int i=0;i<kinds.length;i++){final int mode=quickModes[i];IconButton b=icon(mode==3?"eraser":kinds[i],labels[i],v->{
            if(inkMode==mode&&mode==PdfReaderView.TOOL_LASSO&&pdfSelection!=null){pdfSelection.options();return;}
            if(inkMode==mode&&mode!=0&&mode!=5){penSettings(mode,v);return;}v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);selectInkMode(mode);
        });inkButtons.add(b);
            b.addTool(toolbar,captions[i],height);
        }
        colorButton=icon("color","笔迹颜色与调色盘",v -> {
            if (ToolPreferences.pdfToolName(inkMode)==null) selectInkMode(1);
            penSettings(inkMode,v);
        });
        colorButton.addTool(toolbar,"颜色",height);
        icon("width","调整笔迹粗细",v -> {
            if (ToolPreferences.pdfToolName(inkMode)==null && inkMode!=4 && inkMode!=3) selectInkMode(1);
            penSettings(inkMode,v);
        }).addTool(toolbar,"粗细",height);
        pdfImageButton=icon("image",NoteImageImport.LABEL,v->pickPdfImage(false));
        pdfImageButton.addTool(toolbar,"相册",height);
        pdfImageSelect=icon("select","选择、移动或缩放图片",v->{
            if(pdfView==null)return;
            boolean active=pdfView.photoMode();
            selectInkMode(0);
            if(!active){pdfView.selectPhotos();toast("拖动图片移动，拖动四角等比缩放");}
        });
        pdfImageSelect.addTool(toolbar,"选择",height);
        icon("lasso","选区操作",v->{if(pdfSelection!=null)pdfSelection.actions();}).addTool(toolbar,"选区",height);
        pdfImageTrash=icon("trash","删除所选对象",v->{
            if(pdfView==null)return;
            if(pdfView.hasPhotoSelection())pdfView.deletePhoto();else pdfView.deleteInkSelection();
        });
        pdfImageTrash.addTool(toolbar,"删除",height);
        icon("text","添加或管理 PDF 文字框",v -> showPdfTextTools()).addTool(toolbar,"文本",height);
        stylusButton=icon("stylus","切换仅手写笔绘制",v -> {
            stylusOnly=!stylusOnly;
            gesturePreferences.edit().putBoolean("stylusOnly",stylusOnly).apply();
            applyTool();
            toast(stylusOnly?"仅手写笔绘制，手指滚动与翻页":"已允许手指绘制，双指可以移动页面");
        });
        stylusButton.addTool(toolbar,"仅手写笔",height);
        undoButton=icon("undo",UndoNotice.buttonDescription("撤销本页编辑",twoFingerUndo,twoFingerUndoTwice),
                v -> {if(pdfView!=null)pdfView.undo();});
        redoButton=icon("redo","重做本页编辑",v -> {if(pdfView!=null)pdfView.redo();});
        undoButton.setVisualLabel("撤销");redoButton.setVisualLabel("重做");
        IconButton pages=icon("sidebar","页面缩略图",v->togglePdfSidebar());pages.setVisualLabel("页面");
        AdaptiveToolbar edit=new AdaptiveToolbar(this,height,pages,undoButton,redoButton);
        edit.setInkPalette(()->InkOptions.colors(null,pdfView==null?null:pdfView.visibleInk()));
        edit.addAll(toolbar);
        edit.setFilePicker(()->pickPdfImage(true));
        edit.setPaste(()->{if(pdfSelection!=null)pdfSelection.paste();});
        edit.addPageManager(false,this::showPdfPageManager);
        edit.command("fit","fit","适配","恢复页面缩放",()->{if(pdfView!=null)pdfView.fitWidth();});
        edit.command("search","search","缩放","调整缩放百分比",this::showZoomControls);
        edit.command("read","read","只读","收起批注工具，进入只读浏览",()->setPdfToolsExpanded(false));
        edit.command("header","down","标题栏","展开或收起标题栏",()->setHeaderCollapsed(!headerCollapsed));
        edit.addPens(p->{
            int mode="marker".equals(p.tool)?2:"ballpoint".equals(p.tool)?10:"pencil".equals(p.tool)?11:1;
            selectInkMode(mode);inkColor=p.color;
            float width=ToolSize.clamp(ToolPreferences.pdfSizeType(mode),p.width/595f);
            if(mode==2)markerWidth=width;else if(mode==10)ballpointWidth=width;
            else if(mode==11)pencilWidth=width;else inkWidth=width;
            rememberColor();applyTool();
        },()->{
            String pen=ToolPreferences.pdfToolName(inkMode);
            if(!InkOptions.pen(pen))return null;
            float pt=toolSize(inkMode)*595f;
            return new NotePenPresets.Preset(pen,inkColor,Math.max(inkMode==2?4f:.5f,pt));
        });
        edit.bind();
        LinearLayout.LayoutParams toolsParams=new LinearLayout.LayoutParams(-1,dp(height+6));
        if(!AppColors.isClassic()){
            toolsParams.setMargins(dp(10),0,dp(10),dp(3));
        }
        readerStrips.addView(edit,toolsParams);
        pdfEditStrip=edit;
        LinearLayout strip=row();strip.setGravity(Gravity.CENTER_VERTICAL);strip.setPadding(dp(8),0,dp(8),0);
        pdfSidebarToggle=icon("sidebar","展开页面缩略图",v->togglePdfSidebar());addIcon(strip,pdfSidebarToggle);
        pdfEditToggle=icon("pen","展开批注工具",v->setPdfToolsExpanded(!pdfToolsExpanded));addIcon(strip,pdfEditToggle);
        TextView toolHint=text("阅读时长按正文选字",12,MUTED);toolHint.setSingleLine(true);toolHint.setEllipsize(TextUtils.TruncateAt.END);strip.addView(toolHint,new LinearLayout.LayoutParams(0,-2,1));
        toolHint.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
            boolean fits=r-l>=Math.ceil(toolHint.getPaint().measureText(toolHint.getText().toString()));
            toolHint.setVisibility(fits?View.VISIBLE:View.INVISIBLE);
        });
        View edge=new View(this);edge.setBackgroundColor(AppColors.BORDER);strip.addView(edge,new LinearLayout.LayoutParams(dp(1),dp(22)));
        addIcon(strip,icon("fit","设置 PDF 缩放比例",v->showZoomControls()));
        addIcon(strip,icon("search","搜索 PDF 内容",v->searchPdf()));
        IconButton pickText=icon("pick_text","选择当前页文字",v->{
            if(readerActions==null||pdfView==null)return;
            if(pdfView.isSelectingText())readerActions.cancelTextSelection();else readerActions.beginTextSelection();
        });
        pickText.setVisualLabel("选字");addIcon(strip,pickText);
        headerToggle=icon("down","收起标题栏",v->setHeaderCollapsed(!headerCollapsed));headerToggle.setRotation(180);addIcon(strip,headerToggle);readerStrips.addView(strip,new LinearLayout.LayoutParams(-1,dp(48)));
        pdfBrowseStrip=strip;
        LinearLayout selected=row();selected.setGravity(Gravity.CENTER_VERTICAL);
        selected.setPadding(dp(8),0,dp(8),0);
        TextView done=text("完成",15,ACCENT);
        done.setGravity(Gravity.CENTER);done.setContentDescription("完成图片编辑");
        done.setOnClickListener(v->{if(pdfView!=null)pdfView.endPhotoSelection();});
        selected.addView(done,new LinearLayout.LayoutParams(-2,dp(48)));
        done.setMinWidth(dp(64));
        TextView photoHint=text("拖动图片移动，拖动四角等比缩放",13,MUTED);
        photoHint.setSingleLine(true);photoHint.setGravity(Gravity.CENTER);
        photoHint.setEllipsize(TextUtils.TruncateAt.END);
        selected.addView(photoHint,new LinearLayout.LayoutParams(0,-1,1));
        TextView copy=text("复制",15,ACCENT),cut=text("剪切",15,ACCENT);
        copy.setGravity(Gravity.CENTER);cut.setGravity(Gravity.CENTER);
        copy.setContentDescription("复制图片");cut.setContentDescription("剪切图片");
        copy.setOnClickListener(v->{if(readerActions!=null)readerActions.transfer.copy(false);});
        cut.setOnClickListener(v->{if(readerActions!=null)readerActions.transfer.copy(true);});
        selected.addView(copy,new LinearLayout.LayoutParams(dp(56),dp(48)));
        selected.addView(cut,new LinearLayout.LayoutParams(dp(56),dp(48)));
        addIcon(selected,icon("trash","删除图片",v->{if(pdfView!=null)pdfView.deletePhoto();}));
        selected.setVisibility(View.GONE);readerStrips.addView(selected,new LinearLayout.LayoutParams(-1,dp(48)));
        pdfImageStrip=selected;
        pdfToolsExpanded=getPreferences(0).getBoolean("pdfToolsExpanded",false);
        if(!pdfToolsExpanded)inkMode=0;
        updatePdfEditStrip();
        // Reserve the strips' height before the first layout so the page does not shift on the first frame.
        readerChromeSpacer.getLayoutParams().height=dp(48)+(headerCollapsed?0:dp(AppColors.isClassic()?54:66))+(pdfToolsExpanded?dp(AppColors.isClassic()?52:68)+(AppColors.isClassic()?0:dp(3)):0);
    }
    private void setPdfToolsExpanded(boolean expanded){
        if(pdfToolsExpanded==expanded)return;
        pdfToolsExpanded=expanded;
        if(!expanded){if(pdfView!=null)selectInkMode(0);else inkMode=0;}
        getPreferences(0).edit().putBoolean("pdfToolsExpanded",expanded).apply();
        updatePdfEditStrip();
    }
    private void updatePdfEditStrip(){
        if(pdfView!=null)pdfView.allowObjectEditing(pdfToolsExpanded);
        if(pdfSidebarToggle!=null)pdfSidebarToggle.setVisibility(pdfToolsExpanded?View.GONE:View.VISIBLE);
        if(pdfEditStrip!=null)pdfEditStrip.setVisibility(pdfToolsExpanded?View.VISIBLE:View.GONE);
        if(pdfEditToggle!=null){pdfEditToggle.setActive(pdfToolsExpanded);pdfEditToggle.setContentDescription(pdfToolsExpanded?"收起批注工具并切换手指浏览":"展开批注工具");}
    }
    private void updatePdfSidebar(){
        if(pdfPageSidebar==null||pdfReadingBody==null)return;int width=pdfReadingBody.getWidth()>0?Math.round(pdfReadingBody.getWidth()/getResources().getDisplayMetrics().density):getResources().getConfiguration().screenWidthDp;
        float scale=getResources().getConfiguration().fontScale;
        int rail=ReaderSidebarLayout.width(width,scale);boolean visible=pdfPagesExpanded&&ReaderSidebarLayout.canDock(width,UiMetrics.measuredHeightDp(pdfReadingBody),scale);pdfPageSidebar.setVisibility(visible?View.VISIBLE:View.GONE);
        if(pdfSidebarToggle!=null){pdfSidebarToggle.setActive(visible);pdfSidebarToggle.setContentDescription(visible?"收起页面缩略图":"展开页面缩略图");}
        if(visible){if(pdfPageSidebar.getLayoutParams().width!=dp(rail)){pdfPageSidebar.getLayoutParams().width=dp(rail);pdfPageSidebar.requestLayout();}pdfPageSidebar.activate();}else pdfPageSidebar.deactivate();
    }
    private void togglePdfSidebar(){
        if(pdfReadingBody==null)return;int width=pdfReadingBody.getWidth()>0?Math.round(pdfReadingBody.getWidth()/getResources().getDisplayMetrics().density):getResources().getConfiguration().screenWidthDp;
        if(!ReaderSidebarLayout.canDock(width,UiMetrics.measuredHeightDp(pdfReadingBody),getResources().getConfiguration().fontScale)){if(readerActions!=null)readerActions.showPageNavigator();return;}
        setPdfSidebarExpanded(!pdfPagesExpanded);
    }
    private void setPdfSidebarExpanded(boolean expanded){
        final PdfPageSidebar sidebar=pdfPageSidebar;if(sidebar==null||pdfPagesExpanded==expanded)return;
        pdfPagesExpanded=expanded;getPreferences(0).edit().putBoolean("pdfPagesExpanded",expanded).apply();
        if(expanded){updatePdfSidebar();if(sidebar.getVisibility()==View.VISIBLE)NoteMotion.enter(sidebar);}
        else NoteMotion.exit(sidebar,()->{if(pdfPageSidebar==sidebar&&!pdfPagesExpanded)updatePdfSidebar();});
    }
    private void setHeaderCollapsed(boolean collapsed){
        if(headerCollapsed!=collapsed)dismissToolPopup();headerCollapsed=collapsed;
        if(readerHeader==null||headerToggle==null)return;
        placeReaderChrome(true);
        headerToggle.setRotation(collapsed?0:180);headerToggle.setContentDescription(collapsed?"展开标题栏与更多设置":"收起标题栏");
    }
    /** Reserve the visible chrome for both the PDF and the rail, including narrow study panes. */
    private void reserveReaderChrome(){
        final View spacer=readerChromeSpacer;
        if(spacer==null||readerStrips==null||readerHeader==null)return;
        int height=readerStrips.getHeight()+(headerCollapsed?0:readerHeader.getHeight());
        if(height<=0||spacer.getLayoutParams().height==height)return;
        spacer.getLayoutParams().height=height;
        spacer.post(()->{if(spacer==readerChromeSpacer)spacer.requestLayout();});
    }
    private void placeReaderChrome(boolean animate){
        final LinearLayout chrome=readerChrome;final View header=readerHeader;if(chrome==null||header==null)return;
        final boolean collapsed=headerCollapsed;final int height=header.getHeight();
        if(!animate||!collapsed)reserveReaderChrome();
        chrome.animate().cancel();
        if(height==0){header.setVisibility(View.VISIBLE);return;} // Placed by the layout listener once measured.
        final float target=collapsed?-height:0;
        if(!collapsed)header.setVisibility(View.VISIBLE);
        if(!animate||!chrome.isLaidOut()||!NoteMotion.enabled(this)||chrome.getTranslationY()==target){
            chrome.setTranslationY(target);header.setVisibility(collapsed?View.INVISIBLE:View.VISIBLE);reserveReaderChrome();return;
        }
        chrome.animate().translationY(target).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).withEndAction(()->{
            if(readerChrome==chrome&&readerHeader==header&&headerCollapsed==collapsed){header.setVisibility(collapsed?View.INVISIBLE:View.VISIBLE);reserveReaderChrome();}
        }).start();
    }
    private void updatePagingControls(){
        if(prev==null||next==null)return;
        prev.setRotation(!AppColors.isClassic()||horizontalPaging?-90:0);next.setRotation(!AppColors.isClassic()||horizontalPaging?-90:0);
        prev.setContentDescription(horizontalPaging?"上一页，也可向右滑动":"上一页");next.setContentDescription(horizontalPaging?"下一页，也可向左滑动":"下一页");
    }
    private void closeSearch(){if(searchDialog!=null){readerQuery=searchDialog.getQuery();searchDialog.dismiss();searchDialog=null;}}
    private void searchPdf(){
        if(current==null||pdfView==null)return;dismissToolPopup();closeReaderDialog();closeSearch();final LibraryItem doc=current;final String docId=doc.id;final PdfReaderView target=pdfView;target.pause();
        final PdfSearchDialog dialog=PdfSearchDialog.show(this,file(doc),readerQuery,page->{if(!dead&&current!=null&&docId.equals(current.id)&&pdfView==target){target.jumpTo(page);toast("已跳转到第 "+(page+1)+" 页");}});
        searchDialog=dialog;dialog.setOnDismissListener(v->{if(searchDialog==dialog){readerQuery=dialog.getQuery();searchDialog=null;}});
    }
    private void closeReaderDialog(){if(readerDialog!=null){Dialog dialog=readerDialog;readerDialog=null;dialog.dismiss();}}
    private void trackReaderDialog(Dialog dialog){readerDialog=dialog;dialog.setOnDismissListener(v->{if(readerDialog==dialog)readerDialog=null;});}
    private void readGesturePreferences() {
        boolean pen = gesturePreferences.getBoolean("stylusOnly", true);
        twoFingerUndo = gesturePreferences.getBoolean("twoFingerUndo", true);
        twoFingerUndoTwice = gesturePreferences.getBoolean("twoFingerUndoTwice", false);
        if (pen != stylusOnly) {
            stylusOnly = pen;
            if (pdfView != null) {
                pdfView.setTool(inkMode, inkColor, toolSize(inkMode), inkMode == 4 ? localEraserSize : eraserSize, pen);
                updateInkTools();
            }
        }
        applyReaderUndoGesture();
    }
    private void applyReaderUndoGesture() {
        if (pdfView != null) {
            pdfView.setTwoFingerUndoEnabled(twoFingerUndo);
            pdfView.setTwoFingerUndoTwice(twoFingerUndoTwice);
        }
        if (undoButton != null) undoButton.setContentDescription(UndoNotice.buttonDescription("撤销本页编辑", twoFingerUndo, twoFingerUndoTwice));
    }
    private void readerSettings(){
        if(pdfView==null)return;final PdfReaderView target=pdfView;target.pause();closeReaderDialog();
        trackReaderDialog(ReaderDialogs.settings(this,horizontalPaging,twoFingerUndo,twoFingerUndoTwice,(horizontal,undo,twice)->{
            if(dead||pdfView!=target)return;
            horizontalPaging=horizontal;twoFingerUndo=undo;twoFingerUndoTwice=twice;
            getPreferences(0).edit().putBoolean("horizontalPaging",horizontal).apply();
            gesturePreferences.edit().putBoolean("twoFingerUndo",undo).putBoolean("twoFingerUndoTwice",twice).apply();
            target.setHorizontalPaging(horizontal);applyReaderUndoGesture();updatePagingControls();
        },this::showNightPageOptions));
    }
    private void showNightPageOptions(){
        trackReaderDialog(UiDisplayMode.chooser(this,()->{
            if(pdfView!=null)pdfView.setNightPageDisplay(UiDisplayMode.nightPage(this));
        }));
    }
    private void selectInkMode(int mode){
        dismissToolPopup();
        if(mode!=0)setPdfToolsExpanded(true);
        inkMode=mode;
        if(mode==1||mode==2||mode==10||mode==11)lastPenMode=mode;
        String name=ToolPreferences.pdfToolName(mode);
        if(name!=null)inkColor=ToolPreferences.color(getPreferences(0),name,"inkColor",ToolPreferences.BLACK);
        applyTool();
    }
    private void showZoomControls(){
        final PdfReaderView target=pdfView;if(target==null)return;target.pause();closeReaderDialog();dismissToolPopup();
        LinearLayout panel=column();panel.setPadding(dp(22),dp(10),dp(22),dp(6));
        TextView hint=text("以当前视窗中心缩放，双指缩放仍可使用",12,MUTED);panel.addView(hint);
        final int minimum=ZoomLimits.MIN_PERCENT,maximum=ZoomLimits.MAX_PERCENT;
        EditText value=new EditText(this);value.setSingleLine(true);value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);value.setText(Integer.toString(target.zoomPercent()));value.setSelectAllOnFocus(true);value.setHint(minimum+"—"+maximum);value.setContentDescription("缩放百分比，范围 "+minimum+" 到 "+maximum);panel.addView(value,new LinearLayout.LayoutParams(-1,dp(52)));
        SeekBar slider=new SeekBar(this);slider.setMax(maximum-minimum);slider.setProgress(target.zoomPercent()-minimum);slider.setContentDescription("缩放百分比滑条");slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int progress,boolean user){if(user)value.setText(Integer.toString(progress+minimum));}});panel.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        LinearLayout shortcuts=row();for(int percent:new int[]{minimum,100,150,200,maximum}){Button button=new Button(this);button.setText(percent+"%");button.setAllCaps(false);button.setPadding(0,0,0,0);button.setOnClickListener(v->{value.setText(Integer.toString(percent));slider.setProgress(percent-minimum);});shortcuts.addView(button,new LinearLayout.LayoutParams(0,dp(48),1));}panel.addView(shortcuts);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("PDF 缩放").setView(panel).setNegativeButton("取消",null).setNeutralButton(horizontalPaging?"适配整页":"适应宽度",(d,w)->{if(pdfView==target)target.fitWidth();}).setPositiveButton("应用",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{int percent=Integer.parseInt(value.getText().toString().trim());if(percent<minimum||percent>maximum)throw new NumberFormatException();if(pdfView==target)target.setZoomPercent(percent);dialog.dismiss();}catch(NumberFormatException invalid){value.setError("请输入 "+minimum+" 到 "+maximum+" 的整数");}}));dialog.show();
    }
    private void applyTool(){if(pdfView!=null){if(readerActions!=null)readerActions.cancelTextSelection();pdfView.allowObjectEditing(pdfToolsExpanded);pdfView.setTool(inkMode,inkColor,toolSize(inkMode),inkMode==4?localEraserSize:eraserSize,stylusOnly);}String name=ToolPreferences.pdfToolName(inkMode);if(name!=null)ToolPreferences.saveColor(getPreferences(0),name,inkColor);String sizeKey=ToolPreferences.pdfSizeKey(inkMode);if(sizeKey!=null)getPreferences(0).edit().putFloat(sizeKey,toolSize(inkMode)).apply();updateInkTools();}
    private void updateInkTools(){
        if(current==null)return;
        int[] quickModes=PDF_QUICK_MODES;for(int i=0;i<inkButtons.size();i++)inkButtons.get(i).setActive(quickModes[i]==inkMode);
        if(stylusButton!=null){stylusButton.setActive(stylusOnly);stylusButton.setContentDescription(stylusOnly?"仅手写笔绘制，已开启":"仅手写笔绘制，已关闭");}
        if(colorButton!=null)colorButton.setInkSample(inkColor);
        if(pdfView!=null){
            boolean picture=pdfView.hasPhotoSelection();
            if(pdfImageStrip!=null){
                pdfImageStrip.setVisibility(picture?View.VISIBLE:View.GONE);
                pdfBrowseStrip.setVisibility(picture?View.GONE:View.VISIBLE);
                pdfImageButton.setEnabled(readerActions==null||!readerActions.importingPhoto());
                pdfImageSelect.setActive(pdfView.photoMode()||picture);
                pdfImageTrash.setEnabled(picture||pdfView.hasInkSelection());
                if(pdfEditStrip!=null)pdfEditStrip.selectionTools(picture||pdfView.hasInkSelection());
            }
            undoButton.setEnabled(pdfView.canUndo());redoButton.setEnabled(pdfView.canRedo());
            String problem=readerActions==null||pdfView.isPickingColor()?null:readerActions.metadataProblem();
            String status=problem==null?pdfView.status():problem;
            if(problem==null&&readerActions!=null){
                if(readerActions.importingPhoto())status="正在插入图片…";
                else if(readerActions.savingOverlay())status="正在保存批注…";
            }
            readerStatus.setText(status);
            readerStatus.setTextColor(status.contains("失败")||status.contains("未保存")?0xffbf3939:MUTED);
        }
        if(pageLabel!=null)pageLabel.setText((requestedPage+1)+" / "+current.pages);
        if(prev!=null){prev.setEnabled(requestedPage>0);next.setEnabled(requestedPage<current.pages-1);}
    }
    private String hex(int c){return String.format(Locale.ROOT,"#%06X",c&0xffffff);}
    private void rememberColor(){recentColors.remove(Integer.valueOf(inkColor));recentColors.add(0,inkColor);while(recentColors.size()>6)recentColors.remove(recentColors.size()-1);JSONArray colors=new JSONArray();for(int c:recentColors)colors.put(c);getPreferences(0).edit().putString("recentColors",colors.toString()).apply();}
    private float toolSize(int tool){return tool==4?localEraserSize:tool==3?eraserSize:tool==2?markerWidth:tool==10?ballpointWidth:tool==11?pencilWidth:tool>=6&&tool<=9?shapeWidths[tool]:inkWidth;}
    private void dismissToolPopup(){if(toolPopup!=null)toolPopup.dismiss();}
    private void penSettings(int tool,View buttonAnchor){
        View anchor=AdaptiveToolbar.anchor(buttonAnchor);
        final PdfReaderView target=pdfView;if(target==null)return;dismissToolPopup();target.pause();
        final boolean eraser=tool==3||tool==4;
        final String toolTitle=tool==1?"钢笔":tool==10?"圆珠笔":tool==11?"铅笔":tool==2?"荧光笔":tool==3?"整笔橡皮":tool==4?"局部橡皮":tool==6?"直线":tool==7?"矩形":tool==8?"椭圆":"箭头";
        LinearLayout shell=column();shell.setPadding(dp(6),dp(4),dp(6),dp(8));shell.setFocusableInTouchMode(true);
        LinearLayout heading=row();heading.setPadding(dp(6),0,0,0);
        IconButton toolIcon=new IconButton(this,eraser?"eraser":tool==2?"marker":tool==10?"ballpoint":tool==11?"pencil":tool>=6&&tool<=9?"line":"pen",toolTitle);toolIcon.setTint(AppColors.ACCENT_DARK);toolIcon.setBackground(shape(AppColors.SOFT,12));toolIcon.setOnLongClickListener(null);toolIcon.setLongClickable(false);toolIcon.setFocusable(false);addIcon(heading,toolIcon);
        TextView title=text(toolTitle,18,INK);title.setTypeface(null,1);title.setPadding(dp(10),0,0,0);heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        addIcon(heading,icon("close","关闭工具设置",v->dismissToolPopup()));shell.addView(heading);
        View rule=new View(this);rule.setBackgroundColor(AppColors.BORDER);shell.addView(rule,new LinearLayout.LayoutParams(-1,dp(1)));
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(false);
        LinearLayout panel=column();panel.setPadding(dp(14),dp(15),dp(14),dp(10));scroll.addView(panel);shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView sizeLabel=text("",12,MUTED);panel.addView(sizeLabel);space(panel,8);
        SizePreviewView preview=new SizePreviewView(this);panel.addView(preview,new LinearLayout.LayoutParams(-1,dp(88)));
        Runnable refreshSize=()->{float diameter=eraser?toolSize(tool)*getResources().getDisplayMetrics().density:target.previewDiameter(toolSize(tool));preview.setPreview(tool==2?(inkColor&0xffffff)|0x55000000:tool==11?(inkColor&0xffffff)|0xb0000000:inkColor,diameter,eraser);sizeLabel.setText((eraser?"擦除范围":"线条粗细")+"  ·  "+String.format(Locale.CHINA,"%.1f px",diameter));};
        SeekBar seek=new SeekBar(this);seek.setMax(100);seek.setProgress(ToolSize.toProgress(ToolPreferences.pdfSizeType(tool),toolSize(tool)));seek.setContentDescription(eraser?"橡皮范围大小":"笔画粗细");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int n,boolean user){if(!user)return;float value=ToolSize.fromProgress(ToolPreferences.pdfSizeType(tool),n);if(tool==3)eraserSize=value;else if(tool==4)localEraserSize=value;else if(tool==2)markerWidth=value;else if(tool==10)ballpointWidth=value;else if(tool==11)pencilWidth=value;else if(tool>=6&&tool<=9)shapeWidths[tool]=value;else inkWidth=value;refreshSize.run();applyTool();}});panel.addView(seek,new LinearLayout.LayoutParams(-1,dp(44)));
        final EditText code=new EditText(this);code.setSingleLine(true);code.setTextSize(14);code.setTextColor(INK);code.setHintTextColor(MUTED);code.setSelectAllOnFocus(true);code.setHint("#RRGGBB");code.setText(hex(inkColor));code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});code.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);code.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        if(eraser){space(panel,8);panel.addView(text(tool==4?"圆圈表示局部擦除范围。":"圆圈表示擦除范围，触及的整条笔迹会被移除。",12,MUTED));}
        else {
            ArrayList<ColorSwatch> swatches=new ArrayList<>();ArrayList<Integer> values=new ArrayList<>();
            ColorPickerView picker=new ColorPickerView(this);picker.setColor(inkColor);
            final boolean[] syncing={false},pickerDriving={false};
            ColorPickerView.Listener choose=c->{inkColor=c|0xff000000;syncing[0]=true;if(!pickerDriving[0])picker.setColor(inkColor);code.setText(hex(inkColor));code.setError(null);syncing[0]=false;for(int j=0;j<swatches.size();j++)swatches.get(j).setActive(values.get(j)==inkColor);refreshSize.run();applyTool();};
            space(panel,6);View separator=new View(this);separator.setBackgroundColor(AppColors.BORDER);panel.addView(separator,new LinearLayout.LayoutParams(-1,dp(1)));space(panel,12);
            LinearLayout colorHeader=row();TextView colorTitle=text("笔迹颜色",13,INK);colorTitle.setTypeface(null,1);colorHeader.addView(colorTitle,new LinearLayout.LayoutParams(0,-2,1));
            IconButton sample=icon("dropper","从 PDF 页面吸取颜色",v->{dismissToolPopup();if(pdfView==target){target.beginColorPick();toast("在 PDF 页面按住拖动，松手应用颜色；返回键可取消");}});sample.setBackground(shape(AppColors.SOFT,12));addIcon(colorHeader,sample);panel.addView(colorHeader);space(panel,10);
            LinearLayout tabs=row();tabs.setPadding(dp(3),dp(3),dp(3),dp(3));tabs.setBackground(shape(AppColors.BACKGROUND,12));
            TextView presetTab=text("色板",13,ACCENT),spectrumTab=text("光谱",13,MUTED);presetTab.setGravity(Gravity.CENTER);spectrumTab.setGravity(Gravity.CENTER);presetTab.setContentDescription("显示常用与最近使用的颜色");spectrumTab.setContentDescription("显示自由调色和十六进制色号");tabs.addView(presetTab,new LinearLayout.LayoutParams(0,dp(36),1));tabs.addView(spectrumTab,new LinearLayout.LayoutParams(0,dp(36),1));panel.addView(tabs);space(panel,10);
            LinearLayout presets=column(),spectrum=column();panel.addView(presets);panel.addView(spectrum);
            int[] colors={0xff000000,0xff666666,0xffaaaaaa,0xffffffff,0xffe53935,0xffff7043,0xfff6c343,0xff81c784,0xff16805b,0xff00acc1,0xff2464d6,0xff3949ab,0xff8e44ad,0xffd94f9b,0xff8d6e63,0xffffcdd2,0xffc8e6c9,0xffbbdefb};
            for(int r=0;r<3;r++){LinearLayout line=row();for(int col=0;col<6;col++){int c=colors[r*6+col];ColorSwatch b=new ColorSwatch(this,c,hex(c));b.setActive(c==inkColor);b.setOnClickListener(v->choose.changed(c));swatches.add(b);values.add(c);line.addView(b,new LinearLayout.LayoutParams(0,dp(44),1));}presets.addView(line);}
            if(!recentColors.isEmpty()){space(presets,10);presets.addView(text("最近使用",11,MUTED));LinearLayout recent=row();for(int c:recentColors){ColorSwatch b=new ColorSwatch(this,c,hex(c));b.setActive(c==inkColor);b.setOnClickListener(v->choose.changed(c));swatches.add(b);values.add(c);recent.addView(b,new LinearLayout.LayoutParams(0,dp(44),1));}for(int i=recentColors.size();i<6;i++)recent.addView(new View(this),new LinearLayout.LayoutParams(0,dp(44),1));presets.addView(recent);}
            spectrum.addView(picker,new LinearLayout.LayoutParams(-1,dp(166)));
            picker.setListener(c->{if(!syncing[0]){pickerDriving[0]=true;try{choose.changed(c);}finally{pickerDriving[0]=false;}}});
            LinearLayout codeRow=row();codeRow.addView(text("HEX",11,MUTED));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,dp(46),1);cp.leftMargin=dp(12);codeRow.addView(code,cp);spectrum.addView(codeRow);
            code.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void afterTextChanged(Editable s){}public void onTextChanged(CharSequence s,int a,int before,int count){if(syncing[0])return;String value=s.toString();if(value.matches("#?[0-9a-fA-F]{6}")){int c=Color.parseColor(value.startsWith("#")?value:"#"+value);inkColor=c;picker.setColor(c);for(int j=0;j<swatches.size();j++)swatches.get(j).setActive(values.get(j)==c);code.setError(null);refreshSize.run();applyTool();}else if(value.length()>=6)code.setError("请输入 6 位十六进制色号");}});
            Runnable showPresets=()->{presets.setVisibility(View.VISIBLE);spectrum.setVisibility(View.GONE);presetTab.setBackground(shape(AppColors.SURFACE,10));spectrumTab.setBackgroundColor(Color.TRANSPARENT);presetTab.setTextColor(ACCENT);spectrumTab.setTextColor(MUTED);presetTab.setSelected(true);spectrumTab.setSelected(false);if(code.hasFocus()){android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);im.hideSoftInputFromWindow(code.getWindowToken(),0);shell.requestFocus();}};
            presetTab.setOnClickListener(v->showPresets.run());spectrumTab.setOnClickListener(v->{presets.setVisibility(View.GONE);spectrum.setVisibility(View.VISIBLE);spectrumTab.setBackground(shape(AppColors.SURFACE,10));presetTab.setBackgroundColor(Color.TRANSPARENT);spectrumTab.setTextColor(ACCENT);presetTab.setTextColor(MUTED);spectrumTab.setSelected(true);presetTab.setSelected(false);});showPresets.run();
        }
        if(eraser||tool==1||tool==2||tool==10||tool==11){
            android.widget.Button adjust=NoteDialogs.button(this,eraser?"橡皮筛选与自动切笔":"书写手感与试写",false);
            adjust.setOnClickListener(v->{dismissToolPopup();if(pdfView!=null)trackReaderDialog(eraser?
                InkOptions.eraser(this,InkOptions.colors(null,pdfView.visibleInk())):InkOptions.writing(this));});
            panel.addView(adjust,new LinearLayout.LayoutParams(-1,-2));
        }
        refreshSize.run();
        PopupWindow popup=new PopupWindow(shell,dp(360),dp(eraser?292:552),true);GradientDrawable bg=shape(AppColors.SURFACE,20);bg.setStroke(dp(1),AppColors.BORDER);popup.setBackgroundDrawable(bg);popup.setElevation(dp(12));popup.setOutsideTouchable(true);popup.setAnimationStyle(android.R.style.Animation_Dialog);popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);popup.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);popup.setClippingEnabled(true);
        final View host=root;toolPopup=popup;
        Runnable position=()->{
            if(toolPopup!=popup||!anchor.isAttachedToWindow())return;
            Rect visible=new Rect();(shell.isAttachedToWindow()?shell:host).getWindowVisibleDisplayFrame(visible);
            // The focused popup receives IME insets independently from the activity.
            // Keep its visible display frame within this activity's split-screen window.
            View decor=host.getRootView();int[] decorScreen=new int[2];decor.getLocationOnScreen(decorScreen);Rect bounded=new Rect(visible);
            if(decor.getWidth()>0&&decor.getHeight()>0&&bounded.intersect(decorScreen[0],decorScreen[1],decorScreen[0]+decor.getWidth(),decorScreen[1]+decor.getHeight()))visible.set(bounded);
            if(visible.width()<=0||visible.height()<=0)return;
            int[] a=new int[2],screen=new int[2],window=new int[2];anchor.getLocationOnScreen(a);host.getLocationOnScreen(screen);host.getLocationInWindow(window);
            int[] box=PopupPlacement.place(visible.left,visible.top,visible.right,visible.bottom,a[0],a[1],a[0]+anchor.getWidth(),a[1]+anchor.getHeight(),dp(360),dp(eraser?292:552),dp(10),dp(7),dp(180));
            int x=box[0]-(screen[0]-window[0]),y=box[1]-(screen[1]-window[1]);
            if(popup.isShowing())popup.update(x,y,box[2],box[3]);else{popup.setWidth(box[2]);popup.setHeight(box[3]);popup.showAtLocation(host,Gravity.TOP|Gravity.LEFT,x,y);}
        };
        ViewTreeObserver.OnGlobalLayoutListener listener=()->position.run();host.getViewTreeObserver().addOnGlobalLayoutListener(listener);shell.getViewTreeObserver().addOnGlobalLayoutListener(listener);
        popup.setOnDismissListener(()->{if(host.getViewTreeObserver().isAlive())host.getViewTreeObserver().removeOnGlobalLayoutListener(listener);if(shell.getViewTreeObserver().isAlive())shell.getViewTreeObserver().removeOnGlobalLayoutListener(listener);if(code.hasFocus()){android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);im.hideSoftInputFromWindow(code.getWindowToken(),0);}if(!eraser)rememberColor();if(toolPopup==popup)toolPopup=null;});
        code.setOnEditorActionListener((v,action,event)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);im.hideSoftInputFromWindow(code.getWindowToken(),0);shell.requestFocus();return true;}return false;});
        shell.requestFocus();position.run();
    }
    private void readerMenu(){
        if(pdfView==null||readerActions==null)return;final PdfReaderView target=pdfView;final ReaderActions actions=readerActions;target.pause();closeReaderDialog();dismissToolPopup();
        trackReaderDialog(ReaderDialogs.menu(this,horizontalPaging,
            ()->{if(pdfView==target)readerSettings();},
            ()->{if(pdfView==target)target.fitWidth();},
            ()->{if(pdfView==target)showZoomControls();},
            ()->{if(readerActions==actions)actions.showNavigator();},
            ()->{if(readerActions==actions)actions.showAdvancedTools();},
            ()->{if(readerActions==actions)actions.beginTextSelection();},
            ()->{if(readerActions==actions)sendSourceToNote(actions.currentSource());},
            ()->{if(pdfView==target&&current!=null){target.pause();Intent intent=new Intent(this,OcrActivity.class);intent.putExtra(OcrActivity.EXTRA_DOC_ID,current.id);intent.putExtra(OcrActivity.EXTRA_PAGE,target.page());startActivity(intent);}},
            ()->{if(readerActions==actions)showExportOptions();},
            actions.canRestoreLastClear(),
            ()->{if(readerActions==actions)actions.restoreLastClear();},
            ()->{if(pdfView==target){final int page=target.page();trackReaderDialog(ReaderDialogs.confirmClear(this,page+1,()->{if(pdfView==target)target.clearPage(page);}));}},
            ()->{if(pdfView==target)trackReaderDialog(ReaderDialogs.help(this));},this::showPdfPageManager));
    }
    private void showExportOptions(){
        final LibraryItem doc=current;if(doc==null||readerActions==null)return;
        new AlertDialog.Builder(this).setTitle("导出与分享")
                .setItems(new String[]{"带批注 PDF · 全部页面","带批注 PDF · 指定页码","当前页 PNG 图片","转换为 EPUB 电子书"},(dialog,which)->{
                    if(!ownsReader(doc)||pdfView==null||readerActions==null)return;
                    if(which==3){Intent intent=new Intent(this,PdfEpubActivity.class);intent.putExtra(PdfEpubActivity.EXTRA_DOC_ID,doc.id);startActivity(intent);return;}
                    if(!readerActions.metadataReady()){toast("正在读取书签与高亮，请稍后导出");return;}
                    if(!readerActions.metadataWritable()){toast("书签与高亮读取失败，本次无法完整导出");return;}
                    if(which==0)prepareExport(EXPORT_PDF,0,doc.pages);
                    else if(which==1)showExportRange();
                    else prepareExport(EXPORT_PNG,pdfView.page(),pdfView.page()+1);
                }).show();
    }
    private void showExportRange(){
        final LibraryItem doc=current;if(doc==null)return;
        EditText input=new EditText(this);input.setSingleLine(true);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);input.setText("1-"+doc.pages);
        input.setHint("例如 3-12");input.setPadding(dp(20),dp(8),dp(20),dp(8));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("导出页码范围").setMessage("填写起始页和结束页，均包含在导出中。")
                .setView(input).setNegativeButton("取消",null).setPositiveButton("继续",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String value=input.getText().toString().trim();String[] parts=value.split("-",-1);
            try{if(!ownsReader(doc)||parts.length!=2)throw new NumberFormatException();int first=Integer.parseInt(parts[0].trim()),last=Integer.parseInt(parts[1].trim());if(first<1||last<first||last>doc.pages)throw new NumberFormatException();dialog.dismiss();prepareExport(EXPORT_PDF,first-1,last);}
            catch(NumberFormatException invalid){input.setError("请输入 1 到 "+doc.pages+" 内的范围，例如 3-12");}
        }));dialog.show();
    }
    private void prepareExport(int kind,int from,int to){
        final LibraryItem doc=current;final ReaderActions actions=readerActions;if(doc==null||actions==null)return;
        if(kind==EXPORT_PNG){launchExportPicker(doc,kind,from,to,false);return;}
        toast("正在检查原 PDF 的数字签名…");
        worker.execute(()->{boolean signed=false;String error=null;try{signed=PdfAnnotationExporter.sourceHasSignatures(getApplicationContext(),file(doc));}catch(IOException|RuntimeException|OutOfMemoryError problem){error="无法检查原 PDF，导出已停止";}
            final boolean hasSignature=signed;final String failure=error;runOnUiThread(()->{if(!ownsReader(doc)||readerActions!=actions)return;if(failure!=null){toast(failure);return;}
                if(hasSignature)new AlertDialog.Builder(this).setTitle("数字签名提醒").setMessage("原 PDF 含数字签名。生成带批注的副本会使副本中的签名失效；原文件不会改动。仍要继续吗？")
                        .setNegativeButton("取消",null).setPositiveButton("继续导出",(dialog,which)->launchExportPicker(doc,kind,from,to,true)).show();
                else launchExportPicker(doc,kind,from,to,false);
            });});
    }
    private void launchExportPicker(LibraryItem doc,int kind,int from,int to,boolean allowSigned){
        if(!ownsReader(doc)||readerActions==null)return;
        if(readerActions.editingFiles()){toast("图片正在处理，请稍后再导出");return;}
        pickerFingerprint=pdfFingerprint(doc);exportDocumentId=doc.id;exportFrom=from;exportTo=to;exportSigned=allowSigned;
        String name=doc.name+(kind==EXPORT_PDF&&from>0||kind==EXPORT_PDF&&to<doc.pages?"_第"+(from+1)+"-"+to+"页":"_带批注");
        Intent intent=kind==EXPORT_PDF?ReaderActions.createPdfDestination(name):ReaderActions.createPngDestination(doc.name+"_第"+(from+1)+"页");
        try{startActivityForResult(intent,kind);}catch(ActivityNotFoundException missing){toast("没有可用的系统保存位置选择器");}
    }
    private void startReaderExport(int kind,Uri destination){
        final ReaderActions actions=readerActions;final LibraryItem doc=current;if(actions==null||doc==null)return;
        TextView detail=text("正在准备…",13,MUTED);detail.setPadding(dp(22),dp(12),dp(22),dp(12));
        AlertDialog progress=new AlertDialog.Builder(this).setTitle("正在导出").setView(detail).setNegativeButton("取消导出",(dialog,which)->actions.cancelExport()).create();
        progress.setCanceledOnTouchOutside(false);progress.setCancelable(false);exportProgress=progress;progress.show();
        ReaderActions.ExportListener listener=new ReaderActions.ExportListener(){
            @Override public void progress(int done,int total){if(readerActions==actions&&exportProgress==progress)detail.setText("已处理 "+done+" / "+total+" 页");}
            @Override public void complete(PdfAnnotationExporter.Report report){if(readerActions!=actions||exportProgress!=progress)return;finishReaderExport(progress,null,destination,kind,report.photos);}
            @Override public void failed(String message){if(readerActions!=actions||exportProgress!=progress)return;finishReaderExport(progress,message,destination,kind,0);}
        };
        if(kind==EXPORT_PDF)actions.exportPdf(destination,new PdfAnnotationExporter.PageRange(exportFrom,exportTo),exportSigned,listener);
        else actions.exportPagePng(destination,exportFrom,1800,listener);
    }
    private void finishReaderExport(Dialog progress,String failure,Uri destination,int kind,int photos){
        if(exportProgress==progress){progress.dismiss();exportProgress=null;}
        if(failure!=null){trackReaderDialog(ReaderDialogs.message(this,"导出未完成",failure,true));return;}
        new AlertDialog.Builder(this).setTitle("导出完成").setMessage(photos==0?"副本已保存到所选位置。":"副本已保存到所选位置，包含 "+photos+" 张插图。")
                .setNegativeButton("完成",null).setPositiveButton("分享",(dialog,which)->{
                    try{Intent share=ReaderActions.share(destination,kind==EXPORT_PDF?"application/pdf":"image/png");startActivity(Intent.createChooser(share,"分享导出文件"));}
                    catch(ActivityNotFoundException missing){toast("没有可用的分享应用");}
                }).show();
    }
    private void jump(){
        if(current==null||pdfView==null)return;final PdfReaderView target=pdfView;target.pause();closeReaderDialog();
        trackReaderDialog(ReaderDialogs.jump(this,target.page()+1,current.pages,page->{if(pdfView==target)target.jumpTo(page);}));
    }
    private void render(int page){
        if(pdfView==null)return;
        // Asking for a page before the first or after the last: a tick instead of silence.
        if(current!=null&&(page<0||page>=current.pages))pdfView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        pdfView.jumpTo(page);
    }
    private void sendSourceToNote(ReaderSourceLink link){
        if(link==null)return;
        if(study!=null&&study.active()){study.insert(link);return;}
        reloadLibraryOnResume=true;NoteSourceActions.show(this,link);
    }
    private void deliverStudyImage(){
        if(studyImageUri==null||study==null||!study.active())return;
        Uri uri=studyImageUri;studyImageUri=null;
        String note=studyImageNote,page=studyImagePage;
        studyImageNote=studyImagePage=null;
        study.image(note,page,uri);
    }
    @Override public Object onRetainNonConfigurationInstance(){
        if(study!=null)return study.retain();
        StudyWorkspace.Session carry=retainedStudy;retainedStudy=null;return carry;
    }
    private void releaseView(){
        if(study!=null){study.close();study=null;}
        if(current!=null&&readerPickerPending())clearPickerResult();
        if(pdfPageSidebar!=null){pdfPageSidebar.close();pdfPageSidebar=null;}pdfReadingBody=null;pdfSidebarToggle=null;
        dismissToolPopup();closeReaderDialog();closeSearch();
        final ReaderActions closingActions=readerActions;readerActions=null;if(closingActions!=null)closingActions.close();
        if(exportProgress!=null){exportProgress.dismiss();exportProgress=null;}if(documentDialog!=null){documentDialog.dismiss();documentDialog=null;}
        if(pdfView!=null){pdfView.dispose();pdfView=null;}readerHeader=null;headerToggle=null;if(readerChrome!=null)readerChrome.animate().cancel();readerChrome=null;readerStrips=null;readerBody=null;readerChromeSpacer=null;
        pdfSelection=null;pdfEditStrip=null;pdfEditToggle=null;
        pdfBrowseStrip=pdfImageStrip=null;pdfImageButton=pdfImageSelect=pdfImageTrash=null;
        if(current!=null)pdfImageTarget=null;
        final DocumentEditLease closingLease=editLease;editLease=null;
        if(closingLease!=null)worker.execute(()->{if(closingActions!=null)closingActions.awaitClosed();closingLease.close();if(closingActions!=null)closingActions.prunePhotos();});
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override public void onBackPressed(){if(inserting!=null&&!inserting.finished){toast("正在插入页面，请稍候");return;}if(toolPopup!=null&&toolPopup.isShowing()){dismissToolPopup();return;}if(pdfView!=null&&pdfView.isPickingColor()){pdfView.cancelColorPick();return;}if(study!=null&&study.endReadingSelection())return;if(readerActions!=null&&pdfView!=null&&pdfView.isSelectingText()){readerActions.cancelTextSelection();return;}if(study!=null&&study.backToReader()){setHeaderCollapsed(false);return;}if(readerActions!=null&&readerActions.handleBack())return;if(current!=null){showLibrary();return;}if(trashMode||batchMode){trashMode=false;batchMode=false;selectedIds.clear();showLibrary();return;}if(!selectedFolder.isEmpty()){LibraryFolder folder=libraryFolder(selectedFolder);selectedFolder=folder==null?"":folder.parentId;showLibrary();return;}super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("lastPenMode",lastPenMode);
        if(study!=null){
            study.store(out);
            Bundle state=out.getBundle("study");
            if(state!=null){state.putBoolean("annotate",pdfToolsExpanded);state.putInt("pdfTool",inkMode);state.putInt("pdfColor",inkColor);}
        }else if(pendingStudy!=null)out.putBundle("study",pendingStudy);
        out.putString("studyImageNote",studyImageNote);out.putString("studyImagePage",studyImagePage);
        out.putParcelable("studyImageUri",studyImageUri);
        if(!initialized&&pendingStartupState!=null)out.putAll(pendingStartupState);
        out.putInt("settingsAction",pendingSettingsAction);
        if(pendingSafety!=null){
            out.putString("safetyName",pendingSafety.name);out.putLong("safetyBytes",pendingSafety.bytes);
            out.putLong("safetyModified",pendingSafety.modified);
        }
        out.putBundle("pdfImageTarget",pdfImageTarget);
        if(!initialized){out.putParcelable("pendingPickerDestination",pendingPickerDestination);out.putInt("pendingPickerKind",pendingPickerKind);return;}
        captureLibraryAnchor();out.putString("libraryAnchorId",libraryAnchorId);out.putString("libraryAnchorScope",libraryAnchorScope);out.putInt("libraryAnchorPosition",libraryAnchorPosition);out.putInt("libraryAnchorTop",libraryAnchorTop);
        out.putString("libraryFilter",filter);out.putString("libraryFolder",selectedFolder);out.putString("libraryTag",selectedTag);out.putBoolean("libraryFavorites",favoritesOnly);out.putBoolean("libraryTrash",trashMode);out.putBoolean("libraryBatch",batchMode);out.putString("librarySort",librarySort.name());out.putStringArrayList("librarySelection",new ArrayList<>(selectedIds));if(importSession!=null)out.putString("importSession",importSession.id());if(backupSession!=null)out.putString("backupSession",backupSession.id());if(!pendingImportOfferId.isEmpty())out.putString("pendingImportOffer",pendingImportOfferId);
        if(current!=null){out.putString("doc",current.id);out.putBoolean("headerCollapsed",headerCollapsed);out.putString("readerQuery",searchDialog==null?readerQuery:searchDialog.getQuery());PdfReaderView.ViewportSnapshot view=pdfView==null?pendingReaderViewport:pdfView.captureViewport();if(view!=null){out.putString("readerViewportId",current.id);out.putInt("readerViewportPage",view.page);out.putFloat("readerViewportZoom",view.zoom);out.putFloat("readerViewportX",view.anchorX);out.putFloat("readerViewportY",view.anchorY);out.putBoolean("readerViewportHorizontal",view.horizontalPaging);}}
        out.putString("pickerFingerprint",pickerFingerprint);
        out.putBundle("textDraft",capturePdfText());out.putString("pdfTextDocumentId",pdfTextDocumentId);out.putString("exportDocumentId",exportDocumentId);out.putInt("exportFrom",exportFrom);out.putInt("exportTo",exportTo);out.putBoolean("exportSigned",exportSigned);out.putParcelable("pendingPickerDestination",pendingPickerDestination);out.putInt("pendingPickerKind",pendingPickerKind);}
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level<TRIM_MEMORY_RUNNING_LOW)return;
        NotePagePreviewView.trimMemory();
        InkHistoryRegistry.trimMemory();
        if(pdfPageSidebar!=null)pdfPageSidebar.trimMemory();
        if(thumbnails!=null)thumbnails.trimMemory();
        if(study!=null)study.trimMemory();
        if(pdfView!=null)pdfView.trimMemory(level>=TRIM_MEMORY_UI_HIDDEN);
    }
    @Override protected void onPause(){if(study!=null)study.pause();settingsHostResumed=false;dismissToolPopup();closeReaderDialog();closeSearch();if(readerActions!=null){pendingPdfText=capturePdfText();readerActions.pauseDialogs();}if(pdfView!=null)pdfView.pause();if(initialized&&!pdfOpening&&inserting==null&&current!=null)flushPageSave();super.onPause();}
    @Override protected void onResume(){super.onResume();readGesturePreferences();if(!initialized||pdfOpening||inserting!=null)return;
        String openedNote=lastOpenedNoteId;boolean reload=reloadLibraryOnResume||!openedNote.isEmpty();lastOpenedNoteId="";reloadLibraryOnResume=false;
        if(reload){requestLibraryReload(openedNote);return;}if(current==null)populate();}
    @Override protected void onDestroy(){dead=true;if(retainedStudy!=null){retainedStudy.release();retainedStudy=null;}generation++;pageSaveHandler.removeCallbacks(pendingPageSave);if(importSession!=null)importSession.detach(importListener);if(backupSession!=null)backupSession.detach(backupListener);dismissImportDialog();dismissBackupDialog();releaseView();if(libraryAdapter!=null){libraryAdapter.dispose();libraryAdapter=null;}if(isFinishing()&&!pendingImportOfferId.isEmpty())pendingImportOffers.remove(pendingImportOfferId);if(thumbnails!=null){thumbnails.close();thumbnails=null;}super.onDestroy();}
    private void requestLibraryReload(String noteId){
        final int viewGeneration=generation;final String expectedRevision=libraryRevision;final Context app=getApplicationContext();
        worker.execute(()->{if(!noteId.isEmpty())refreshModifiedInBackground(app,noteId,true);LibraryStore.State ready=LibraryStore.loadFresh(app);
            runOnUiThread(()->{if(dead||viewGeneration!=generation||!expectedRevision.equals(libraryRevision))return;applyLibraryState(ready);
                if(!noteId.isEmpty()&&thumbnails!=null)thumbnails.invalidate(noteId);
                if(current==null)showLibrary();});});
    }
    private void scheduleModifiedRefresh(LibraryItem item){
        if(item==null)return;final String id=item.id;final boolean note=item.isNote();final Context app=getApplicationContext();final String expected=libraryRevision;
        worker.execute(()->{refreshModifiedInBackground(app,id,note);LibraryStore.State latest=LibraryStore.load(app);runOnUiThread(()->{if(dead)return;
            if(thumbnails!=null)thumbnails.invalidate(id);
            if(current!=null){reloadLibraryOnResume=true;return;}
            if(!expected.equals(libraryRevision))return;
            applyLibraryState(latest);populate();
        });});
    }
    private static long refreshModifiedInBackground(Context app,String id,boolean note){
        long latest=0;File base=app.getFilesDir();
        if(note)latest=newestModified(new File(new File(base,"notes"),id),0);
        else{File[] files=base.listFiles();if(files!=null)for(File value:files)if(value.isFile()&&(value.getName().equals(id+".pdf")||value.getName().startsWith(id+"-")&&value.getName().contains(".ink")||value.getName().equals(id+".reader")||value.getName().equals(id+".reader.bak")||value.getName().equals(id+".reader.new")))latest=Math.max(latest,value.lastModified());if(ReaderStore.hasPending(base,id))latest=Math.max(latest,System.currentTimeMillis());}
        if(latest>0)try{LibraryStore.touchModified(app,id,latest);}catch(IOException ignored){}
        return latest;
    }
    private static long newestModified(File file,int depth){if(file==null||!file.exists()||depth>6)return 0;long newest=file.lastModified();if(file.isDirectory()){File[] children=file.listFiles();if(children!=null)for(File child:children)newest=Math.max(newest,newestModified(child,depth+1));}return newest;}
}
