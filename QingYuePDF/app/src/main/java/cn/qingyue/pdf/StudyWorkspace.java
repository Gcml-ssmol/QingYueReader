package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.Executor;

/** The two panes stay attached even when a phone displays just one of them. */
final class StudyWorkspace extends LinearLayout {
    interface Host {
        void readingMode();
        void libraryChanged(String id);
        void jump(ReaderSourceLink source);
        ReaderSourceLink currentSource();
        void imagePicker(String id,String page,boolean files);
    }

    static final class Session {
        final String pdf;
        final LibraryItem item;
        final NoteDocument document;
        final DocumentEditLease lease;
        NoteImageImport images;
        void release(){if(images!=null)images.cancel();lease.close();}
        Session(String pdf,LibraryItem item,NoteDocument document,DocumentEditLease lease){
            this.pdf=pdf;this.item=item;this.document=document;this.lease=lease;
        }
    }

    private final Activity activity;
    private final Context app;
    private final Host host;
    private final Executor io;
    private final SharedPreferences prefs;
    private final String id,title;
    private final View reader,divider;
    private final TextView entry;
    private final int minWidth,threshold,handle;
    private StudyNotePane editor;
    private Session session;
    private String pendingId;
    private Bundle pendingState;
    private int ticket;
    private boolean disposed,retained,noteVisible,wide;
    private float ratio,initialX,startRatio;
    private AlertDialog dialog;

    StudyWorkspace(Activity activity,LibraryItem file,Executor io,View reader,TextView entry,Host host){
        super(activity);
        this.activity=activity;this.reader=reader;this.io=io;this.host=host;this.entry=entry;
        app=activity.getApplicationContext();
        id=file.id;title=file.name;
        prefs=activity.getSharedPreferences("study_pairs",Context.MODE_PRIVATE);
        ratio=prefs.getFloat("ratio."+id,.5f);
        threshold=dp(840);minWidth=dp(360);handle=dp(24);
        addView(reader,new LayoutParams(-1,-1));
        android.widget.FrameLayout grip=new android.widget.FrameLayout(activity);
        View line=new View(activity);line.setBackgroundColor(AppColors.BORDER);
        grip.addView(line,new android.widget.FrameLayout.LayoutParams(dp(1),-1,Gravity.CENTER));
        View knob=new View(activity);knob.setBackground(NoteDialogs.shape(activity,AppColors.MUTED,3));
        grip.addView(knob,new android.widget.FrameLayout.LayoutParams(dp(5),dp(44),Gravity.CENTER));
        divider=grip;divider.setContentDescription("拖动调整两栏宽度，点击恢复等宽");
        divider.setVisibility(GONE);divider.setFocusable(true);
        divider.setOnClickListener(v->{ratio=.5f;saveRatio();requestLayout();});
        divider.setOnTouchListener((v,e)->resize(e));
        addView(divider,new LayoutParams(handle,-1));
        entry.setOnClickListener(v->{
            if(editor==null)start();
            else if(wide)options();
            else showNote(true);
        });
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private void saveRatio(){prefs.edit().putFloat("ratio."+id,ratio).apply();}
    private boolean resize(MotionEvent e){
        int space=getWidth()-handle;
        if(space<=0)return false;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                initialX=e.getRawX();startRatio=reader.getWidth()/(float)space;
                requestDisallowInterceptTouchEvent(true);break;
            case MotionEvent.ACTION_MOVE:
                ratio=StudyLayout.ratio(startRatio+(e.getRawX()-initialX)/space,space,minWidth);requestLayout();break;
            case MotionEvent.ACTION_UP:
                if(Math.abs(e.getRawX()-initialX)<dp(3))divider.performClick();else saveRatio();
                requestDisallowInterceptTouchEvent(false);break;
            case MotionEvent.ACTION_CANCEL:
                ratio=startRatio;requestDisallowInterceptTouchEvent(false);requestLayout();break;
        }
        return true;
    }

