package cn.qingyue.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** One strip for the editor, its companion pane and PDF. All buttons keep their real listeners. */
final class AdaptiveToolbar extends LinearLayout {
    interface UsePen { void use(NotePenPresets.Preset pen); }
    private final SharedPreferences preferences;
    private static final String ORDER = "global_v1";
    private Runnable browseFiles,paste;
    private boolean selectionActive;
    private final SharedPreferences.OnSharedPreferenceChangeListener inkListener=(p,key)->{
        if(key==null||key.startsWith("ink."))updateEraser(p);
    };
    void selectionTools(boolean active){
        if(active==selectionActive)return;
        selectionActive=active;
        IconButton selected=buttons.get("lassoActions");
        if(selected!=null)selected.setActive(active);
        requestLayout();
    }
    private void updateEraser(SharedPreferences prefs){
        String filter=InkOptions.filterTitle(prefs);
        for(String id:new String[]{"eraser","eraserActions"}){
            IconButton eraser=buttons.get(id);
            if(eraser==null)continue;
            String title=names.get(id);
            eraser.setVisualLabel(filter==null||"eraserActions".equals(id)?title:filter);
            eraser.setContentDescription(title+(filter==null?"":("，"+filter))+"，再次点按调整");
        }
    }
    void setPaste(Runnable paste){this.paste=paste;}
    interface InkPalette { int[] colors(); }
    private InkPalette palette;
    private CardDialog options;
    void setInkPalette(InkPalette palette){ this.palette=palette; }
    private final SharedPreferences.OnSharedPreferenceChangeListener orderListener=(prefs,name)->{
        if (ORDER.equals(name) || name == null) bind();
    };
    private final Map<String,IconButton> buttons = new LinkedHashMap<>();
    private final Map<String,String> names = new LinkedHashMap<>();
    private final IconButton left, undo, redo, more;
    private final LinearLayout middle;
    private final int height;
    private ArrayList<String> pinned;
    private ToolPalette dialog;
    private final Map<String,NotePenPresets.Preset> quickPens=new LinkedHashMap<>();
    interface CurrentPen {NotePenPresets.Preset read();}
    private CurrentPen current;
    private UsePen penUser;
    private final SharedPreferences.OnSharedPreferenceChangeListener penListener=(p,k)->{
        if("penBox".equals(k))post(()->{if(isAttachedToWindow()){loadFavorites();bind();}});
    };
    private final OnLongClickListener edit = v -> { open(ToolPalette.Page.EDIT); return true; };

