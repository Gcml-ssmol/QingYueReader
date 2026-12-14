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
    private final String key;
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

    AdaptiveToolbar(Context context, String key, int height, IconButton left, IconButton undo, IconButton redo) {
        super(context);
        this.key = key;
        this.height = dp(height);
        this.left = left;
        this.undo = undo;
        this.redo = redo;
        preferences = context.getSharedPreferences("editor_strips", Context.MODE_PRIVATE);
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
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();noteTools().registerOnSharedPreferenceChangeListener(penListener);
    }
    void bind() {
        pinned=ToolbarOrder.read(preferences.getString(key,null),buttons.keySet());
        middle.removeAllViews();
        for (String id:pinned) middle.addView(buttons.get(id),new LayoutParams(-2,height));
        // Keep overflow buttons attached so settings popups still have a window token.
        for (String id:buttons.keySet()) if (!pinned.contains(id)) {
            IconButton b=buttons.get(id); b.setVisibility(GONE);
            middle.addView(b,new LayoutParams(-2,height));
        }
        requestLayout();
    }
    private void save(ArrayList<String> ids) {
        // A compact companion has no standalone-only header or read-mode commands.
        String saved=preferences.getString(key,"");
        ids=ToolbarOrder.preserveStandalone(saved,ids,"note".equals(key)&&!buttons.containsKey("header"));
        preferences.edit().putString(key,ToolbarOrder.encode(ids)).apply();
        bind();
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
        for(String id:buttons.keySet()) {
            IconButton b=buttons.get(id);
            if(b.getVisibility()!=VISIBLE&&b.isEnabled()){
                ids.add(id);labels.add((b.isSelected()?"已选 · ":"")+names.get(id));
            }
        }
        labels.add("自定义工具栏");
        dialog=new AlertDialog.Builder(getContext()).setTitle("更多工具")
            .setItems(labels.toArray(new String[0]),(d,i)->{
                if (i==ids.size()) configure();
                else {IconButton button=buttons.get(ids.get(i));if(button!=null&&button.isEnabled())button.performClick();}
            }).setNegativeButton("关闭",null).show();
    }
    private void configure() {
        ArrayList<String> draft=new ArrayList<>(pinned);
        ScrollView scroll=new ScrollView(getContext());
        LinearLayout rows=NoteDialogs.column(getContext());
        rows.setPadding(dp(18),dp(6),dp(18),dp(6));
        scroll.addView(rows);
        fill(rows,draft);
        dialog=new AlertDialog.Builder(getContext()).setTitle("自定义工具栏")
            .setView(scroll).setNegativeButton("取消",null)
            .setPositiveButton("完成",(d,i)->save(draft))
            .setNeutralButton("恢复布局",null).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->
            new AlertDialog.Builder(getContext()).setItems(new String[]{"恢复默认","原完整布局"},(d,i)->{
                draft.clear();
                if(i==0)draft.addAll(ToolbarOrder.read(null,buttons.keySet()));
                else for(String id:buttons.keySet()) if(!id.startsWith("quick")&&!id.startsWith("favorite."))draft.add(id);
                fill(rows,draft);scroll.scrollTo(0,0);
            }).show());
    }
    private void fill(LinearLayout rows,ArrayList<String> draft) {
        rows.removeAllViews();
        rows.addView(NoteDialogs.label(getContext(),"长按并拖动排序，或用箭头移动。空间不足时其余工具会放进更多。",13,AppColors.MUTED));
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
        if(dialog!=null){dialog.dismiss();dialog=null;}
        noteTools().unregisterOnSharedPreferenceChangeListener(penListener);
        super.onDetachedFromWindow();
    }
}
