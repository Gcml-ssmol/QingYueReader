package cn.qingyue.pdf;

import java.util.*;
import cn.qingyue.pdf.ReaderDocument.Photo;
import cn.qingyue.pdf.ReaderDocument.TextBox;

/**
 * Page-local overlay edits. Images are filenames and normalized bounds only. A lasso edit
 * spanning both storage formats uses the same order as its InkPage step, so undo never
 * has to guess which layer was edited first. Retain no bitmap or activity in history.
 */
final class PdfOverlayHistory {
    interface Writer {boolean save(List<Photo> photos,List<TextBox> texts);}
    private static final int LIMIT=128;
    private static final class Layer {
        static final Layer EMPTY=new Layer(Collections.emptyList(),Collections.emptyList());
        final List<Photo> images;
        final List<TextBox> texts;
        Layer(List<Photo> images,List<TextBox> texts){
            this.images=Collections.unmodifiableList(new ArrayList<>(images));
            this.texts=Collections.unmodifiableList(new ArrayList<>(texts));
        }
        boolean empty(){return images.isEmpty()&&texts.isEmpty();}
    }
    private static final class Step {
        final int page;
        final Layer before,after;
        final boolean paired;
        final long order=InkPage.nextOrder();
        Step(int page,Layer before,Layer after,boolean paired){
            this.page=page;this.before=before;this.after=after;this.paired=paired;
        }
    }
    private final Deque<Step> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final Map<Integer,Layer> pages=new TreeMap<>();
    private List<Photo> snapshot=Collections.emptyList();
    private List<TextBox> textSnapshot=Collections.emptyList();
    private Writer writer;
    void setWriter(Writer writer){this.writer=writer;}
    boolean bind(ReaderDocument document){
        List<Photo> images=document.photos();
        List<TextBox> texts=document.textBoxes();
        if(snapshot.equals(images)&&textSnapshot.equals(texts))return false;
        undo.clear();redo.clear();pages.clear();
        snapshot=images;textSnapshot=texts;
        Map<Integer,List<Photo>> byImage=new HashMap<>();
        Map<Integer,List<TextBox>> byText=new HashMap<>();
        Set<Integer> indices=new HashSet<>();
        for(Photo p:images){
            indices.add(p.page);
            byImage.computeIfAbsent(p.page,k->new ArrayList<>()).add(p);
        }
        for(TextBox t:texts){
            indices.add(t.page);
            byText.computeIfAbsent(t.page,k->new ArrayList<>()).add(t);
        }
        for(int page:indices)pages.put(page,new Layer(
            byImage.getOrDefault(page,Collections.emptyList()),byText.getOrDefault(page,Collections.emptyList())));
        return true;
    }
    private Layer layer(int page){return pages.getOrDefault(page,Layer.EMPTY);}
    List<Photo> page(int page){return layer(page).images;}
    List<TextBox> text(int page){return layer(page).texts;}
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
        int page=before==null?after.page:before.page;
        ArrayList<Photo> images=new ArrayList<>(page(page));
        int index=before==null?images.size():images.indexOf(before);
        if(index<0)return false;
        if(before!=null)images.remove(index);
        if(after!=null)images.add(index,after);
        return edit(page,images,text(page),ink,null);
    }
    boolean changeText(TextBox before,TextBox after,InkPage ink){
        if(before==null&&after==null)return false;
        if(before!=null&&after!=null&&(!before.id.equals(after.id)||before.page!=after.page))return false;
        int page=before==null?after.page:before.page;
        ArrayList<TextBox> texts=new ArrayList<>(text(page));
        int index=before==null?texts.size():texts.indexOf(before);
        if(index<0)return false;
        if(before!=null)texts.remove(index);
        if(after!=null)texts.add(index,after);
        return edit(page,page(page),texts,ink,null);
    }
    boolean edit(int page,List<Photo> images,List<TextBox> texts,InkPage ink,List<InkPage.Stroke> strokes){
        Layer old=layer(page);
        boolean inkChanged=strokes!=null&&ink!=null&&!ink.strokes().equals(strokes);
        if(old.images.equals(images)&&old.texts.equals(texts)){
            if(!inkChanged)return false;
            ink.replace(strokes);clearRedo(page);return true;
        }
        for(Photo p:images)if(p.page!=page)throw new IllegalArgumentException("图片页码已变化");
        for(TextBox t:texts)if(t.page!=page)throw new IllegalArgumentException("文字页码已变化");
        if(snapshot.size()-old.images.size()+images.size()>ReaderDocument.MAX_PHOTOS
                ||textSnapshot.size()-old.texts.size()+texts.size()>5000)
            throw new IllegalArgumentException("超出文档插图或文字上限");
        // Validate and allocate the immutable ink snapshot before publishing either layer.
        InkPage prepared=inkChanged?new InkPage(strokes):null;
        Step step=new Step(page,old,new Layer(images,texts),inkChanged);
        if(!apply(page,step.after))return false;
        if(inkChanged)ink.replacePrepared(prepared,step.order);
        else if(ink!=null)ink.clearRedo();
        undo.push(step);
        if(undo.size()>LIMIT)undo.removeLast();
        clearRedo(page);
        return true;
    }
    boolean canStep(int page,boolean forward,InkPage ink){
        Step next=first(forward?redo:undo,page);
        if(next!=null&&(ink==null||(forward?next.order<=ink.redoOrder():next.order>=ink.undoOrder())))
            return !next.paired||ink!=null&&ink.permits(forward,next.order);
        return ink!=null&&ink.permits(forward,0);
    }
    boolean replay(int page,boolean forward,InkPage ink){
        Deque<Step> from=forward?redo:undo,to=forward?undo:redo;
        Step edit=first(from,page);
        if(edit==null)return false;
        if(edit.paired&&(ink==null||!ink.permits(forward,edit.order)))return false;
        if(!apply(page,forward?edit.after:edit.before))return false;
        if(edit.paired)ink.replay(forward,edit.order);
        from.remove(edit);to.push(edit);return true;
    }
    private boolean apply(int page,Layer next){
        if(writer==null)return false;
        Layer previous=pages.put(page,next);
        boolean accepted=false;
        try{
            ArrayList<Photo> images=new ArrayList<>();
            ArrayList<TextBox> texts=new ArrayList<>();
            for(Layer layer:pages.values()){images.addAll(layer.images);texts.addAll(layer.texts);}
            if(images.size()>ReaderDocument.MAX_PHOTOS||texts.size()>5000||!writer.save(images,texts))return false;
            accepted=true;snapshot=images;textSnapshot=texts;
            if(next.empty())pages.remove(page);
            return true;
        }finally{
            if(!accepted){
                if(previous==null)pages.remove(page);else pages.put(page,previous);
            }
        }
    }
}
