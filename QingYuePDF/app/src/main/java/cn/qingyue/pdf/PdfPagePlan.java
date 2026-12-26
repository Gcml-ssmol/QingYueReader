package cn.qingyue.pdf;

import java.io.IOException;
import java.util.Arrays;

/** Stable original page numbers drive the PDF, the reader sidecar, ink, OCR and source links. */
final class PdfPagePlan {
    static final int MAX=1_000_000;
    final int[] source,original,duplicate;
    final int blank,focus;
    final NoteDocument.PageChange action;
    final int affected;

    private PdfPagePlan(int count,int size,int blank,int focus,NoteDocument.PageChange action,int affected) throws IOException {
        if(count<1||count>MAX||size<1||size>MAX)throw new IOException("页面数量超出可编辑范围");
        this.blank=blank;
        this.focus=focus;
        this.action=action;
        this.affected=affected;
        source=new int[size];
        original=new int[count];
        duplicate=new int[count];
        Arrays.fill(original,-1);
        Arrays.fill(duplicate,-1);
    }

    static PdfPagePlan insert(int count,int at)throws IOException{
        if(at<0||at>count)throw new IOException("插页位置无效");
        PdfPagePlan p=new PdfPagePlan(count,count+1,at,at,null,1);
        p.source[at]=-1;
        for(int i=0;i<count;i++)p.assign(i,i<at?i:i+1,false);
        return p;
    }

    static PdfPagePlan arrange(int count,NoteDocument.PageChange change,int[] selection,int destination,int current)throws IOException{
        if(change==null||count<1||count>MAX||selection==null||selection.length==0||selection.length>count||
                current<0||current>=count)throw new IOException("请重新选择页面");
        int[] pages=selection.clone();
        Arrays.sort(pages);
        for(int i=0;i<pages.length;i++){
            if(pages[i]<0||pages[i]>=count||(i>0&&pages[i]==pages[i-1]))throw new IOException("选择的页码无效");
        }
        boolean copy=change==NoteDocument.PageChange.COPY,delete=change==NoteDocument.PageChange.DELETE;
        if(!copy&&pages.length==count)throw new IOException("请至少保留一页");
        int size=count+(copy?pages.length:delete?-pages.length:0);
        if(!delete && (destination<0||destination>size-pages.length))throw new IOException("目标页码超出范围");
        int focus=destination;
        if(delete){
            int removed=0;
            for(int old:pages)if(old<current)removed++;
            focus=Math.min(size-1,current-removed);
        }
        PdfPagePlan p=new PdfPagePlan(count,size,-1,focus,change,pages.length);
        int index=0,k=0;
        for(int old=0;old<count;old++){
            if(!copy&&k<pages.length&&old==pages[k]){k++;continue;}
            if(!delete && index==destination)index+=pages.length;
            p.assign(old,index++,false);
        }
        if(!delete)for(int i=0;i<pages.length;i++)p.assign(pages[i],destination+i,copy);
        return p;
    }
    private void assign(int old,int target,boolean extra){
        source[target]=old;
        (extra?duplicate:original)[old]=target;
    }
    boolean changed(){
        if(source.length!=original.length)return true;
        for(int i=0;i<source.length;i++)if(i!=source[i])return true;
        return false;
    }
    int before(){return original.length;}
    int after(){return source.length;}
    int destination(int old)throws IOException{
        if(old<0||old>=before())throw new IOException("批注页码超出原文档");
        return original[old];
    }
    /** A local PDF destination which loses its page follows the next surviving page. */
    int linkedPage(int old)throws IOException{
        int mapped=destination(old);
        if(mapped>=0)return mapped;
        int lo=0,hi=source.length;
        while(lo<hi){int mid=(lo+hi)>>>1;if(source[mid]<old)lo=mid+1;else hi=mid;}
        return Math.min(lo,source.length-1);
    }
    String description(){
        if(blank>=0)return "插入空白页";
        if(action==NoteDocument.PageChange.DELETE)return "删除 "+affected+" 页";
        return (action==NoteDocument.PageChange.COPY?"复制 ":"移动 ")+affected+" 页";
    }
}
