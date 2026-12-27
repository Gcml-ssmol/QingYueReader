package cn.qingyue.pdf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.io.File;
import java.util.*;
import cn.qingyue.pdf.ReaderDocument.Photo;

/** Immutable per-page snapshots shared with the thumbnail worker. No editor bitmap is retained. */
final class PdfPhotoThumbnails implements PdfThumbnailProvider.Overlay {
    private final File folder;
    private volatile Map<Integer,List<Photo>> pages=Collections.emptyMap();
    PdfPhotoThumbnails(File files,String id){folder=ReaderStore.photoDirectory(files,id);}
    Set<Integer> update(List<Photo> entries){
        Map<Integer,List<Photo>> next=new HashMap<>();
        for(Photo item:entries)next.computeIfAbsent(item.page,key->new ArrayList<>()).add(item);
        HashSet<Integer> changed=new HashSet<>(pages.keySet());
        changed.addAll(next.keySet());
        for(Map.Entry<Integer,List<Photo>> page:next.entrySet())
            if(page.getValue().equals(pages.get(page.getKey())))changed.remove(page.getKey());
        pages=next;
        return changed;
    }
    @Override public void draw(int page,Bitmap target){
        List<Photo> entries=pages.get(page);
        if(entries==null)return;
        Canvas canvas=new Canvas(target);
        Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        int w=target.getWidth();
        RectF bounds=new RectF();
        for(Photo p:entries){
            if(Thread.currentThread().isInterrupted())return;
            ReaderDocument.Box b=p.bounds;
            bounds.set(w*b.left,w*b.top,w*b.right,w*b.bottom);
            int edge=Math.min(320,Math.max(16,(int)Math.ceil(Math.max(bounds.width(),bounds.height()))));
            Bitmap image=NoteImageLoader.decode(new File(folder,p.file),edge);
            if(image==null)continue;
            try{canvas.drawBitmap(image,null,bounds,paint);}finally{image.recycle();}
        }
    }
}
