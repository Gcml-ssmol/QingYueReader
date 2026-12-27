package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.RenderNode;
import android.os.Build;
import java.util.List;

/**
 * Reuse the display list for stable ink while the next stroke is being written.
 * One page, no screen-sized software bitmap. A moving viewport stays on the vector path.
 * All methods run on the view thread.
 */
final class NoteInkLayer {
    interface Recorder { void draw(Canvas target); }
    private static final int MIN_ITEMS=128, MAX_ITEMS=4096, MAX_POINTS=90000, TAIL=24;
    private String token;
    private long revision=-1;
    private double cx,cy,zoom;
    private int width,height;
    private boolean night,unsupported;
    private List<NoteDocument.Item> base;
    private Hardware hardware;
    private static final class Hardware {
        final RenderNode node=new RenderNode("晴阅 · 纸上笔迹");
        void record(int width,int height,Recorder recorder){
            node.setPosition(0,0,width,height);
            Canvas recording=node.beginRecording();
            try {recorder.draw(recording);}finally{node.endRecording();}
        }
        boolean ready(){return node.hasDisplayList();}
        void draw(Canvas canvas){canvas.drawRenderNode(node);}
        void release(){node.discardDisplayList();}
    }

    void clear(){
        if(hardware!=null){hardware.release();hardware=null;}
        base=null;token=null;revision=-1;unsupported=false;
    }

    private static boolean supported(List<NoteDocument.Item> items){
        int points=0;
        for(NoteDocument.Item item:items){
            // Images finish decoding independently of the page revision.
            if(item.type==NoteDocument.IMAGE)return false;
            points+=item.points.length/2;
            if(points>MAX_POINTS)return false;
        }
        return true;
    }

    private boolean appendOnly(List<NoteDocument.Item> items){
        int end=base.size();
        if(items.size()<end||items.size()-end>TAIL)return false;
        for(int i=0;i<end;i++)if(items.get(i)!=base.get(i))return false;
        for(int i=end;i<items.size();i++){
            NoteDocument.Item item=items.get(i);
            // Markers are drawn underneath earlier handwriting. They must rejoin the full list.
            if(item.type==NoteDocument.IMAGE||item.type==NoteDocument.STROKE&&NoteInk.marker(item.style,item.color))return false;
        }
        return true;
    }

    /** Return the first object still to be drawn normally, or zero on the uncached path. */
    int draw(Canvas out,List<NoteDocument.Item> items,String page,long version,int w,int h,
             double centerX,double centerY,double scale,boolean dark,Recorder recorder){
        if(Build.VERSION.SDK_INT<29||!out.isHardwareAccelerated())return 0;
        if(items.size()<MIN_ITEMS||items.size()>MAX_ITEMS||w<=0||h<=0){
            if(token!=null)clear();
            return 0;
        }
        if(!page.equals(token)||w!=width||h!=height||cx!=centerX||cy!=centerY||zoom!=scale||night!=dark){
            clear();
            token=page;width=w;height=h;cx=centerX;cy=centerY;zoom=scale;night=dark;
            // Do not allocate or record on every scroll/pinch frame.
            return 0;
        }
        if(version==revision&&unsupported)return 0;
        if(base==null||!hardware.ready()||version!=revision&&!appendOnly(items)){
            if(!supported(items)){
                if(hardware!=null){hardware.release();hardware=null;}
                base=null;unsupported=true;revision=version;return 0;
            }
            if(hardware==null)hardware=new Hardware();
            hardware.record(w,h,recorder);
            base=items;unsupported=false;
        }
        revision=version;
        hardware.draw(out);
        return base.size();
    }
}
