package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import cn.qingyue.pdf.ReaderDocument.Box;
import cn.qingyue.pdf.PdfSelectionLayout.Unit;

/** A continuous, inclusive range. Only the moving endpoint changes during a handle drag. */
final class PdfSelectionRange {
    static final int MAX_PAGES=8;
    static final int MAX_GLYPHS=200000;
    static final class End implements Comparable<End> {
        final PdfSelectionLayout layout;
        final int page,index;
        End(PdfSelectionLayout layout,int index){
            this.layout=layout;this.index=index;page=layout.page.page;
            if(index<0||index>=layout.size())throw new IllegalArgumentException("Invalid selection endpoint");
        }
        @Override public int compareTo(End e){return page==e.page?Integer.compare(index,e.index):Integer.compare(page,e.page);}
        Box box(){return layout.box(index);}
    }
    static final class Part {
        final PdfSelectionLayout layout;
        final int page,first,last;
        final List<Box> boxes;
        private String text;
        Part(PdfSelectionLayout layout,int first,int last){
            this.layout=layout;this.page=layout.page.page;this.first=first;this.last=last;
            boxes=Collections.unmodifiableList(layout.boxes(first,last));
        }
        String text(){if(text==null)text=layout.text(first,last);return text;}
    }
    private final TreeMap<Integer,PdfSelectionLayout> pages=new TreeMap<>();
    private int glyphs;
    private final ArrayList<Part> parts=new ArrayList<>();
    End first,last,focus;
    private End anchorLo,anchorHi,previousLo,previousHi;
    private boolean reversed;

    PdfSelectionRange(PdfSelectionLayout layout,int a,int b){
        add(layout);
        select(new End(layout,a),new End(layout,b));
        focus=last;
    }
    PdfSelectionLayout page(int number){return pages.get(number);}
    boolean add(PdfSelectionLayout layout){
        if(pages.containsKey(layout.page.page))return true;
        if(layout.size()==0||pages.size()>=MAX_PAGES||glyphs+layout.size()>MAX_GLYPHS)return false;
        glyphs+=layout.size();pages.put(layout.page.page,layout);return true;
    }
    int lowPage(){return pages.firstKey();}
    int highPage(){return pages.lastKey();}
    private void select(End lo,End hi){
        if(first!=null&&lo.compareTo(first)==0&&hi.compareTo(last)==0)return;
        first=lo;last=hi;
        int slot=0;
        for(int i=lo.page;i<=hi.page;i++){
            PdfSelectionLayout p=page(i);
            if(p==null)throw new IllegalStateException("Non-contiguous selection");
            int a=i==lo.page?lo.index:0,b=i==hi.page?hi.index:p.last();
            Part old=slot<parts.size()?parts.get(slot):null;
            if(old==null)parts.add(new Part(p,a,b));
            else if(old.page!=i||old.first!=a||old.last!=b)parts.set(slot,new Part(p,a,b));
            slot++;
        }
        while(parts.size()>slot)parts.remove(parts.size()-1);
    }
    void beginHandle(boolean start){
        previousLo=first;previousHi=last;
        anchorLo=anchorHi=start?last:first;
        focus=start?first:last;
        reversed=start;
    }
    void beginWord(){
        previousLo=anchorLo=first;previousHi=anchorHi=last;
        focus=last;reversed=false;
    }
    void drag(int page,int index){
        End next=new End(pages.get(page),index);
        if(next.compareTo(anchorLo)<0)reversed=true;
        if(next.compareTo(anchorHi)>0)reversed=false;
        focus=next;
        select(next.compareTo(anchorLo)<0?next:anchorLo,next.compareTo(anchorHi)>0?next:anchorHi);
    }
    boolean reversed(){return reversed;}
    void cancelDrag(){
        if(previousLo!=null){select(previousLo,previousHi);focus=last;}
    }
    void expand(Unit unit){
        int a=first.layout.expand(first.index,first.index,unit)[0];
        int b=last.layout.expand(last.index,last.index,unit)[1];
        select(new End(first.layout,a),new End(last.layout,b));
        focus=last;reversed=false;
    }
    List<Box> boxes(int page){
        if(page<first.page||page>last.page)return Collections.emptyList();
        return parts.get(page-first.page).boxes;
    }
    List<Part> snapshot(){return Collections.unmodifiableList(new ArrayList<>(parts));}
    String text(){
        if(parts.size()==1)return parts.get(0).text();
        StringBuilder result=new StringBuilder();
        for(Part p:parts){
            if(result.length()>0)result.append('\n');
            result.append(p.text());
        }
        return result.toString();
    }
}