    @Override protected void onMeasure(int ws,int hs){
        int width=MeasureSpec.getSize(ws);
        wide=StudyLayout.dual(width,threshold,editor!=null);
        int remaining=width-handle;
        int first=wide?StudyLayout.left(width,handle,minWidth,ratio):width;
        reader.getLayoutParams().width=first;
        reader.setVisibility(wide||editor==null||!noteVisible?VISIBLE:GONE);
        divider.setVisibility(wide?VISIBLE:GONE);
        if(editor!=null){
            editor.getLayoutParams().width=wide?remaining-first:width;
            editor.setVisibility(wide||noteVisible?VISIBLE:GONE);
            editor.wide(wide);
        }
        String label=editor==null?"边读边记":wide?"双栏设置":"看笔记";
        if(pendingId==null&&!label.contentEquals(entry.getText()))entry.setText(label);
        super.onMeasure(ws,hs);
    }

    void showNote(boolean show){noteVisible=show;requestLayout();}
    boolean active(){return session!=null;}
    boolean backToReader(){
        if(editor==null||wide||!noteVisible)return false;
        showNote(false);return true;
    }
    void beginImage(String note,String page,boolean files){host.imagePicker(note,page,files);}
    void image(String note,String page,Uri uri){
        if(session!=null&&session.item.id.equals(note)){showNote(true);editor.image(page,uri);}
        else notifyUser("笔记已切换，未插入图片");
    }
    private void start(){
        String paired=prefs.getString("note."+id,null);
        if(paired==null)choose();else load(paired,null,0);
    }
    void options(){
        if(editor==null){start();return;}
        dialog=new AlertDialog.Builder(activity).setTitle(session.item.name)
            .setItems(new String[]{"插入当前 PDF 页来源","查看摘录并返回原文","切换配对笔记","退出边读边记"},(d,i)->{
                if(i==0)insert(host.currentSource());
                else if(i==1)sources();
                else if(i==2)choose();
                else if(flush())detachNote();
            }).setNegativeButton("取消",null).show();
    }
    private void sources(){
        ArrayList<ReaderSourceLink> links=NoteEditorController.sources(session.document);
        if(links.isEmpty()){notifyUser("在 PDF 中选择文字，点“保存到笔记”即可添加带来源的摘录");return;}
        String[] rows=new String[links.size()];
        for(int i=0;i<rows.length;i++)rows[i]=NoteSourceActions.label(links.get(i));
        dialog=new AlertDialog.Builder(activity).setTitle("返回来源").setItems(rows,(d,i)->{
            ReaderSourceLink link=links.get(i);
            if(id.equals(link.documentId)||flush()){showNote(false);host.jump(link);}
        }).show();
    }
    void insert(ReaderSourceLink link){
        if(editor==null||link==null)return;
        showNote(true);
        editor.insert(link);
    }
    private void choose(){
        dialog=new AlertDialog.Builder(activity).setTitle("边读边记").setItems(new String[]{
                "选择已有笔记","新建分页笔记 · A4","新建无限草稿"},(d,i)->{
            if(i>0){load(null,i==1?"A4":"infinite",0);return;}
            int own=++ticket;
            io.execute(()->{
                ArrayList<LibraryItem> notes=new ArrayList<>();
                for(LibraryItem item:LibraryStore.load(app).items)if(item.isNote()&&!item.isTrashed())notes.add(item);
                activity.runOnUiThread(()->{
                    if(!valid(own))return;
                    if(notes.isEmpty()){notifyUser("还没有可用笔记，请先新建");choose();return;}
                    String[] names=new String[notes.size()];
                    for(int j=0;j<names.length;j++)names[j]=notes.get(j).name+" · "+notes.get(j).pages+" 页";
                    dialog=new AlertDialog.Builder(activity).setTitle("选择已有笔记")
                        .setItems(names,(box,index)->load(notes.get(index).id,null,0)).setNegativeButton("取消",null).show();
                });
            });
        }).setNegativeButton("取消",null).show();
    }
    private boolean valid(int own){return !disposed&&own==ticket&&!activity.isFinishing()&&!activity.isDestroyed();}
    private void load(String target,String paper,long restoreAt){
        if(session!=null&&session.item.id.equals(target)){showNote(true);return;}
        if(pendingId!=null||!flush())return;
        int own=++ticket;
        pendingId=target==null?"":target;
        entry.setEnabled(false);entry.setText("打开中…");
        io.execute(()->{
            DocumentEditLease lease=null;
            long trashed=0;
            try {
                String note=target!=null?target:NoteSourceActions.createNote(app,title,paper).id;
                lease=DocumentEditLease.acquireExclusive(app,note);
                if(restoreAt>0)LibraryStore.mutate(app,items->{
                    for(LibraryItem item:items)if(note.equals(item.id)&&item.isNote()&&item.trashedAt==restoreAt){
                        TrashManager.restore(item,System.currentTimeMillis());return;
                    }
                    throw new IOException("笔记状态已变化，请重新选择");
                });
                LibraryItem found=null;
                for(LibraryItem item:LibraryStore.load(app).items)if(note.equals(item.id)&&item.isNote()){found=item;break;}
                if(found==null)throw new IOException("配对笔记已不存在");
                if(found.isTrashed()){trashed=found.trashedAt;throw new IOException("这份笔记在最近删除中");}
                Session next=new Session(id,found,NoteStore.load(app,note),lease);
                activity.runOnUiThread(()->{
                    if(!valid(own)){next.lease.close();return;}
                    pendingId=null;entry.setEnabled(true);
                    if(!flush()){next.lease.close();return;}
                    attach(next);
                });
                lease=null;
            } catch(IOException|RuntimeException failure){
                final long stamp=trashed;
                activity.runOnUiThread(()->{
                    if(!valid(own))return;
                    pendingId=null;entry.setEnabled(true);requestLayout();
                    AlertDialog.Builder box=new AlertDialog.Builder(activity).setTitle("无法配对笔记")
                        .setMessage(failure.getMessage()).setNegativeButton("取消",null).setNeutralButton("重新选择",(d,i)->choose());
                    if(target!=null)box.setPositiveButton(stamp>0?"恢复笔记":"重试",(d,i)->load(target,null,stamp));
                    dialog=box.show();
                });
            } finally {if(lease!=null)lease.close();}
        });
    }
    private void attach(Session next){
        boolean restored=pendingState!=null&&next.item.id.equals(pendingState.getString("note"));
        if(session!=null)detachNote();
        session=next;
        prefs.edit().putString("note."+id,next.item.id).apply();
        if(!restored)host.readingMode();
        noteVisible=!restored||pendingState.getBoolean("visible",true);
        editor=new StudyNotePane(activity,this,next,io,restored?pendingState:null);
        addView(editor,new LayoutParams(-1,-1));
        if(!restored)NoteMotion.enter(editor);
        pendingState=null;host.libraryChanged(next.item.id);
    }
    void saved(String note){if(!disposed)host.libraryChanged(note);}
    boolean flush(){return editor==null||editor.flush();}
    void trimMemory(){if(editor!=null)editor.trimMemory();}
    void pause(){if(editor!=null)editor.pause();}
    void resume(){if(editor!=null)editor.attachImages();}
    void store(Bundle out){
        if(session==null&&pendingId==null)return;
        Bundle b=pendingState==null?new Bundle():new Bundle(pendingState);
        b.putString("pdf",id);
        b.putString("note",session==null?pendingId:session.item.id);
        b.putBoolean("visible",noteVisible);
        if(editor!=null)editor.store(b);
        out.putBundle("study",b);
    }
    Session retain(){retained=session!=null;return session;}
    void restore(Bundle state,Session previous){
        if(previous!=null&&!id.equals(previous.pdf)){previous.release();previous=null;}
        if(state!=null&&id.equals(state.getString("pdf")))pendingState=state;
        if(previous!=null){attach(previous);return;}
        if(pendingState!=null){
            String note=pendingState.getString("note","");
            if(!note.isEmpty())load(note,null,0);
        }
    }
    private void detachNote(){
        if(editor==null)return;
        editor.close();removeView(editor);
        if(!retained)session.release();
        host.libraryChanged(session.item.id);
        editor=null;session=null;noteVisible=false;requestLayout();
    }
    void close(){
        disposed=true;ticket++;
        if(dialog!=null)dialog.dismiss();
        detachNote();
    }
    void notifyUser(String message){Toast.makeText(activity,message,Toast.LENGTH_SHORT).show();}
}