    AdaptiveToolbar(Context context, int height, IconButton left, IconButton undo, IconButton redo) {
        super(context);
        this.height = dp(height);
        this.left = left;
        this.undo = undo;
        this.redo = redo;
        preferences = context.getSharedPreferences("editor_strips", Context.MODE_PRIVATE);
        if (!preferences.contains(ORDER)) {
            String unified=ToolbarOrder.migrate(preferences.getString("note",null),preferences.getString("pdf",null));
            preferences.edit().putString(ORDER,unified).apply();
        }
        setGravity(Gravity.CENTER_VERTICAL);
        setBackground(NoteDialogs.shape(context,AppColors.SURFACE,16));
        more = new IconButton(context,"more","更多工具，长按自定义工具栏");
        more.setVisualLabel("更多");
        more.setOnClickListener(v -> open(ToolPalette.Page.MORE));
        middle = NoteDialogs.row(context);
        fixed(left);
        addView(middle,new LayoutParams(0,this.height,1));
        fixed(undo);
        fixed(redo);
        fixed(more);
        middle.setOnLongClickListener(edit);
        setOnLongClickListener(edit);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private void fixed(IconButton b) {
        b.setOnLongClickListener(edit);
        addView(b,new LayoutParams(dp(48),height));
    }
    void command(String id,String glyph,String label,String description,Runnable action){
        IconButton button=new IconButton(getContext(),glyph,description);
        button.setVisualLabel(label);
        button.setOnClickListener(v->action.run());
        add(id,label,button);
    }
    void addPageManager(boolean infinite,Runnable open){
        String label=infinite?"画布管理":"页面管理";
        command("pageManager","sidebar",label,label,open);
    }
    void add(String id,String name,IconButton b) {
        buttons.put(id,b);
        names.put(id,name);
        b.setOnLongClickListener(edit);
    }
    void addAll(LinearLayout bar) {
        while (bar.getChildCount() > 0) {
            IconButton b = (IconButton)bar.getChildAt(0);
            bar.removeViewAt(0);
            String id = b.toolKind();
            add(buttons.containsKey(id) ? id+"Actions" : id,b.caption(),b);
        }
    }
    void addPens(UsePen callback,CurrentPen current) {
        penUser=callback;
        this.current=current;
        if(!buttons.containsKey("penbox")){
            IconButton penbox=new IconButton(getContext(),"penbox","常用笔盒");
            penbox.setVisualLabel("笔盒");
            penbox.setOnClickListener(v->open(ToolPalette.Page.BOX));
            add("penbox","笔盒",penbox);
        }
        NotePenPresets.Preset[] pens = {
            new NotePenPresets.Preset("pen",ToolPreferences.BLACK,2f),
            new NotePenPresets.Preset("pen",0xffd43c32,2f),
            new NotePenPresets.Preset("marker",0xffffd633,18f)
        };
        String[] labels = {"黑笔","红笔","黄荧光"};
        for (int i=0;i<pens.length;i++) {
            NotePenPresets.Preset p=pens[i];
            quickPens.put("quick"+i,p);
            IconButton b=new IconButton(getContext(),p.tool,labels[i]+" · "+p.title());
            b.setInkSample(p.color);b.setVisualLabel(labels[i]);
            b.setOnClickListener(v->callback.use(p));
            add("quick"+i,labels[i]+" · "+p.title(),b);
        }
        loadFavorites();
    }
    private SharedPreferences noteTools(){return getContext().getSharedPreferences("note_tools",Context.MODE_PRIVATE);}
    private void loadFavorites(){
        for(String id:new ArrayList<>(buttons.keySet()))if(id.startsWith("favorite.")){buttons.remove(id);names.remove(id);}
        if(penUser==null)return;
        int number=0;
        for(NotePenPresets.Preset p:NotePenPresets.read(noteTools().getString("penBox",null))){
            String id=ToolbarDraft.id(p);
            String name="笔盒 "+(++number)+" · "+p.title();
            IconButton b=new IconButton(getContext(),p.tool,name);
            b.setVisualLabel("笔 "+number);b.setInkSample(p.color);
            if(android.graphics.Color.red(p.color)+android.graphics.Color.green(p.color)+android.graphics.Color.blue(p.color)<610&&!AppColors.isDark())b.setTint(p.color);
            b.setOnClickListener(v->penUser.use(p));
            add(id,name,b);
        }
    }
    void setFilePicker(Runnable browse) { browseFiles=browse; }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        noteTools().registerOnSharedPreferenceChangeListener(penListener);
        preferences.registerOnSharedPreferenceChangeListener(orderListener);
        SharedPreferences ink=GesturePreferences.open(getContext());
        ink.registerOnSharedPreferenceChangeListener(inkListener);updateEraser(ink);
        loadFavorites();
        bind();
    }
    private String currentOrder(){return preferences.getString(ORDER,ToolbarOrder.DEFAULT);}
    void bind() {
        pinned=ToolbarOrder.read(currentOrder(),buttons.keySet());
        middle.removeAllViews();
        for (String id:pinned) middle.addView(buttons.get(id),new LayoutParams(-2,height));
        // Hidden actions still need a window token for their settings popups.
        for(String id:buttons.keySet())if(!pinned.contains(id)){
            IconButton b=buttons.get(id);b.setVisibility(GONE);
            middle.addView(b,new LayoutParams(-2,height));
        }
        requestLayout();
    }
    boolean save(ToolbarDraft draft) {
        String box=noteTools().getString("penBox",null);
        if(!draft.matches(currentOrder(),box)){
            android.widget.Toast.makeText(getContext(),"其他窗口已更新工具栏或笔盒，请重新打开后调整",android.widget.Toast.LENGTH_LONG).show();
            return false;
        }
        String next=draft.box();
        if(!java.util.Objects.equals(box,next))noteTools().edit().putString("penBox",next).apply();
        preferences.edit().putString(ORDER,draft.order()).apply();
        return true;
    }

