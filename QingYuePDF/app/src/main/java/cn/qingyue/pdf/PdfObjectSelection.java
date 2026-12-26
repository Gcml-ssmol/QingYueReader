package cn.qingyue.pdf;

import cn.qingyue.pdf.InkPage.Stroke;
import cn.qingyue.pdf.ReaderDocument.Box;
import cn.qingyue.pdf.ReaderDocument.Photo;
import cn.qingyue.pdf.ReaderDocument.TextBox;
import java.util.*;

/** A selection refers to an exact revision of the three editable layers on one PDF page. */
final class PdfObjectSelection {
    enum Op {MOVE, ROTATE_RIGHT, ROTATE_LEFT, SCALE, COLOR, ALIGN, FRONT, BACK, DELETE}
    static final float UNIT=595f;
    final int page;
    final float height;
    final List<Stroke> strokes;
    final List<Photo> images;
    final List<TextBox> texts;
    final BitSet ink=new BitSet(),photos=new BitSet(),boxes=new BitSet();
    float l=Float.MAX_VALUE,t=Float.MAX_VALUE,r=-Float.MAX_VALUE,b=-Float.MAX_VALUE;
    PdfObjectSelection(int page,float height,List<Stroke> strokes,List<Photo> images,List<TextBox> texts){
        this.page=page;this.height=height;this.strokes=strokes;this.images=images;this.texts=texts;
    }
    boolean current(InkPage layer,PdfOverlayHistory history){
        return layer.strokes()==strokes&&history.page(page)==images&&history.text(page)==texts;
    }
    int count(){return ink.cardinality()+photos.cardinality()+boxes.cardinality();}
    boolean canRotate(){return !ink.isEmpty()&&photos.isEmpty()&&boxes.isEmpty();}
    private void include(float x,float y,float right,float bottom){
        l=Math.min(l,x);t=Math.min(t,y);r=Math.max(r,right);b=Math.max(b,bottom);
    }
    void markStroke(int i){
        Stroke s=strokes.get(i);ink.set(i);include(s.left,s.top,s.right,s.bottom);
    }
    void markPhoto(int i){
        Box a=images.get(i).bounds;photos.set(i);include(a.left,a.top,a.right,a.bottom);
    }
    void markText(int i){
        TextBox a=texts.get(i);boxes.set(i);
        include(a.x,a.y,Math.min(1,a.x+a.layoutWidth),Math.min(height,a.y+a.layoutHeight));
    }
    /** Preserve the selected indices after history has taken immutable snapshots. */
    PdfObjectSelection rebound(InkPage layer,PdfOverlayHistory history){
        PdfObjectSelection s=new PdfObjectSelection(page,height,layer.strokes(),history.page(page),history.text(page));
        for(int i=ink.nextSetBit(0);i>=0;i=ink.nextSetBit(i+1))s.markStroke(i);
        for(int i=photos.nextSetBit(0);i>=0;i=photos.nextSetBit(i+1))s.markPhoto(i);
        for(int i=boxes.nextSetBit(0);i>=0;i=boxes.nextSetBit(i+1))s.markText(i);
        return s;
    }
    private static float[] region(float[] path,boolean free){
        if(free){
            if(path.length<=1024)return path;
            // Bound intersection checks on very long freehand lassos.
            float[] out=new float[1024];
            for(int i=0;i<512;i++){
                int p=(int)((long)i*(path.length/2-1)/511)*2;
                out[i*2]=path[p];out[i*2+1]=path[p+1];
            }
            return out;
        }
        float x0=path[0],y0=path[1],x1=path[path.length-2],y1=path[path.length-1];
        return new float[]{x0,y0,x0,y1,x1,y1,x1,y0};
    }
    void select(InkPage layer,float[] path,boolean freeform,int mask){
        if(path==null||path.length<(freeform?6:4))return;
        float[] poly=region(path,freeform);
        float left=1,top=height,right=0,bottom=0;
        List<double[]> points=new ArrayList<>(poly.length/2);
        for(int i=0;i<poly.length;i+=2){
            left=Math.min(left,poly[i]);right=Math.max(right,poly[i]);
            top=Math.min(top,poly[i+1]);bottom=Math.max(bottom,poly[i+1]);
            points.add(new double[]{poly[i]*UNIT,poly[i+1]*UNIT});
        }
        if((right-left)*UNIT<1||(bottom-top)*UNIT<1)return;
        if((mask&(NoteEditorOps.HANDWRITING|NoteEditorOps.GRAPHICS))!=0){
            for(int i:layer.select(poly)){
                int type=strokes.get(i).kind==InkPage.KIND_FREEHAND?NoteEditorOps.HANDWRITING:NoteEditorOps.GRAPHICS;
                if((mask&type)!=0)markStroke(i);
            }
        }
        if((mask&NoteEditorOps.IMAGE)!=0){
            for(int i=0;i<images.size();i++){
                Box rect=images.get(i).bounds;
                if(rect.intersects(left,top,right,bottom)&&inside(points,rect.left,rect.top,rect.right,rect.bottom))markPhoto(i);
            }
        }
        if((mask&NoteEditorOps.TEXT)!=0){
            for(int i=0;i<texts.size();i++){
                TextBox item=texts.get(i);
                if(item.x>right||item.y>bottom||item.x+item.layoutWidth<left||item.y+item.layoutHeight<top)continue;
                if(inside(points,item.x,item.y,item.x+item.layoutWidth,item.y+item.layoutHeight))markText(i);
            }
        }
    }
    private boolean inside(List<double[]> points,float x,float y,float right,float bottom){
        return NoteEditorOps.rectIntersects(x*UNIT,y*UNIT,right*UNIT,bottom*UNIT,points);
    }
    float dx(float requested){return Math.max(-l,Math.min(1-r,requested));}
    float dy(float requested){return Math.max(-t,Math.min(height-b,requested));}
    private static float bounded(float x,float max){return Math.max(0,Math.min(max,x));}
    private final class Transform {
        final Op op;
        final float scale,cx=(l+r)/2,cy=(t+b)/2;
        final int edge,turn;
        float x,y;
        Transform(Op op,float a,float delta,int edge){
            this.op=op;this.edge=edge;
            scale=op==Op.SCALE?a:1;
            turn=op==Op.ROTATE_RIGHT?1:op==Op.ROTATE_LEFT?-1:0;
            if(turn!=0&&!canRotate())throw new IllegalArgumentException("旋转只支持笔迹和图形");
            if(op==Op.ALIGN&&(edge<0||edge>5||count()<2))throw new IllegalArgumentException("请至少选中两个对象");
            float w=(turn==0?r-l:b-t)*scale,h=(turn==0?b-t:r-l)*scale;
            if(scale<=0||w>1.00001f||h>height+.00001f)throw new IllegalArgumentException("选区超出页面，请先缩小选区");
            x=op==Op.MOVE?dx(a):Math.max(w/2,Math.min(1-w/2,cx))-cx;
            y=op==Op.MOVE?dy(delta):Math.max(h/2,Math.min(height-h/2,cy))-cy;
        }
        void align(float left,float top,float right,float bottom){
            if(op!=Op.ALIGN)return;
            float p=(edge%3)*.5f;
            x=edge<3?(1-p)*(l-left)+p*(r-right):0;
            y=edge>=3?(1-p)*(t-top)+p*(b-bottom):0;
        }
        float x(float px,float py){return bounded(cx+x+(turn==0?(px-cx)*scale:-turn*(py-cy)),1);}
        float y(float px,float py){return bounded(cy+y+(turn==0?(py-cy)*scale:turn*(px-cx)),height);}
        int color(int old){return op==Op.COLOR?(old&0xff000000)|(edge&0xffffff):old;}
    }

