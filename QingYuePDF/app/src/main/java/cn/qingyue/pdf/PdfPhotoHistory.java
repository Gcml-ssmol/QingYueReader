package cn.qingyue.pdf;

import java.util.*;
import cn.qingyue.pdf.ReaderDocument.Photo;

/** Only geometry and names are retained. History is bounded across the entire PDF, not per open page. */
final class PdfPhotoHistory {
    interface Writer {boolean save(List<Photo> next);}
    private static final int LIMIT=128;
    private static final class Step {
        final int index,page;
        final Photo before,after;
        final long order=InkPage.nextOrder();
        Step(int index,Photo before,Photo after){
            this.index=index;this.before=before;this.after=after;
            page=before==null?after.page:before.page;
        }
    }
    private final Deque<Step> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final Map<Integer,List<Photo>> pages=new TreeMap<>();
    private List<Photo> snapshot=Collections.emptyList();
    private Writer writer;
    void setWriter(Writer writer){this.writer=writer;}
    boolean bind(List<Photo> photos){
        if(snapshot.equals(photos))return false;
        undo.clear();redo.clear();pages.clear();
        snapshot=photos;
        for(Photo p:photos){
            List<Photo> list=pages.get(p.page);
            if(list==null){list=new ArrayList<>();pages.put(p.page,list);}
            list.add(p);
        }
        return true;
    }
    List<Photo> page(int page){
        List<Photo> list=pages.get(page);
        return list==null?Collections.emptyList():list;
    }
    private static Step first(Deque<Step> stack,int page){
        for(Step edit:stack)if(edit.page==page)return edit;
        return null;
    }
    void clearRedo(int page){
        for(Iterator<Step> it=redo.iterator();it.hasNext();)if(it.next().page==page)it.remove();
    }
    long undoOrder(int page){Step step=first(undo,page);return step==null?0:step.order;}
    long redoOrder(int page){Step step=first(redo,page);return step==null?Long.MAX_VALUE:step.order;}
    boolean full(){return snapshot.size()>=ReaderDocument.MAX_PHOTOS;}
    boolean change(Photo before,Photo after,InkPage ink){
        if(before==null&&(after==null||full()))return false;
        if(before!=null&&after!=null&&(!before.file.equals(after.file)||before.page!=after.page))return false;
        List<Photo> list=page(before==null?after.page:before.page);
        Step edit=new Step(before==null?list.size():list.indexOf(before),before,after);
        if(!apply(edit,true))return false;
        undo.push(edit);
        if(undo.size()>LIMIT)undo.removeLast();
        clearRedo(edit.page);
        if(ink!=null)ink.clearRedo();
        return true;
    }
    boolean replay(int page,boolean forward){
        Deque<Step> from=forward?redo:undo,to=forward?undo:redo;
        Step edit=first(from,page);
        if(edit==null||!apply(edit,forward))return false;
        from.remove(edit);to.push(edit);return true;
    }
    private boolean apply(Step step,boolean forward){
        if(writer==null||step.index<0)return false;
        ArrayList<Photo> list=new ArrayList<>(page(step.page));
        Photo old=forward?step.before:step.after,next=forward?step.after:step.before;
        if(old!=null){
            if(step.index>=list.size()||list.get(step.index)!=old)return false;
            list.remove(step.index);
        }
        if(next!=null)list.add(step.index,next);
        List<Photo> previous=pages.put(step.page,list);
        ArrayList<Photo> all=new ArrayList<>();
        for(List<Photo> layer:pages.values())all.addAll(layer);
        if(all.size()>ReaderDocument.MAX_PHOTOS||!writer.save(all)){
            if(previous==null)pages.remove(step.page);else pages.put(step.page,previous);
            return false;
        }
        if(list.isEmpty())pages.remove(step.page);
        snapshot=all;
        return true;
    }
}
