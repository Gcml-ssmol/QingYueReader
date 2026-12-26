package cn.qingyue.pdf;

import cn.qingyue.pdf.ReaderDocument.*;
import cn.qingyue.pdf.InkPage.Stroke;
import cn.qingyue.pdf.NoteDocument.Item;
import java.util.*;
import static cn.qingyue.pdf.PdfObjectSelection.UNIT;

/** Conversion only at the clipboard boundary. Internal page geometry always remains normalized. */
final class PdfClipboard {
    private PdfClipboard(){}
    static List<Item> copy(PdfObjectSelection group){
        long id=0,bytes=0;
        List<Item> out=new ArrayList<>(group.count());
        for(int i=group.photos.nextSetBit(0);i>=0;i=group.photos.nextSetBit(i+1)){
            Photo image=group.images.get(i);Box b=image.bounds;
            out.add(new Item(++id,NoteDocument.IMAGE,0,1,
                    new double[]{b.left*UNIT,b.top*UNIT,b.right*UNIT,b.bottom*UNIT},image.file));
        }
        for(int i=group.boxes.nextSetBit(0);i>=0;i=group.boxes.nextSetBit(i+1)){
            TextBox t=group.texts.get(i);
            double x=t.x*UNIT,y=t.y*UNIT;
            double w=Math.max(30,t.layoutWidth*UNIT*1.08),h=Math.max(12,t.layoutHeight*UNIT*1.3);
            out.add(new Item(++id,NoteDocument.TEXT,t.color,t.size*UNIT,new double[]{x,y,x+w,y+h},"",t.text));
        }
        for(int i=group.ink.nextSetBit(0);i>=0;i=group.ink.nextSetBit(i+1)){
            Stroke stroke=group.strokes.get(i);
            bytes+=8L*stroke.points.length+(stroke.pressures==null?0:4L*stroke.pressures.length);
            if(bytes>8*1024*1024L)throw new IllegalArgumentException("选区笔迹过多，请分批复制");
            int type=NoteDocument.STROKE,style=NoteDocument.STYLE_PLAIN;
            double[] coords;
            switch(stroke.kind){
                case InkPage.KIND_RECTANGLE:case InkPage.KIND_ELLIPSE:
                    type=stroke.kind==InkPage.KIND_RECTANGLE?NoteDocument.RECTANGLE:NoteDocument.CIRCLE;
                    coords=new double[]{stroke.left*UNIT,stroke.top*UNIT,stroke.right*UNIT,stroke.bottom*UNIT};break;
                case InkPage.KIND_ARROW:case InkPage.KIND_LINE:
                    type=stroke.kind==InkPage.KIND_ARROW?NoteDocument.ARROW:NoteDocument.LINE;
                    coords=new double[]{stroke.points[0]*UNIT,stroke.points[1]*UNIT,stroke.points[2]*UNIT,stroke.points[3]*UNIT};break;
                default:
                    coords=new double[stroke.points.length];
                    for(int k=0;k<coords.length;k++)coords[k]=stroke.points[k]*UNIT;
                    int opacity=stroke.color>>>24;
                    style=opacity<160?NoteDocument.STYLE_MARKER:opacity<255?NoteDocument.STYLE_PENCIL:
                            stroke.hasPressure()?NoteDocument.STYLE_PEN:NoteDocument.STYLE_BALLPOINT;
            }
            out.add(new Item(++id,type,stroke.color,stroke.width*UNIT,coords,"","",stroke.pressures,style));
        }
        return out;
    }
    static PdfObjectSelection paste(PdfObjectSelection base,List<Item> items,Box visible){
        if(items==null||items.isEmpty()||visible==null)throw new IllegalArgumentException("请先选择要粘贴的内容");
        int page=base.page;
        PdfObjectSelection out=new PdfObjectSelection(page,base.height,new ArrayList<>(base.strokes),
                new ArrayList<>(base.images),new ArrayList<>(base.texts));
        double[] bounds=NoteEditorOps.bounds(items,null);
        double w=bounds[2]-bounds[0],h=bounds[3]-bounds[1];
        double scale=Math.min(1d/UNIT,Math.min(.96/Math.max(1,w),.96*base.height/Math.max(1,h)));
        double x=Math.max(.5*w*scale,Math.min(1-.5*w*scale,.5*(visible.left+visible.right)))-.5*w*scale;
        double y=Math.max(.5*h*scale,Math.min(base.height-.5*h*scale,.5*(visible.top+visible.bottom)))-.5*h*scale;
        for(Item item:items){
            float[] p=new float[item.points.length];
            for(int i=0;i<p.length;i+=2){
                p[i]=(float)Math.max(0,Math.min(1,(item.points[i]-bounds[0])*scale+x));
                p[i+1]=(float)Math.max(0,Math.min(base.height,(item.points[i+1]-bounds[1])*scale+y));
            }
            if(item.type==NoteDocument.IMAGE){
                out.images.add(new Photo(item.image,page,new Box(p[0],p[1],p[2],p[3])));
                out.markPhoto(out.images.size()-1);
            }else if(item.type==NoteDocument.TEXT){
                float size=Math.max(.01f,Math.min(.16f,(float)(item.width*scale)));
                if(item.text.length()>8192)throw new IllegalArgumentException("文字过长，请分段粘贴");
                String value=item.text;  // TextBox lays out soft wraps without inserting newlines.
                TextBox text=new TextBox(UUID.randomUUID().toString(),page,value,item.color,p[0],p[1],size,System.currentTimeMillis());
                if(text.layoutHeight>base.height)throw new IllegalArgumentException("文字超出本页，请分段粘贴");
                out.texts.add(new TextBox(text.id,page,value,item.color,Math.min(text.x,Math.max(0,1-text.layoutWidth)),
                        Math.min(text.y,base.height-text.layoutHeight),size,text.createdAt));
                out.markText(out.texts.size()-1);
            }else{
                float width=(float)Math.min(.1,Math.max(.0001,item.width*scale));
                int kind;
                switch(item.type){
                    case NoteDocument.RECTANGLE:kind=InkPage.KIND_RECTANGLE;break;
                    case NoteDocument.CIRCLE:kind=InkPage.KIND_ELLIPSE;break;
                    case NoteDocument.LINE:kind=InkPage.KIND_LINE;break;
                    case NoteDocument.ARROW:kind=InkPage.KIND_ARROW;break;
                    default:kind=InkPage.KIND_FREEHAND;
                }
                Stroke entry;
                if(kind==InkPage.KIND_FREEHAND){
                    float[] pressure=item.pressures==null?null:item.pressures.clone();
                    if(pressure!=null)for(int j=0;j<pressure.length;j++)
                        pressure[j]=Math.max(.05f,Math.min(1.5f,pressure[j]));
                    entry=new Stroke(item.color,width,p,kind,pressure);
                }else entry=InkPage.shape(kind,item.color,width,p[0],p[1],p[2],p[3]);
                out.strokes.add(entry);out.markStroke(out.strokes.size()-1);
            }
        }
        return out;
    }
}
