package cn.qingyue.pdf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.LinearLayout.LayoutParams;
import android.widget.TextView;
import android.widget.Toast;

import java.util.BitSet;

import static cn.qingyue.pdf.NoteDialogs.*;

/** A virtualized page overview. No page contents, images or IDs leave the app during a drag. */
final class NotePageManager extends Dialog {
    private final Activity owner;
    /** The grid owns interaction; the editor owns whether a page change is an in-memory
     * note operation or a transactional PDF rewrite. */
    interface Pages {
        int pageCount();
        int currentPage();
        int limit();
        boolean infinite();
        boolean canAdd();
        void select(int page);
        void insert();
        boolean change(NoteDocument.PageChange action,int[] pages,int destination);
        View preview();
        void bind(View view,int page);
        default boolean pdf(){return false;}
        default void close(){}
        default void visible(int first,int last){}
    }
    private final Pages doc;
    private final GridView grid;
    private final TextView title,hint;
    private final Button select,all,move,duplicate,remove,add;
    private final boolean readOnly;
    private final BitSet checked=new BitSet();
    private final PageAdapter adapter=new PageAdapter();
    private final String unit;
    private boolean multi;
    private int dragSource=-1,dragTarget=-1,previewHeight;
    private AlertDialog prompt;

    static NotePageManager open(Activity activity,NoteDocument doc,NoteCanvasView editor,boolean readOnly){
        editor.finishGesture();
        return open(activity,new Pages(){
            public int pageCount(){return doc.pageCount();}
            public int currentPage(){return doc.currentPage();}
            public int limit(){return NoteDocument.pageLimit();}
            public boolean infinite(){return doc.infinite();}
            public boolean canAdd(){return doc.canAddPage();}
            public void select(int page){editor.selectPage(page);}
            public void insert(){editor.insertPage(doc.currentPage()+1);}
            public boolean change(NoteDocument.PageChange action,int[] pages,int destination){return editor.changePages(action,pages,destination);}
            public View preview(){return new NotePagePreviewView(activity,doc,editor.noteId(),0);}
            public void bind(View view,int page){((NotePagePreviewView)view).bindPage(page);}
        },readOnly);
    }
    static NotePageManager open(Activity activity,Pages doc,boolean readOnly){
        NotePageManager manager=new NotePageManager(activity,doc,readOnly);
        manager.show();
        manager.reveal(doc.currentPage());
        return manager;
    }
    private NotePageManager(Activity a,Pages pages,boolean locked){
        super(a);
        owner=a;doc=pages;readOnly=locked;
        unit=doc.infinite()?" 张画布":" 页";
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=column(a);
        body.setPadding(d(14),d(8),d(14),d(12));body.setBackground(shape(a,AppColors.SURFACE,20));
        LinearLayout header=row(a);
        title=label(a,"",18,AppColors.INK);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title,new LayoutParams(0,-2,1));
        header.addView(command("跳转",false,()->number(null)));
        select=command("多选",false,()->{multi=!multi;checked.clear();refresh();});
        header.addView(select,spaced());
        IconButton close=new IconButton(a,"close","关闭页面管理");
        close.setOnClickListener(v->dismiss());header.addView(close,new LayoutParams(d(48),d(48)));body.addView(header);
        hint=label(a,"",13,AppColors.MUTED);hint.setPadding(d(2),d(6),d(2),d(10));
        body.addView(hint);
        grid=new GridView(a);grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(d(10));grid.setVerticalSpacing(d(10));
        grid.setPadding(0,d(4),0,d(4));grid.setClipToPadding(true);grid.setSelector(new ColorDrawable(0));
        grid.setAdapter(adapter);
        if(doc.pdf())grid.setOnScrollListener(new android.widget.AbsListView.OnScrollListener(){
            public void onScrollStateChanged(android.widget.AbsListView list,int state){}
            public void onScroll(android.widget.AbsListView list,int first,int visible,int count){
                if(visible>0)doc.visible(first,first+visible-1);
            }
        });
        grid.setOnItemClickListener((parent,v,pos,id)->{
            if(pos<0||pos>=doc.pageCount())return;
            if(multi){checked.flip(pos);refresh();}
            else {doc.select(pos);dismiss();}
        });
        if(!readOnly){
            grid.setOnItemLongClickListener((parent,v,pos,id)->{
                if(multi||doc.pageCount()<2)return false;
                dragSource=pos;
                View.DragShadowBuilder drag=new View.DragShadowBuilder(v);
                boolean started=Build.VERSION.SDK_INT>=24?v.startDragAndDrop(null,drag,this,0):v.startDrag(null,drag,this,0);
                if(!started)dragSource=-1;
                return started;
            });
            grid.setOnDragListener(this::onDrag);
        }
        body.addView(grid,new LayoutParams(-1,0,1));
        HorizontalScrollView scroll=new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actions=row(a);
        all=command("全选",false,()->{
            if(checked.cardinality()==doc.pageCount())checked.clear();else checked.set(0,doc.pageCount());
            refresh();
        });
        move=command("移动到",true,()->number(NoteDocument.PageChange.MOVE));
        duplicate=command("复制到",false,()->number(NoteDocument.PageChange.COPY));
        remove=command("删除",false,this::confirmDelete);
        add=command(doc.infinite()?"新建画布":"在当前页后加页",true,()->{
            dismiss();
            doc.insert();
        });
        actions.addView(add);actions.addView(all);
        actions.addView(move,spaced());actions.addView(duplicate,spaced());actions.addView(remove,spaced());
        scroll.addView(actions);scroll.setPadding(0,d(8),0,0);
        scroll.setVisibility(readOnly?View.GONE:View.VISIBLE);body.addView(scroll,new LayoutParams(-1,-2));
        setContentView(body,new ViewGroup.LayoutParams(-1,-1));
        if(getWindow()!=null)getWindow().setBackgroundDrawable(new ColorDrawable(0));
        refresh();
    }

    private LayoutParams spaced(){LayoutParams p=new LayoutParams(-2,-2);p.setMarginStart(d(6));return p;}
    private int d(int size){return dp(owner,size);}
    private Button command(String name,boolean primary,Runnable action){
        Button b=button(owner,name,primary);
        b.setMinWidth(d(48));b.setMinimumWidth(d(48));b.setPadding(d(11),d(6),d(11),d(6));
        b.setOnClickListener(v->action.run());return b;
    }
    @Override protected void onStart(){
        super.onStart();
        Window w=getWindow();if(w==null)return;
        Rect frame=UiMetrics.visibleFrame(owner.getWindow().getDecorView(),w.getDecorView());
        if(frame.width()<=0||frame.height()<=0)return;
        int width=Math.min(d(904),Math.max(frame.width()-d(28),frame.width()*9/10));
        int height=Math.min(d(960),Math.max(frame.height()-d(36),frame.height()*9/10));
        previewHeight=Math.min(d(172),Math.max(d(84),height-d(212)));
        int columns=Math.max(1,(width-d(18))/d(134));
        grid.setNumColumns(columns);
        int rows=(doc.pageCount()-1)/columns+1;
        int extra=owner.getResources().getConfiguration().fontScale>1.25f?d(76):0;
        if(rows<=3)height=Math.min(height,rows*(previewHeight+d(54))+d(readOnly?122:182)+extra);
        hint.setVisibility(height<d(415)?View.GONE:View.VISIBLE);
        w.setLayout(width,height);
        NoteMotion.enter(w.getDecorView());
    }
    @Override protected void onStop(){
        if(prompt!=null){prompt.dismiss();prompt=null;}
        doc.close();
        super.onStop();
    }
    private void reveal(int page){grid.post(()->{if(isShowing())grid.setSelection(Math.min(page,doc.pageCount()-1));});}
    private void refresh(){
        int count=doc.pageCount(),n=checked.cardinality();
        title.setText(multi?"已选 "+n+" / "+count:(doc.infinite()?"画布管理":"页面管理")+" · "+count);
        hint.setText(multi?"点按选择，移动与复制会保留原顺序":readOnly?"点按缩略图跳转":"点按跳转，长按拖动调序。多选可批量移动、复制或删除");
        select.setVisibility(readOnly?View.GONE:View.VISIBLE);select.setText(multi?"完成":"多选");
        add.setVisibility(multi?View.GONE:View.VISIBLE);
        enabled(add,doc.canAdd());
        all.setText(n==count?"取消全选":"全选");
        for(Button b:new Button[]{all,move,duplicate,remove})b.setVisibility(multi?View.VISIBLE:View.GONE);
        enabled(move,n>0&&n<count);enabled(duplicate,n>0);enabled(remove,n>0&&n<count);
        if(multi&&n==count)hint.setText("已全部选中，可复制。移动或删除时需至少保留一页");
        adapter.notifyDataSetChanged();
    }
    private void enabled(Button b,boolean on){b.setEnabled(on);b.setAlpha(on?1f:.4f);}
    private int[] indices(){
        int[] result=new int[checked.cardinality()];
        int k=0;
        for(int i=checked.nextSetBit(0);i>=0;i=checked.nextSetBit(i+1))result[k++]=i;
        return result;
    }
    private void apply(NoteDocument.PageChange action,int[] pages,int destination){
        if(doc.pdf())dismiss();
        if(!doc.change(action,pages,destination)||doc.pdf())return;
        checked.clear();multi=false;refresh();
        reveal(action==NoteDocument.PageChange.DELETE?doc.currentPage():destination);
    }

    private void number(NoteDocument.PageChange action){
        int count=doc.pageCount();
        int[] pages=indices();
        boolean copy=action==NoteDocument.PageChange.COPY, moving=action==NoteDocument.PageChange.MOVE;
        if(copy&&count+pages.length>doc.limit()){
            Toast.makeText(owner,"复制后会超过 "+doc.limit()+" 页，请减少选择",Toast.LENGTH_LONG).show();return;
        }
        int last=copy?count+1:moving?count-pages.length+1:count;
        String caption=action==null?"跳转到":(copy?"复制 ":"移动 ")+pages.length+unit+"到";
        LinearLayout panel=column(owner);panel.setPadding(d(24),d(12),d(24),d(4));
        panel.addView(label(owner,(action==null?"请输入页码":"操作后首张所在页码")+"（1–"+last+"）",14,AppColors.MUTED));
        EditText input=new EditText(owner);input.setInputType(InputType.TYPE_CLASS_NUMBER);input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(String.valueOf(last).length())});input.setSelectAllOnFocus(true);
        input.setText(String.valueOf(copy?Math.min(last,checked.length()+1):Math.min(last,doc.currentPage()+1)));
        input.setContentDescription("目标页码");panel.addView(input,new LayoutParams(-1,-2));
        LinearLayout shortcuts=row(owner);
        shortcuts.addView(command("最前",false,()->input.setText("1")));
        shortcuts.addView(command("最后",false,()->input.setText(String.valueOf(last))),spaced());
        panel.addView(shortcuts);
        prompt=new AlertDialog.Builder(owner).setTitle(caption).setView(panel)
            .setPositiveButton(action==null?"跳转":copy?"复制":"移动",null).setNegativeButton("取消",null).show();
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int page=0;
            try{page=Integer.parseInt(input.getText().toString());}catch(NumberFormatException ignored){}
            if(page<1||page>last){input.setError("请输入 1 到 "+last+" 之间的页码");return;}
            prompt.dismiss();
            if(action==null){if(multi)reveal(page-1);else{doc.select(page-1);dismiss();}}
            else apply(action,pages,page-1);
        });
    }
    private void confirmDelete(){
        int[] pages=indices();
        if(pages.length==0||pages.length>=doc.pageCount())return;
        StringBuilder list=new StringBuilder();
        for(int i=0;i<Math.min(12,pages.length);i++){
            if(i>0)list.append("、");list.append(pages[i]+1);
        }
        if(pages.length>12)list.append("…");
        prompt=new AlertDialog.Builder(owner).setTitle("删除选中的 "+pages.length+unit+"？")
            .setMessage("将删除第 "+list+unit+"及其中的所有内容。此操作无法撤销。"+
                    (doc.pdf()?"\n对应笔记中的摘录会保留，指向被删页的来源链接会移除。原 PDF 文件不受影响。":""))
            .setNegativeButton("取消",null)
            .setPositiveButton("删除",(d,i)->apply(NoteDocument.PageChange.DELETE,pages,0)).show();
    }
    private boolean onDrag(View view,DragEvent e){
        if(e.getLocalState()!=this||dragSource<0)return false;
        switch(e.getAction()){
            case DragEvent.ACTION_DRAG_LOCATION:
                int y=(int)e.getY();
                if(y<d(38))grid.scrollListBy(-d(9));
                else if(y>grid.getHeight()-d(38))grid.scrollListBy(d(9));
                mark(grid.pointToPosition((int)e.getX(),y));
                break;
            case DragEvent.ACTION_DRAG_EXITED:mark(-1);break;
            case DragEvent.ACTION_DROP:
                int target=grid.pointToPosition((int)e.getX(),(int)e.getY());
                if(target>=0&&target<doc.pageCount()&&target!=dragSource)
                    apply(NoteDocument.PageChange.MOVE,new int[]{dragSource},target);
                break;
            case DragEvent.ACTION_DRAG_ENDED:dragSource=-1;mark(-1);break;
        }
        return true;
    }
    private void mark(int position){
        if(dragTarget==position)return;
        dragTarget=position;
        for(int i=0;i<grid.getChildCount();i++){
            Cell cell=(Cell)grid.getChildAt(i).getTag();
            if(cell!=null)cell.highlight();
        }
    }

    private final class Cell{
        final LinearLayout card=column(owner);
        final View preview=doc.preview();
        final TextView caption=label(owner,"",13,AppColors.INK);
        final GradientDrawable border=shape(owner,AppColors.BACKGROUND,12);
        int page;
        Cell(){
            card.setTag(this);card.setPadding(d(6),d(6),d(6),d(4));card.setBackground(border);
            preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            caption.setGravity(Gravity.CENTER);caption.setMinHeight(d(32));
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(preview,new LayoutParams(-1,previewHeight>0?previewHeight:d(140)));
            card.addView(caption,new LayoutParams(-1,-2));
        }
        void bind(int p){
            page=p;doc.bind(preview,p);
            String label=doc.infinite()?"画布 "+(p+1):"第 "+(p+1)+" 页";
            boolean current=page==doc.currentPage();
            caption.setText((multi?(checked.get(p)?"☑ ":"☐ "):current?"当前 · ":"")+label);
            card.setContentDescription(label+(current?"，当前":"")+(multi?(checked.get(p)?"，已选择":"，未选择"):"，点击跳转"));
            highlight();
        }
        void highlight(){
            boolean selected=multi?checked.get(page):page==doc.currentPage();
            boolean hot=page==dragTarget;
            border.setColor(selected||hot?AppColors.SOFT:AppColors.BACKGROUND);
            border.setStroke(d(hot?4:selected?2:1),hot||selected?AppColors.ACCENT:AppColors.BORDER);
            caption.setTextColor(hot||selected?AppColors.ACCENT_DARK:AppColors.INK);
        }
    }
    private final class PageAdapter extends BaseAdapter {
        public int getCount(){return doc.pageCount();}
        public Object getItem(int p){return p;}
        public long getItemId(int p){return p;}
        public View getView(int p,View recycled,ViewGroup parent){
            Cell cell=recycled==null?new Cell():(Cell)recycled.getTag();
            cell.bind(p);return cell.card;
        }
    }
}
