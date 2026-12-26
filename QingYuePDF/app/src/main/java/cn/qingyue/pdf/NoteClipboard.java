package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** In-process, one-slot clipboard. Contains immutable note items only, never an Activity or bitmap. */
final class NoteClipboard {
    // Never discard the selection during a failed cut. Retaining an entire dense note
    // here would keep it alive even after every editor was closed.
    private static final long MAX_BYTES=8L*1024*1024;
    private static NoteClipboard current;
    final String owner;
    final java.io.File imageFolder;
    private final Runnable release;
    final List<NoteDocument.Item> items;
    final boolean images;

    private NoteClipboard(String owner,ArrayList<NoteDocument.Item> items,boolean images,java.io.File folder,Runnable release){
        this.imageFolder=folder;this.release=release;
        this.owner=owner;
        this.items=Collections.unmodifiableList(items);
        this.images=images;
    }

    static NoteClipboard get(){return current;}

    static void copy(String owner,List<NoteDocument.Item> page,Set<Long> ids){
        publish(capture(owner,page,ids,null,null));
    }

    static NoteClipboard pdf(String id,List<NoteDocument.Item> items,java.io.File source,Runnable release){
        return capture("pdf:"+id,items,null,source,release);
    }

    static void publish(NoteClipboard clip){
        NoteClipboard old=current;
        current=clip;
        if(old!=null&&old!=clip&&old.release!=null)old.release.run();
    }

    private static NoteClipboard capture(String owner,List<NoteDocument.Item> page,Set<Long> ids,
                                         java.io.File folder,Runnable release){
        long bytes=0;
        ArrayList<NoteDocument.Item> result=new ArrayList<>(ids==null?page.size():ids.size());
        boolean images=false;
        for(NoteDocument.Item item:page){
            if(ids!=null&&!ids.contains(item.id))continue;
            bytes+=160L+8L*item.points.length+(item.pressures==null?0:4L*item.pressures.length)
                    +2L*(item.text.length()+item.image.length());
            if(bytes>MAX_BYTES)throw new IllegalArgumentException("选区内容过多，请分批复制");
            images|=item.type==NoteDocument.IMAGE;
            result.add(item);
        }
        if(result.isEmpty())throw new IllegalArgumentException("请先选中要复制的对象");
        return new NoteClipboard(owner,result,images,folder,release);
    }
}
