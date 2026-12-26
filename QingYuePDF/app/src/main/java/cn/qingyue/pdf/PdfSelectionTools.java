package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.widget.Toast;
import cn.qingyue.pdf.NoteActionMenu.Action;
import cn.qingyue.pdf.PdfObjectSelection.Op;

/** Commands for the editable layer on an imported page, never the printed PDF contents. */
final class PdfSelectionTools {
    interface Host {
        void dialog(Dialog dialog);
        void lasso();
        int color();
    }
    private final Activity activity;
    private final PdfReaderView view;
    private final PdfObjectTransfer transfer;
    private final SharedPreferences prefs;
    private final Host host;
    PdfSelectionTools(Activity activity,PdfReaderView view,PdfObjectTransfer transfer,Host host){
        this.activity=activity;this.view=view;this.transfer=transfer;this.host=host;
        prefs=activity.getSharedPreferences("note_tools",Activity.MODE_PRIVATE);
    }
    private void menu(String title,Action... items){
        host.dialog(NoteActionMenu.showActions(activity,view,title,items));
    }
    private void mode(boolean free){
        prefs.edit().putBoolean("lassoFreeform",free).apply();
        view.clearInkSelection();host.lasso();
        Toast.makeText(activity,free?"沿轮廓圈选，拖动选区可移动":"拖出矩形选区，拖动选区可移动",Toast.LENGTH_SHORT).show();
    }
    void options(){
        boolean free=prefs.getBoolean("lassoFreeform",true);
        menu("套索",new Action("○","自由套索",free?"当前使用 · 沿轮廓圈选":"按任意形状圈选",()->mode(true)),
                new Action("□","矩形套索",!free?"当前使用 · 框选区域":"拖出矩形圈选",()->mode(false)),
                new Action("≡","选择哪些对象","笔迹、图形、文本、图片",this::filters),
                new Action("⋯","选区操作","复制、剪切、对齐、旋转、缩放和改色",this::actions),
                pasteAction());
    }
    private void filters(){
        host.dialog(LassoFilterDialog.show(activity,prefs.getInt("lassoFilter",NoteEditorOps.ALL),mask->{
            prefs.edit().putInt("lassoFilter",mask).apply();view.clearInkSelection();host.lasso();
        }));
    }
    void paste(){transfer.paste(host::lasso);}
    private Action pasteAction(){
        boolean enabled=NoteClipboard.get()!=null;
        return new Action("▣","粘贴",enabled?"粘贴到当前可见区域":"可从其他页或笔记复制",enabled?this::paste:null);
    }
    void actions(){
        view.finishGesture();
        if(view.hasPhotoSelection()&&view.groupSelectedPhoto())host.lasso();
        PdfObjectSelection target=view.selectedObjects();
        boolean active=target!=null;
        int count=active?target.count():0;
        boolean spin=active&&target.canRotate();
        menu("选区 · "+count+" 项",
            new Action("○","圈选对象","选择套索方式和对象类型",this::options),
            new Action("＋","复制","可在其他页、笔记或 PDF 中粘贴",active?()->transfer.copy(false):null),
            new Action("✂","剪切","复制并移除选区，可撤销",active?()->transfer.copy(true):null),
            pasteAction(),
            new Action("≡","对齐","至少选择两个对象",count>1?this::align:null),
            new Action("↻","向右旋转 90°","仅笔迹与图形",spin?()->edit(Op.ROTATE_RIGHT):null),
            new Action("↺","向左旋转 90°","仅笔迹与图形",spin?()->edit(Op.ROTATE_LEFT):null),
            new Action("%","缩小至 80%","以选区中心缩放",active?()->view.applySelection(Op.SCALE,.8f,0):null),
            new Action("%","放大至 125%","以选区中心缩放",active?()->view.applySelection(Op.SCALE,1.25f,0):null),
            new Action("●","修改颜色","保留原笔迹透明度，图片不改色",active&&target.photos.cardinality()!=count?this::colors:null),
            new Action("↑","置顶","移到同类对象上方",active?()->edit(Op.FRONT):null),
            new Action("↓","置底","移到同类对象下方",active?()->edit(Op.BACK):null),
            new Action("⌫","删除选区","保留原文，可撤销",active?view::deleteInkSelection:null));
    }
    private void edit(Op op){view.applySelection(op,1,0);}
    private void align(){
        host.dialog(new AlertDialog.Builder(activity).setTitle("对齐到选区")
                .setItems(new String[]{"左对齐","水平居中","右对齐","顶端对齐","垂直居中","底端对齐"},
                        (d,i)->view.applySelection(Op.ALIGN,1,i)).setNegativeButton("取消",null).show());
    }
    private void colors(){
        int[] colors={host.color(),0xff36302b,0xff2464d6,0xffe53935,0xff16805b,0xfff6c343,0xff8e44ad};
        String[] names={"当前颜色","墨色","蓝色","红色","绿色","黄色","紫色"};
        CharSequence[] rows=new CharSequence[colors.length];
        for(int i=0;i<colors.length;i++){
            android.text.SpannableString text=new android.text.SpannableString("●   "+names[i]);
            text.setSpan(new android.text.style.ForegroundColorSpan(colors[i]|0xff000000),0,1,0);
            rows[i]=text;
        }
        host.dialog(new AlertDialog.Builder(activity).setTitle("选区颜色").setItems(rows,
                (d,i)->view.applySelection(Op.COLOR,1,colors[i])).setNegativeButton("取消",null).show());
    }
}
