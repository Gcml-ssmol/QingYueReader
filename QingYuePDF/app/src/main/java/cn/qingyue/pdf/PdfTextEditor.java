package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;
import java.util.UUID;
import cn.qingyue.pdf.ReaderDocument.TextBox;

/** Edits only user-created objects. The original PDF text layer stays searchable and unchanged. */
final class PdfTextEditor implements PdfReaderView.TextBoxListener {
    private final Activity activity;
    private final PdfReaderView view;
    private final SharedPreferences style;
    private AlertDialog dialog;
    private EditorTextForm form;
    private TextBox target;
    private String content;
    private int color,points;
    private Runnable pickText;
    PdfTextEditor(Activity host,PdfReaderView view){
        this.view=view;activity=host;
        style=host.getSharedPreferences("reader_text_style",Activity.MODE_PRIVATE);
        view.setTextBoxListener(this);
    }
    void setPicker(Runnable picker){pickText=picker;}
    void add(String value){
        edit(null,value,String.valueOf(style.getInt("size",20)),style.getInt("color",0xff36302b));
    }
    @Override public void selected(TextBox item){
        edit(item,item.text,String.valueOf(Math.max(6,Math.min(96,Math.round(item.size*600)))),item.color);
    }
    @Override public void moved(TextBox item,float x,float y){
        TextBox next=PdfTextBoxes.move(item,x,y,view.pageHeight(item.page));
        if(!view.changeTextBox(item,next))toast("文字框状态有变化，请重新选择");
    }
    @Override public void placed(int page,float x,float y){
        if(content==null)return;
        try{
            TextBox box=create(null,page,content,points,color);
            if(view.changeTextBox(null,PdfTextBoxes.move(box,x,y,view.pageHeight(page)))){
                content=null;return;
            }
        }catch(IllegalArgumentException invalid){toast(invalid.getMessage());}
        toast("放置失败，已保留编辑内容");
        edit(null,content,String.valueOf(points),color);
    }
    private TextBox create(TextBox old,int page,String text,int size,int color){
        TextBox box=new TextBox(old==null?UUID.randomUUID().toString():old.id,page,text,color,0,0,size/600f,
                old==null?System.currentTimeMillis():old.createdAt);
        if(box.layoutHeight>view.pageHeight(page)+1e-5f)
            throw new IllegalArgumentException("文本超出本页，请缩小字号或分段插入");
        return box;
    }
    private void edit(TextBox old,String text,String size,int ink){
        if(activity.isFinishing()||activity.isDestroyed()||dialog!=null)return;
        EditorTextForm body=new EditorTextForm(activity,text,size,ink,true);
        AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle(old==null?"插入文本框":"编辑文本框")
                .setView(body).setNegativeButton("取消",null).setPositiveButton(old==null?"放置到页面":"保存",null);
        if(old!=null)builder.setNeutralButton("删除",null);
        else if(pickText!=null)builder.setNeutralButton("导入 TXT",null);
        AlertDialog shown=builder.create();
        target=old;form=body;dialog=shown;
        shown.setOnDismissListener(v->{if(dialog==shown){target=null;form=null;dialog=null;}});
        shown.show();
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!body.valid())return;
            String value=body.content.getText().toString();
            try{
                TextBox box=create(old,old==null?view.page():old.page,value,body.points(),body.color());
                if(old==null){
                    content=box.text;color=body.color();points=body.points();
                    view.beginTextPlacement();toast("点按 PDF 页面放置文字");
                }else if(!view.changeTextBox(old,PdfTextBoxes.move(box,old.x,old.y,view.pageHeight(old.page)))){
                    toast("原文字框已变化，请复制文字后重新选择");return;
                }
                style.edit().putInt("size",body.points()).putInt("color",body.color()).apply();
                shown.dismiss();
            }catch(IllegalArgumentException invalid){body.content.setError(invalid.getMessage());}
        });
        if(old!=null)shown.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(view.changeTextBox(old,null))shown.dismiss();
            else toast("文字框状态有变化，请重新选择");
        });
        else if(pickText!=null)shown.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(body.content.length()>0){toast("请先保存或清空当前文字");return;}
            shown.dismiss();pickText.run();
        });
    }
    Bundle capture(){
        if(form==null&&(!view.isPlacingText()||content==null))return null;
        Bundle state=new Bundle();
        state.putString("text",form==null?content:form.content.getText().toString());
        state.putString("size",form==null?String.valueOf(points):form.size.getText().toString());
        state.putInt("color",form==null?color:form.color());
        state.putBoolean("placing",form==null);
        if(target!=null){
            state.putString("id",target.id);state.putInt("page",target.page);
            state.putString("prior",target.text);state.putInt("priorColor",target.color);
            state.putFloat("priorSize",target.size);
        }
        return state;
    }
    void restore(Bundle state,ReaderDocument document){
        if(state==null||dialog!=null)return;
        if(state.getBoolean("placing")){
            content=state.getString("text","");color=state.getInt("color");points=Integer.parseInt(state.getString("size","20"));
            view.beginTextPlacement();return;
        }
        TextBox previous=null;
        if(state.containsKey("id")){
            for(TextBox t:document.textBoxes(state.getInt("page"))){
                if(t.id.equals(state.getString("id"))&&t.text.equals(state.getString("prior"))&&
                        t.color==state.getInt("priorColor")&&t.size==state.getFloat("priorSize")){previous=t;break;}
            }
            if(previous==null)toast("原文字框已更改，草稿将作为新文本框插入");
        }
        edit(previous,state.getString("text",""),state.getString("size","20"),state.getInt("color"));
    }
    void pause(){
        content=null;view.cancelTextPlacement();
        if(dialog!=null){dialog.dismiss();dialog=null;form=null;target=null;}
    }
    private void toast(String text){Toast.makeText(activity,text,Toast.LENGTH_SHORT).show();}
}
