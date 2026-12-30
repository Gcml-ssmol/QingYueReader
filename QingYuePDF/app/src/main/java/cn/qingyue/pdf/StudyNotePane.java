package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.concurrent.Executor;

/** Compact host of the same note canvas used by NoteActivity. No separate note format. */
final class StudyNotePane extends LinearLayout implements NoteCanvasView.Host {
    private final Activity activity;
    private final StudyWorkspace workspace;
    private final StudyWorkspace.Session session;
    private final Executor io;
    private final SharedPreferences prefs,gestures;
    private final NoteCanvasView canvas;
    private final AdaptiveToolbar strip;
    private final NoteDocument doc;
    private final TextView status,back;
    private final IconButton undo,redo,palette,stylus,imageButton;
    private EditorTextForm draft;
    private String draftToken;
    private long draftId;
    private final LinkedHashMap<String,IconButton> tools=new LinkedHashMap<>();
    private String tool="pen",lastState="已保存",lastPen="pen";
    private int penInk=ToolPreferences.BLACK;
    private float penWidth=2;
    private int color;
    private float width;
    private boolean closed,failed,penOnly;
    private int syncedCount,syncedPage;
    private AlertDialog dialog;
    private NotePageManager manager;
    private final UndoNotice undoNotice=new UndoNotice();

    StudyNotePane(Activity activity,StudyWorkspace workspace,StudyWorkspace.Session session,Executor io,Bundle state) {
        super(activity);
        this.activity=activity;this.workspace=workspace;this.session=session;this.io=io;
        prefs=activity.getSharedPreferences("note_tools",Context.MODE_PRIVATE);
        gestures=GesturePreferences.open(activity);
        doc=session.document;syncedCount=session.item.pages;syncedPage=session.item.page;
        penOnly=gestures.getBoolean("stylusOnly",true);
        setOrientation(VERTICAL);setBackgroundColor(AppColors.BACKGROUND);
        LinearLayout header=NoteDialogs.row(activity);
        header.setPadding(dp(6),dp(5),dp(6),dp(5));
        back=NoteDialogs.label(activity,"看原文",14,AppColors.ACCENT_DARK);
        back.setGravity(Gravity.CENTER);back.setOnClickListener(v->workspace.showNote(false));
        header.addView(back,new LayoutParams(dp(78),dp(48)));
        LinearLayout titles=NoteDialogs.column(activity);
        TextView name=NoteDialogs.label(activity,session.item.name,15,AppColors.INK);
        name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);titles.addView(name);
        status=NoteDialogs.label(activity,lastState,12,AppColors.MUTED);status.setSingleLine(true);titles.addView(status);
        titles.setOnClickListener(v->{if(failed)canvasRetry();else pages();});
        header.addView(titles,new LayoutParams(0,-2,1));
        header.addView(icon("plus","在当前页后加页",v->addPage()),new LayoutParams(dp(48),dp(48)));
        header.addView(icon("more","配对笔记与来源",v->workspace.options()),new LayoutParams(dp(48),dp(48)));
        addView(header,new LayoutParams(-1,-2));