    PdfObjectSelection changed(Op op,float a,float delta,int value){
        if(count()==0)throw new IllegalArgumentException("请先圈选对象");
        if(op==Op.COLOR&&ink.isEmpty()&&boxes.isEmpty())throw new IllegalArgumentException("图片不支持改色");
        boolean reorder=op==Op.FRONT||op==Op.BACK;
        Transform tr=new Transform(op,a,delta,value);
        List<Stroke> outInk=new ArrayList<>(strokes);
        List<Photo> outPhotos=new ArrayList<>(images);
        List<TextBox> outText=new ArrayList<>(texts);
        PdfObjectSelection out=new PdfObjectSelection(page,height,outInk,outPhotos,outText);
        if(reorder||op==Op.DELETE){
            arrange(outInk,ink,out.ink,op);
            arrange(outPhotos,photos,out.photos,op);
            arrange(outText,boxes,out.boxes,op);
            return out;
        }
        for(int i=ink.nextSetBit(0);i>=0;i=ink.nextSetBit(i+1)){
            Stroke s=strokes.get(i);tr.align(s.left,s.top,s.right,s.bottom);
            float[] p=s.points();
            if(op!=Op.COLOR)for(int k=0;k<p.length;k+=2){
                float x=p[k],y=p[k+1];p[k]=tr.x(x,y);p[k+1]=tr.y(x,y);
            }
            outInk.set(i,new Stroke(tr.color(s.color),Math.min(.1f,s.width*tr.scale),p,s.kind,s.pressures));
            out.ink.set(i);
        }
        for(int i=photos.nextSetBit(0);i>=0;i=photos.nextSetBit(i+1)){
            Photo s=images.get(i);Box p=s.bounds;
            tr.align(p.left,p.top,p.right,p.bottom);
            if(op!=Op.COLOR)outPhotos.set(i,new Photo(s.file,page,new Box(
                    tr.x(p.left,p.top),tr.y(p.left,p.top),tr.x(p.right,p.bottom),tr.y(p.right,p.bottom))));
            out.photos.set(i);
        }
        for(int i=boxes.nextSetBit(0);i>=0;i=boxes.nextSetBit(i+1)){
            TextBox s=texts.get(i);tr.align(s.x,s.y,Math.min(1,s.x+s.layoutWidth),Math.min(height,s.y+s.layoutHeight));
            float size=s.size*tr.scale;
            if(op==Op.SCALE&&(size<.01f||size>.16f))throw new IllegalArgumentException("文字字号需保持在 6–96 pt");
            TextBox changed=new TextBox(s.id,page,s.text,tr.color(s.color),tr.x(s.x,s.y),tr.y(s.x,s.y),size,s.createdAt);
            if(op==Op.SCALE&&(changed.y+changed.layoutHeight>height+1e-5f||changed.x+changed.layoutWidth>1.00001f))
                throw new IllegalArgumentException("缩放后文本超出本页，请缩小选区或调整字号");
            outText.set(i,changed);
            out.boxes.set(i);
        }
        return out;
    }
    private static <T> void arrange(List<T> layer,BitSet selected,BitSet next,Op op){
        if(selected.isEmpty())return;
        List<T> rest=new ArrayList<>(),group=new ArrayList<>();
        for(int i=0;i<layer.size();i++)(selected.get(i)?group:rest).add(layer.get(i));
        layer.clear();
        if(op==Op.BACK){next.set(0,group.size());layer.addAll(group);}
        layer.addAll(rest);
        if(op==Op.FRONT){next.set(rest.size(),rest.size()+group.size());layer.addAll(group);}
    }
}
