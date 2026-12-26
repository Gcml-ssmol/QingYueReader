package cn.qingyue.pdf;

import android.app.Activity;
import android.graphics.*;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;

/** One snapshot for the lifetime of the overview. The transaction rechecks the file on disk. */
final class PdfManagedPages implements NotePageManager.Pages {
    interface Edit {void apply(PdfPagePlan plan);}
    private final Activity host;
    private final PdfReaderView reader;
    private final int count,current;
    private final Edit edit;
    private final PdfThumbnailProvider thumbnails;
    private boolean closed;

    PdfManagedPages(Activity context,File pdf,String id,int count,PdfReaderView reader,
                    ReaderDocument snapshot,Edit edit){
        host=context;
        this.reader=reader;
        current=reader.page();
        this.count=count;
        this.edit=edit;
        File files=context.getFilesDir();
        PdfPhotoThumbnails photos=new PdfPhotoThumbnails(files,id);
        photos.update(snapshot.photos());
        thumbnails=new PdfThumbnailProvider(pdf,(page,image)->{
            photos.draw(page,image);
            Canvas canvas=new Canvas(image);
            canvas.scale(image.getWidth(),image.getWidth());
            Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
            for(ReaderDocument.Markup mark:snapshot.markups(page)){
                brush.setColor((mark.color&0xffffff)|0x55000000);
                for(ReaderDocument.Box b:mark.boxes)canvas.drawRect(b.left,b.top,b.right,b.bottom,brush);
            }
            for(ReaderDocument.TextBox box:snapshot.textBoxes(page))PdfTextBoxes.draw(canvas,brush,box);
            brush.setStrokeCap(Paint.Cap.ROUND);
            brush.setStrokeJoin(Paint.Join.ROUND);
            try{
                for(InkPage.Stroke stroke:InkStore.load(files,id+"-"+page)){
                    if(Thread.currentThread().isInterrupted())return;
                    InkStrokeRenderer.draw(canvas,brush,stroke);
                }
            }catch(IOException unavailable){ /* Keep the underlying preview when ink is unreadable. */ }
        },48);
    }

    @Override public int pageCount(){return count;}
    @Override public int currentPage(){return current;}
    @Override public int limit(){return PdfPagePlan.MAX;}
    @Override public boolean infinite(){return false;}
    @Override public boolean pdf(){return true;}
    @Override public boolean canAdd(){return count<limit();}
    @Override public void select(int page){if(!closed)reader.jumpTo(page);}
    @Override public void insert(){
        try{edit.apply(PdfPagePlan.insert(count,current+1));}
        catch(IOException problem){error(problem);}
    }
    @Override public boolean change(NoteDocument.PageChange action,int[] pages,int destination){
        try{
            PdfPagePlan plan=PdfPagePlan.arrange(count,action,pages,destination,current);
            if(plan.changed())edit.apply(plan);
            else reader.jumpTo(plan.focus);
            return true;
        }catch(IOException problem){error(problem);return false;}
    }
    private void error(IOException problem){Toast.makeText(host,problem.getMessage(),Toast.LENGTH_LONG).show();}
    @Override public View preview(){
        ImageView view=new ImageView(host);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }
    @Override public void bind(View view,int page){
        ImageView image=(ImageView)view;
        image.setImageDrawable(null);
        image.setTag(page);
        thumbnails.request(page,Math.max(180,view.getWidth()),(ready,bmp,error)->{
            if(!closed&&Integer.valueOf(ready).equals(view.getTag()))image.setImageBitmap(bmp);
        });
    }
    @Override public void visible(int first,int last){thumbnails.cancelOutside(first-2,last+2);}
    @Override public void close(){closed=true;thumbnails.close();}
}