        canvas=NoteEditorController.create(activity,doc,session.item.id,this);
        int h=NoteEditorController.height(activity);
        undo=icon("undo","撤销笔记操作",v->canvas.undo());
        redo=icon("redo","重做笔记操作",v->canvas.redo());
        IconButton pages=icon(doc.infinite()?"fit":"sidebar",doc.infinite()?"回到画布原点":"笔记页面",v->pages());
        pages.setVisualLabel(doc.infinite()?"定位":"页面");undo.setVisualLabel("撤销");redo.setVisualLabel("重做");
        strip=new AdaptiveToolbar(activity,h,pages,undo,redo);
        strip.setPaste(this::pasteSelection);
        strip.addPageManager(doc.infinite(),()->manager=NotePageManager.open(activity,doc,canvas,false));
        strip.command("eraserActions","eraser","整笔擦","整笔擦除",()->{
            prefs.edit().putBoolean("wholeStrokeEraser",true).apply();select("eraser");
        });
        strip.setInkPalette(()->InkOptions.colors(doc.items(),null));
        String[] ids={"pen","ballpoint","pencil","marker","eraser","hand","lasso","select","line","circle","rectangle","arrow"};
        String[] labels={"钢笔","圆珠笔","铅笔","荧光笔","橡皮","移动","套索","选择","直线","圆形","矩形","箭头"};
        for(int i=0;i<ids.length;i++){
            String id=ids[i];
            IconButton button=add(strip,id,labels[i],()->{
                if(id.equals(tool)&&"lasso".equals(tool))lassoOptions();
                else if(id.equals(tool)&&"eraser".equals(tool))eraserOptions();
                else if(id.equals(tool)&&adjustable())size();
                else select(id);
            });
            tools.put(id,button);
        }
        palette=add(strip,"color","颜色",this::colors);
        add(strip,"width","粗细",this::size);
        add(strip,"penbox","笔盒",this::pens);
        add(strip,"text","文本",this::text);
        if(session.images==null)session.images=new NoteImageImport(activity,session.item.id);
        imageButton=add(strip,"image","相册",()->pickImage(false));
        strip.setFilePicker(()->pickImage(true));
        stylus=add(strip,"stylus","仅手写笔",()->{
            penOnly=!penOnly;
            gestures.edit().putBoolean("stylusOnly",penOnly).apply();
            apply();workspace.notifyUser(penOnly?"仅手写笔绘制":"允许手指绘制");
        });
        add(strip,"fit","适配",canvas::fit);
        add(strip,"search","缩放",()->choices("缩放",new String[]{"50%","100%","150%","200%","300%"},i->canvas.setZoomPercent(new int[]{50,100,150,200,300}[i])));
        IconButton actions=icon("lasso","选区操作",v->selection());actions.setVisualLabel("选区");strip.add("lassoActions","选区",actions);
        add(strip,"trash","删除选区",()->{if(canvas.selectionCount()>0)canvas.deleteSelection();else canvas.deleteSelected();});
        strip.addPens(this::use,()->InkOptions.pen(tool)?new NotePenPresets.Preset(tool,color,width):null);
        strip.bind();
        addView(strip,new LayoutParams(-1,dp(h)));
        LayoutParams paper=new LayoutParams(-1,0,1);paper.setMargins(0,dp(6),dp(5),dp(6));
        addView(NoteEditorController.pane(canvas),paper);
        attachImages();
        if(state==null)select("pen");
        else{
            lastPen=state.getString("lastPen","pen");penInk=state.getInt("penInk",ToolPreferences.BLACK);penWidth=state.getFloat("penWidth",2);
            tool=state.getString("tool","pen");width=state.getFloat("width",2);color=state.getInt("color",ToolPreferences.BLACK);
            penOnly=state.getBoolean("penOnly",penOnly);apply();
            if(state.containsKey("draft"))canvas.post(()->{
                if(closed)return;
                long selected=state.getLong("draftId");
                if(!doc.pageToken(doc.currentPage()).equals(state.getString("draftToken"))||
                    (selected>0&&!canvas.selectText(selected))){
                    workspace.notifyUser("原页面已变更，已将草稿保留在新文本框中");
                    select("pen");
                }
                text();draft.content.setText(state.getString("draft"));
                if(state.containsKey("draftSize"))draft.size.setText(state.getString("draftSize"));
                if(state.containsKey("draftColor"))draft.color(state.getInt("draftColor"));
            });
        }
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void canvasRetry(){canvas.retrySave();}
    private IconButton icon(String id,String label,OnClickListener click){
        IconButton b=new IconButton(activity,id,label);b.setOnClickListener(click);return b;
    }
    private IconButton add(AdaptiveToolbar bar,String id,String label,Runnable action){
        IconButton b=icon(id,label,v->action.run());b.setVisualLabel(label);bar.add(id,label,b);return b;
    }
    void wide(boolean wide){back.setVisibility(wide?GONE:VISIBLE);}
    private void addPage(){canvas.insertPage(doc.currentPage()+1);}
    private void pages(){
        boolean infinite=doc.infinite();
        if(infinite&&doc.pageCount()==1){canvas.resetOrigin();return;}
        manager=NotePageManager.open(activity,doc,canvas,false);
    }
    private interface Pick {void accept(int which);}
    private void choices(String title,String[] rows,Pick pick){
        dialog=new AlertDialog.Builder(activity).setTitle(title).setItems(rows,(d,i)->{if(!closed)pick.accept(i);})
            .setNegativeButton("取消",null).show();
    }
    private boolean adjustable(){return !"hand".equals(tool)&&!"select".equals(tool)&&!"lasso".equals(tool);}
    private void select(String id){
        tool=id;
        if(adjustable()){
            color=ToolPreferences.color(prefs,id,"color",ToolPreferences.BLACK);
            String key="pen".equals(id)||"marker".equals(id)||"eraser".equals(id)?id:id+"Size";
            width=prefs.getFloat(key,"marker".equals(id)?18:"eraser".equals(id)?30:2);
        }
        apply();
    }
    @Override public void eraserFinished(){
        if(!closed&&"eraser".equals(tool)&&InkOptions.returnPen(gestures)){
            tool=lastPen;color=penInk;width=penWidth;apply();
        }
    }
    private void apply(){
        if(InkOptions.pen(tool)){lastPen=tool;penInk=color;penWidth=width;}
        NoteEditorController.configure(canvas,false,tool,color,width,penOnly,gestures.getBoolean("twoFingerUndo",true),
            gestures.getBoolean("twoFingerUndoTwice",false),prefs.getBoolean("wholeStrokeEraser",false),
            prefs.getFloat("eraser",30),prefs.getBoolean("lassoFreeform",true),prefs.getInt("lassoFilter",NoteCanvasView.LASSO_ALL));
        for(String id:tools.keySet())tools.get(id).setActive(id.equals(tool));
        stylus.setActive(penOnly);palette.setInkSample(color);changed();
    }
    private void colors(){
        int[] values={ToolPreferences.BLACK,0xffd43c32,0xff2464d6,0xff16805b,0xfff6c343,0xff8e44ad};
        choices("笔迹颜色",new String[]{"墨黑","朱红","蓝色","绿色","金黄","紫色"},i->{
            if(!adjustable()||"eraser".equals(tool))select("pen");
            color=values[i];ToolPreferences.saveColor(prefs,tool,color);apply();
        });
    }
    private void eraserOptions(){
        boolean whole=prefs.getBoolean("wholeStrokeEraser",false);
        choices("橡皮设置",new String[]{whole?"局部擦除":"局部擦除 · 当前",
                whole?"整笔擦除 · 当前":"整笔擦除","调整橡皮大小","筛选与自动切笔"},index->{
            if(index==2)size();
            else if(index==3)strip.runAction("eraseFilter");
            else{
                prefs.edit().putBoolean("wholeStrokeEraser",index==1).apply();
                select("eraser");
            }
        });
    }
    private void size(){
        if(!adjustable())select("pen");
        float[] values="marker".equals(tool)?new float[]{6,12,18,26,40,60}:
            "eraser".equals(tool)?new float[]{8,16,30,48,72,100}:new float[]{.5f,1,1.5f,2,3,5,8,12};
        String[] names=new String[values.length];for(int i=0;i<names.length;i++)names[i]=values[i]+" pt";
        choices("工具粗细",names,i->{
            width=values[i];
            String key="pen".equals(tool)||"marker".equals(tool)||"eraser".equals(tool)?tool:tool+"Size";
            prefs.edit().putFloat(key,width).apply();apply();
        });
    }
    private void use(NotePenPresets.Preset p){tool=p.tool;color=p.color;width=p.width;apply();}
    private void pens(){strip.open(ToolPalette.Page.BOX);}
    private void pasteSelection(){NotePaste.start(canvas,()->select("lasso"));}
    private void lassoOptions(){
        choices("套索",new String[]{"自由套索","矩形套索","选择哪些对象","选区操作"},i->{
            if(i==3){selection();return;}
            if(i==2){
                dialog=LassoFilterDialog.show(activity,prefs.getInt("lassoFilter",NoteEditorOps.ALL),mask->{
                    prefs.edit().putInt("lassoFilter",mask).apply();canvas.setLassoFilter(mask);
                });
                return;
            }
            prefs.edit().putBoolean("lassoFreeform",i==0).apply();select("lasso");
        });
    }
    private void selection(){
        choices("选区操作",new String[]{"复制","剪切","粘贴","对齐","向右旋转 90° · 笔迹和图形","向左旋转 90° · 笔迹和图形","置顶","置底","缩小至 80%","放大至 125%","修改颜色","删除选区"},i->{
            if(i<2)NotePaste.copy(canvas,i==1);
            else if(i==2)pasteSelection();
            else if(i==3)choices("对齐到选区",new String[]{"左对齐","水平居中","右对齐","顶端对齐","垂直居中","底端对齐"},canvas::alignSelection);
            else if(i<6)canvas.rotateSelection(i==4);
            else if(i==6)canvas.bringSelectionForward();
            else if(i==7)canvas.sendSelectionBackward();
            else if(i<10)canvas.scaleSelection(i==8?.8f:1.25f);
            else if(i==10){
                int[] colors={color,0xff36302b,0xff2464d6,0xffe53935,0xff16805b,0xfff6c343,0xff8e44ad};
                choices("选区颜色",new String[]{"当前颜色","墨色","蓝色","红色","绿色","黄色","紫色"},n->canvas.recolorSelection(colors[n]));
            }else if(canvas.selectionCount()>0)canvas.deleteSelection();else canvas.deleteSelected();
        });
    }
    private void text(){
        canvas.finishGesture();
        NoteDocument.Item old=canvas.selectedText();
        EditorTextForm field=new EditorTextForm(activity,old==null?"":old.text,
                String.valueOf(old==null?20:(int)old.width),old==null?color:old.color,false);
        draft=field;draftToken=doc.pageToken(doc.currentPage());draftId=old==null?0:old.id;
        dialog=new AlertDialog.Builder(activity).setTitle("笔记文本").setView(field).setNegativeButton("取消",null)
            .setPositiveButton("完成",null).show();
        dialog.setOnDismissListener(d->{if(draft==field)draft=null;});
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(field.valid()&&canvas.putText(field.content.getText().toString(),field.points(),field.color())){
                select("select");dialog.dismiss();
            }
        });
    }
    private void pickImage(boolean files){
        if(closed||session.images.busy())return;
        canvas.finishGesture();
        workspace.beginImage(session.item.id,doc.pageToken(doc.currentPage()),files);
    }
    void image(String page,Uri uri){session.images.start(uri,page);}
    void attachImages(){
        if(closed)return;
        session.images.attach(canvas,new NoteImageImport.Host(){
            public void progress(boolean busy){
                imageButton.setEnabled(!busy);
                imageButton.setContentDescription(busy?"正在导入图片":NoteImageImport.LABEL);
            }
            public void inserted(){
                select("select");workspace.notifyUser("已插入图片，拖动可移动，拖动四角可缩放");
            }
            public void failed(String reason){error(reason);}
        });
    }
    void insert(ReaderSourceLink link){
        Runnable add=()->{
            if(!closed&&canvas.insertSource(link)>0){select("select");canvas.retrySave();}
        };
        if(canvas.getWidth()>0&&canvas.getHeight()>0)add.run();
        else canvas.addOnLayoutChangeListener(new OnLayoutChangeListener(){
            @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int orr,int ob){
                if(r>l&&b>t){v.removeOnLayoutChangeListener(this);add.run();}
            }
        });
    }
    @Override public void gestureUndone(){
        long revision=doc.revision();
        undoNotice.show(canvas,()->!closed&&doc.revision()==revision&&canvas.canRedo(),canvas::redo);
    }
    @Override public void changed(){
        if(closed||canvas==null)return;
        undo.setEnabled(canvas.canUndo());redo.setEnabled(canvas.canRedo());
        strip.selectionTools(canvas.hasSelection());
        status.setText((doc.infinite()?"无限画布":(doc.currentPage()+1)+" / "+doc.pageCount())+" · "+lastState);
    }
    @Override public void viewportPageChanged(int page){changed();}
    @Override public void pageChanged(){changed();syncIndex();}
    @Override public void error(String message){if(!closed)workspace.notifyUser(message);}
    @Override public void saveStateChanged(boolean saving,String error){
        if(closed)return;
        failed=error!=null;
        lastState=failed?"保存失败，点击重试":saving?"保存中…":"已保存";
        status.setTextColor(failed?0xffbf3939:AppColors.MUTED);changed();
        if(!saving&&!failed&&!canvas.pageChangePending())syncIndex();
    }
    private void syncIndex(){
        int count=doc.pageCount(),page=doc.currentPage();
        if(count==syncedCount&&page==syncedPage)return;
        syncedCount=count;syncedPage=page;
        String id=session.item.id;
        Context app=activity.getApplicationContext();
        io.execute(()->{
            try{
                LibraryStore.mutate(app,items->{
                    for(LibraryItem item:items)if(item.isNote()&&!item.isTrashed()&&id.equals(item.id)){
                        item.pages=count;item.page=page;return;
                    }
                });
                activity.runOnUiThread(()->{if(!closed)workspace.saved(id);});
            }catch(IOException|RuntimeException problem){
                activity.runOnUiThread(()->{syncedCount=-1;error("笔记已保存，资料库页数暂未更新");});
            }
        });
    }
    void store(Bundle b){
        if(draft!=null){
            b.putString("draft",draft.content.getText().toString());b.putString("draftSize",draft.size.getText().toString());b.putInt("draftColor",draft.color());b.putString("draftToken",draftToken);b.putLong("draftId",draftId);
        }
        b.putString("lastPen",lastPen);b.putInt("penInk",penInk);b.putFloat("penWidth",penWidth);
        b.putString("tool",tool);b.putInt("color",color);b.putFloat("width",width);b.putBoolean("penOnly",penOnly);}
    boolean endReadingSelection(){return canvas.endReadingSelection();}
    void pause(){endReadingSelection();session.images.detach();canvas.retrySave();NoteEditorController.remember(canvas,session.item.id);}
    boolean flush(){return canvas.save();}
    void trimMemory(){canvas.trimMemory();}
    void close(){if(manager!=null)manager.dismiss();session.images.detach();NoteEditorController.remember(canvas,session.item.id);undoNotice.dismiss();if(dialog!=null)dialog.dismiss();canvas.dispose();closed=true;}
}