    int capacity(ArrayList<String> keys){
        int room=getWidth()-getPaddingLeft()-getPaddingRight();
        if(room<=0)return keys.size();
        for(IconButton b:new IconButton[]{left,undo,redo,more})room-=b.getWidth();
        int count=0;
        for(String key:keys){
            IconButton b=buttons.get(key);
            int w=b==null?dp(48):b.toolWidth();
            if(w<=room){room-=w;count++;}
        }
        return count;
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        int room=MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
        for(IconButton b:new IconButton[]{left,undo,redo,more}) {
            int width=b.toolWidth();
            b.getLayoutParams().width=width;room-=width;
        }
        if (room<dp(48)) {
            room=MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight()-dp(48)*4;
            for(int i=0;i<getChildCount();i++) if(getChildAt(i)!=middle)getChildAt(i).getLayoutParams().width=dp(48);
        }
        if (pinned!=null) for (String id:pinned) {
            IconButton b=buttons.get(id);
            int w=b.toolWidth();
            boolean fits=w<=room;
            b.setVisibility(fits?VISIBLE:GONE);
            if (fits) room-=w;
        }
        // Contextual commands occupy spare space only. Pinned tools stay in their original slots.
        if(pinned!=null)for(String id:new String[]{"lassoActions","trash"}){
            IconButton b=buttons.get(id);
            if(b==null||pinned.contains(id))continue;
            boolean show=selectionActive&&b.isEnabled()&&b.toolWidth()<=room;
            b.setVisibility(show?VISIBLE:GONE);
            if(show)room-=b.toolWidth();
        }
        super.onMeasure(widthSpec,heightSpec);
    }
    static View anchor(View button) {
        if (button.isShown()) return button;
        android.view.ViewParent p=button.getParent();
        while (p!=null && !(p instanceof AdaptiveToolbar)) p=p.getParent();
        return p==null?button:((AdaptiveToolbar)p).more;
    }
    void open(ToolPalette.Page page) {
        if(!isAttachedToWindow())return;
        if(dialog!=null)dialog.dismiss();
        ToolbarDraft draft=new ToolbarDraft(currentOrder(),noteTools().getString("penBox",null),buttons.keySet());
        dialog=new ToolPalette(this,page,draft);
        dialog.show();
    }
    java.util.Set<String> toolIds(){return buttons.keySet();}
    boolean active(String id){return buttons.get(id).isSelected();}
    boolean hidden(String id){return ready(id)&&buttons.get(id).getVisibility()!=VISIBLE;}
    boolean ready(String id){
        switch(id){
            case "browseFiles":return browseFiles!=null&&ready("image");
            case "paste":return paste!=null&&NoteClipboard.get()!=null&&ready("image");
            case "writing":case "eraseFilter":return palette!=null;
            default:IconButton b=buttons.get(id);return b!=null&&b.isEnabled();
        }
    }
    String label(String id){
        switch(id){
            case "image":return "手机相册，从相册插入图片";
            case "browseFiles":return "从文件插入图片";
            case "paste":return "粘贴选区";
            case "lassoActions":return "选区操作";
            case "eraserActions":return "整笔擦";
            case "writing":return "书写手感与试写";
            case "eraseFilter":return "橡皮筛选与自动切笔";
            default:return names.get(id);
        }
    }
    String shortLabel(String id){
        if(id.startsWith("quick"))return buttons.get(id).caption();
        if("header".equals(id))return "标题栏";
        if("image".equals(id))return "相册";
        return label(id);
    }
    NotePenPresets.Preset quick(String id){return quickPens.get(id);}
    NotePenPresets.Preset currentPen(){
        NotePenPresets.Preset pen=current==null?null:current.read();
        return NotePenPresets.valid(pen)?pen:null;
    }
    void applyPen(NotePenPresets.Preset p){if(penUser!=null)penUser.use(p);}
    void runAction(String id) {
        if(!isAttachedToWindow()||!ready(id))return;
        switch(id){
            case "writing":options=InkOptions.writing((android.app.Activity)getContext());break;
            case "eraseFilter":options=InkOptions.eraser((android.app.Activity)getContext(),palette.colors());break;
            case "browseFiles":browseFiles.run();break;
            case "paste":paste.run();break;
            default:buttons.get(id).performClick();
        }
    }
    @Override protected void onDetachedFromWindow(){
        if(options!=null){options.dismiss();options=null;}
        if(dialog!=null){dialog.dismiss();dialog=null;}
        noteTools().unregisterOnSharedPreferenceChangeListener(penListener);
        preferences.unregisterOnSharedPreferenceChangeListener(orderListener);
        GesturePreferences.open(getContext()).unregisterOnSharedPreferenceChangeListener(inkListener);
        super.onDetachedFromWindow();
    }
}
