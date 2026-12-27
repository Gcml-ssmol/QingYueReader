package cn.qingyue.pdf;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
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
    private AlertDialog dialog;
    private UsePen penUser;
    private final SharedPreferences.OnSharedPreferenceChangeListener penListener=(p,k)->{
        if("penBox".equals(k))post(()->{if(isAttachedToWindow()){loadFavorites();bind();}});
    };
    private final OnLongClickListener edit = v -> { configure(); return true; };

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
        more.setOnClickListener(v -> overflow());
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
    void addPens(UsePen callback) {
        penUser=callback;
        NotePenPresets.Preset[] pens = {
            new NotePenPresets.Preset("pen",ToolPreferences.BLACK,2f),
            new NotePenPresets.Preset("pen",0xffd43c32,2f),
            new NotePenPresets.Preset("marker",0xffffd633,18f)
        };
        String[] labels = {"黑笔","红笔","黄荧光"};
        for (int i=0;i<pens.length;i++) {
            NotePenPresets.Preset p=pens[i];
            IconButton b=new IconButton(getContext(),p.tool,labels[i]+" · "+p.title());
            b.setTint(p.color);b.setVisualLabel(labels[i]);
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
            String id="favorite."+p.tool+"."+Integer.toHexString(p.color)+"."+Float.floatToIntBits(p.width);
            String name="笔盒 "+(++number)+" · "+p.title();
            IconButton b=new IconButton(getContext(),p.tool,name);
            b.setVisualLabel("笔 "+number);b.setTint(p.color);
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
    private void save(String opened, String base, ArrayList<String> ids) {
        if(!opened.equals(currentOrder())){
            android.widget.Toast.makeText(getContext(),"工具栏已在其他窗口更新，请在最新布局上调整",android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        String updated=ToolbarOrder.merge(base,ids,buttons.keySet());
        preferences.edit().putString(ORDER,updated).apply();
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
    private void overflow() {
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        IconButton image=buttons.get("image");
        if(image!=null&&image.isEnabled()&&image.getVisibility()!=VISIBLE){
            ids.add("image");labels.add("从相册插入图片");
        }
        if(image!=null&&image.isEnabled()&&browseFiles!=null){
            ids.add("browseFiles");labels.add("从文件插入图片");
        }
        IconButton selection=buttons.get("lassoActions");
        if(selection!=null&&selection.isEnabled()&&selection.getVisibility()!=VISIBLE){
            ids.add("lassoActions");labels.add("选区操作");
        }
        if(paste!=null&&NoteClipboard.get()!=null&&image!=null&&image.isEnabled()){
            ids.add("paste");labels.add("粘贴选区");
        }
        ids.add("configure");labels.add("自定义工具栏");
        if(palette!=null){
            ids.add("writing");labels.add("书写手感与试写");
            ids.add("eraseFilter");labels.add("橡皮筛选与自动切笔");
        }
        for(String id:buttons.keySet()) {
            if("image".equals(id)||"lassoActions".equals(id))continue;
            IconButton b=buttons.get(id);
            if(b.getVisibility()!=VISIBLE&&b.isEnabled()){
                ids.add(id);labels.add((b.isSelected()?"已选 · ":"")+names.get(id));
            }
        }
        dialog=new AlertDialog.Builder(getContext()).setTitle("更多工具")
            .setItems(labels.toArray(new String[0]),(d,i)->{
                if ("configure".equals(ids.get(i))) configure();
                else if ("writing".equals(ids.get(i))) options=InkOptions.writing((android.app.Activity)getContext());
                else if ("eraseFilter".equals(ids.get(i))) options=InkOptions.eraser((android.app.Activity)getContext(),palette.colors());
                else if ("browseFiles".equals(ids.get(i))) browseFiles.run();
                else if ("paste".equals(ids.get(i))) paste.run();
                else {IconButton button=buttons.get(ids.get(i));if(button!=null&&button.isEnabled())button.performClick();}
            }).setNegativeButton("关闭",null).show();
    }
    private void configure() {
        final String opened=currentOrder();
        final String[] base={opened};
        ArrayList<String> draft=new ArrayList<>(pinned);
        ScrollView scroll=new ScrollView(getContext());
        LinearLayout rows=NoteDialogs.column(getContext());
        rows.setPadding(dp(18),dp(6),dp(18),dp(6));
        scroll.addView(rows);
        fill(rows,draft);
        dialog=new AlertDialog.Builder(getContext()).setTitle("自定义工具栏")
            .setView(scroll).setNegativeButton("取消",null)
            .setPositiveButton("完成",(d,i)->save(opened,base[0],draft))
            .setNeutralButton("恢复布局",null).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->
            new AlertDialog.Builder(getContext()).setItems(new String[]{"恢复默认","原完整布局"},(d,i)->{
                draft.clear();
                base[0]=i==0?ToolbarOrder.DEFAULT:ToolbarOrder.FULL;
                draft.addAll(ToolbarOrder.read(base[0],buttons.keySet()));
                fill(rows,draft);scroll.scrollTo(0,0);
            }).show());
    }
    private void fill(LinearLayout rows,ArrayList<String> draft) {
        rows.removeAllViews();
        rows.addView(NoteDialogs.label(getContext(),"应用到所有笔记、草稿和 PDF。长按拖动或点箭头排序。各模式只显示可用工具，放不下的收进更多。",13,AppColors.MUTED));
        ArrayList<String> all=new ArrayList<>(draft);
        for(String id:buttons.keySet()) if(!draft.contains(id))all.add(id);
        for(String id:all) {
            boolean shown=draft.contains(id);
            LinearLayout row=NoteDialogs.row(getContext());
            row.setMinimumHeight(dp(50));rows.addView(row,new LayoutParams(-1,-2));
            TextView label=NoteDialogs.label(getContext(),names.get(id),15,shown?AppColors.INK:AppColors.MUTED);
            row.addView(label,new LayoutParams(0,-2,1));
            if(shown){
                row.setOnLongClickListener(v->{
                    ClipData data=ClipData.newPlainText("tool",id);
                    DragShadowBuilder shadow=new DragShadowBuilder(v);
                    return Build.VERSION.SDK_INT>=24?v.startDragAndDrop(data,shadow,v,0):v.startDrag(data,shadow,v,0);
                });
                row.setOnDragListener((v,event)->{
                    Object origin=event.getLocalState();
                    if(!(origin instanceof View)||((View)origin).getParent()!=rows)return false;
                    int action=event.getAction();
                    if(action==DragEvent.ACTION_DRAG_ENTERED)v.setBackgroundColor(AppColors.SOFT);
                    if(action==DragEvent.ACTION_DRAG_EXITED||action==DragEvent.ACTION_DRAG_ENDED)v.setBackgroundColor(0);
                    if(action==DragEvent.ACTION_DROP){
                        int from=rows.indexOfChild((View)origin)-1,to=draft.indexOf(id);
                        if(from>=0&&from<draft.size()&&to>=0){draft.add(to,draft.remove(from)); rows.post(()->fill(rows,draft));}
                    }
                    return true;
                });
                for(int dir:new int[]{-1,1}) {
                    int next=draft.indexOf(id)+dir;
                    IconButton arrow=new IconButton(getContext(),dir<0?"up":"down",(dir<0?"上移":"下移")+names.get(id));
                    arrow.setEnabled(next>=0&&next<draft.size());
                    arrow.setOnClickListener(v->{draft.remove(id);draft.add(next,id);fill(rows,draft);});
                    row.addView(arrow,new LayoutParams(dp(48),dp(48)));
                }
            }
            TextView action=NoteDialogs.label(getContext(),shown?"隐藏":"添加",14,AppColors.ACCENT_DARK);
            action.setContentDescription(action.getText()+names.get(id));action.setGravity(Gravity.CENTER);
            action.setOnClickListener(v->{if(shown)draft.remove(id);else draft.add(id);fill(rows,draft);});
            row.addView(action,new LayoutParams(dp(56),dp(48)));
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
