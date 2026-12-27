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
    final List<NoteDocument.Item> items;
    final boolean images;

    private NoteClipboard(String owner,ArrayList<NoteDocument.Item> items,boolean images){
        this.owner=owner;
        this.items=Collections.unmodifiableList(items);
        this.images=images;
    }

    static NoteClipboard get(){return current;}

    static void copy(String owner,List<NoteDocument.Item> page,Set<Long> ids){
        long bytes=0;
        ArrayList<NoteDocument.Item> result=new ArrayList<>(ids.size());
        boolean images=false;
        for(NoteDocument.Item item:page){
            if(!ids.contains(item.id))continue;
            bytes+=160L+8L*item.points.length+(item.pressures==null?0:4L*item.pressures.length)
                    +2L*(item.text.length()+item.image.length());
            if(bytes>MAX_BYTES)throw new IllegalArgumentException("选区内容过多，请分批复制");
            images|=item.type==NoteDocument.IMAGE;
            result.add(item);
        }
        if(result.isEmpty())throw new IllegalArgumentException("请先选中要复制的对象");
        current=new NoteClipboard(owner,result,images);
    }
}
