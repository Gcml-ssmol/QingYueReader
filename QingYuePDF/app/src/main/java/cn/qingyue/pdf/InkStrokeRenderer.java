package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.util.*;

/** Whole-stroke compositor: geometry may be reused, but alpha is applied only once. */
public final class InkStrokeRenderer {
    private InkStrokeRenderer() { }
    private static final class Geometry {
        final Path path;final boolean fill;final int points;final float dotX,dotY;long frame;
        Geometry(Path path,boolean fill,int points,float x,float y){this.path=path;this.fill=fill;this.points=points;dotX=x;dotY=y;}
    }
    /** UI-thread cache keyed by immutable stroke/item identity, never by mutable page number. */
    public static final class Cache {
        private final int maxPoints,maxEntries;
        private final LinkedHashMap<Object,Geometry> entries=new LinkedHashMap<>(32,.75f,true);
        private int retainedPoints;private long builds,frame;
        public Cache(){this(60000,256);}
        Cache(int maxPoints,int maxEntries){this.maxPoints=maxPoints;this.maxEntries=maxEntries;}
        /** Pin geometry already used in this frame so sequential overflow cannot evict every hit. */
        public void beginFrame(){frame++;}
        private Geometry remember(Object key,Geometry geometry){
            builds++;
            if(key==null||geometry.points>maxPoints)return geometry;
            Iterator<Geometry> it=entries.values().iterator();
            while((retainedPoints+geometry.points>maxPoints||entries.size()>=maxEntries)&&it.hasNext()){
                Geometry candidate=it.next();
                // Access-order puts all paths touched this frame at the end.
                if(candidate.frame==frame)break;
                retainedPoints-=candidate.points;it.remove();
            }
            if(retainedPoints+geometry.points>maxPoints||entries.size()>=maxEntries)return geometry;
            geometry.frame=frame;entries.put(key,geometry);retainedPoints+=geometry.points;
            return geometry;
        }
        public void draw(Canvas canvas,Paint paint,InkPage.Stroke stroke){
            draw(canvas,paint,stroke,stroke.color);
        }
        public void draw(Canvas canvas,Paint paint,InkPage.Stroke stroke,int displayColor){
            Geometry geometry=entries.get(stroke);if(geometry==null)geometry=remember(stroke,build(stroke));
            geometry.frame=frame;
            drawGeometry(canvas,paint,geometry,displayColor,stroke.width);
        }
        /** Caller translates to the first point using double subtraction before scaling. */
        public void drawNote(Canvas canvas,Paint paint,Object owner,double[] points,int color,float width){
            Geometry geometry=owner==null?null:entries.get(owner);
            if(geometry==null){Path path=null;if(points.length>2){path=new Path();smooth(path,points,points[0],points[1]);}
                geometry=remember(owner,new Geometry(path,false,points.length/2,0,0));}
            geometry.frame=frame;
            drawGeometry(canvas,paint,geometry,color,width);
        }
        /** Caller-built geometry (pressure outlines), cached by owner like every other stroke. */
        public void drawBuilt(Canvas canvas,Paint paint,Object owner,int points,boolean fill,PathBuilder builder,int color,float width){
            Geometry geometry=owner==null?null:entries.get(owner);
            if(geometry==null){Path path=new Path();builder.build(path);geometry=remember(owner,new Geometry(path,fill,points,0,0));}
            geometry.frame=frame;
            drawGeometry(canvas,paint,geometry,color,width);
        }
        public void clear(){entries.clear();retainedPoints=0;}
        long builds(){return builds;}int retainedPoints(){return retainedPoints;}int size(){return entries.size();}
    }
    /** Bounds are rebuilt only when InkPage replaces its immutable stroke-list snapshot. */
    public static final class Page {
        private List<InkPage.Stroke> snapshot;private float[] bounds;
        public void draw(Canvas canvas,Paint paint,Cache cache,List<InkPage.Stroke> strokes,float l,float t,float r,float b){
            draw(canvas,paint,cache,strokes,l,t,r,b,false,0);
        }
        public void draw(Canvas canvas,Paint paint,Cache cache,List<InkPage.Stroke> strokes,float l,float t,float r,float b,boolean night,int paper){
            if(snapshot!=strokes||bounds.length!=strokes.size()*4){snapshot=strokes;bounds=new float[strokes.size()*4];
                for(int n=0;n<strokes.size();n++){InkPage.Stroke s=strokes.get(n);float x=s.points[0],y=s.points[1],right=x,bottom=y;
                    for(int i=2;i<s.points.length;i+=2){x=Math.min(x,s.points[i]);y=Math.min(y,s.points[i+1]);right=Math.max(right,s.points[i]);bottom=Math.max(bottom,s.points[i+1]);}
                    float radius=s.width*(s.pressures==null?.5f:.75f);int at=n*4;bounds[at]=x-radius;bounds[at+1]=y-radius;bounds[at+2]=right+radius;bounds[at+3]=bottom+radius;}}
            for(int n=0;n<strokes.size();n++){int at=n*4;if(bounds[at]>r||bounds[at+1]>b||bounds[at+2]<l||bounds[at+3]<t)continue;InkPage.Stroke stroke=strokes.get(n);cache.draw(canvas,paint,stroke,night?NightInk.display(stroke.color,paper):stroke.color);}
        }
    }
    public interface PathBuilder {void build(Path path);}
    /**
     * Centre line of constant-width freehand ink relative to (ox, oy): straight to the first
     * midpoint, one quadratic curve per interior vertex, straight to the last vertex.
     * NoteInk emits the same pieces incrementally for the stroke being written.
     */
    static void smooth(Path path,double[] p,double ox,double oy){
        int n=p.length/2;path.moveTo((float)(p[0]-ox),(float)(p[1]-oy));
        for(int i=1;i<n;i++){
            float mx=(float)((p[i*2-2]+p[i*2])/2-ox),my=(float)((p[i*2-1]+p[i*2+1])/2-oy);
            if(i==1)path.lineTo(mx,my);else path.quadTo((float)(p[i*2-2]-ox),(float)(p[i*2-1]-oy),mx,my);
        }
        if(n>1)path.lineTo((float)(p[n*2-2]-ox),(float)(p[n*2-1]-oy));
    }
    public static void draw(Canvas canvas,Paint paint,InkPage.Stroke stroke){drawGeometry(canvas,paint,build(stroke),stroke.color,stroke.width);}
    public static void draw(Canvas canvas,Paint paint,InkPage.Stroke stroke,int displayColor){drawGeometry(canvas,paint,build(stroke),displayColor,stroke.width);}
    /**
     * PDF live input: append the part that can no longer change. Only the final
     * pressure sample can be overwritten. A single composited path keeps marker
     * opacity stable, including on self-intersections.
     */
    static final class Live implements InkPage.OutlineSink<RuntimeException> {
        private float[] xy=new float[128];
        private float[] pressure;
        private final boolean polygon;
        private final Path prefix=new Path(),complete=new Path();
        private Path sink;
        private int size,built;
        Live(boolean variable,boolean lasso){pressure=variable?new float[64]:null;polygon=lasso;}
        int size(){return size;}
        float x(int i){return xy[2*i];}
        float y(int i){return xy[2*i+1];}
        float[] coordinates(){return Arrays.copyOf(xy,2*size);}
        InkPage.Stroke stroke(int color,float width){
            return new InkPage.Stroke(color,width,coordinates(),InkPage.KIND_FREEHAND,
                pressure==null?null:Arrays.copyOf(pressure,size));
        }
        void add(float x,float y,float factor){
            if(size>=InkPage.MAX_POINTS)return;
            if(size>0&&Math.hypot(x-x(size-1),y-y(size-1))<.0005){
                if(pressure!=null)pressure[size-1]=factor;
                return;
            }
            if(polygon&&size>=512){
                for(int i=1;i<size/2;i++){xy[i*2]=xy[i*4];xy[i*2+1]=xy[i*4+1];}
                size/=2;built=0;prefix.rewind();
            }
            ensureCapacity(size+1);
            xy[2*size]=x;xy[2*size+1]=y;
            if(pressure!=null)pressure[size]=factor;
            size++;
        }
        private void ensureCapacity(int points){
            if(points*2<=xy.length)return;
            int capacity=Math.max(points,xy.length);
            xy=Arrays.copyOf(xy,capacity*2);
            if(pressure!=null)pressure=Arrays.copyOf(pressure,capacity);
        }
        void endShape(float x,float y){xy[2]=x;xy[3]=y;size=2;}
        public void move(float x,float y){sink.moveTo(x,y);}
        public void line(float x,float y){sink.lineTo(x,y);}
        public void curve(float a,float b,float c,float d,float e,float f){sink.cubicTo(a,b,c,d,e,f);}
        public void close(){sink.close();}
        void draw(Canvas canvas,Paint paint,int color,float width){
            draw(canvas,paint,color,width,null,0);
        }
        void draw(Canvas canvas,Paint paint,int color,float width,float[] preview,int count){
            if(size==0)return;
            // Never advance size/built past real input. Only the uncached path sees this tail.
            if(size<2||polygon||preview==null)count=0;
            if(count>0){
                ensureCapacity(size+count);
                System.arraycopy(preview,0,xy,2*size,2*count);
                if(pressure!=null)Arrays.fill(pressure,size,size+count,pressure[size-1]);
            }
            paint.setColor(color);paint.setStrokeWidth(width);
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            if(pressure!=null){
                sink=prefix;
                InkPage.outline(xy,pressure,width,built,size-1,this);
                built=size-1;
                complete.set(prefix);sink=complete;
                InkPage.outline(xy,pressure,width,built,size+count,this);
                paint.setStyle(Paint.Style.FILL);
            }else if(size==1){
                paint.setStyle(Paint.Style.FILL);canvas.drawCircle(x(0),y(0),width/2,paint);return;
            }else{
                if(built==0){prefix.moveTo(x(0),y(0));built=1;}
                for(;built<size;built++){
                    int i=built-1;
                    float mx=(x(i)+x(i+1))*.5f,my=(y(i)+y(i+1))*.5f;
                    if(i==0)prefix.lineTo(mx,my);else prefix.quadTo(x(i),y(i),mx,my);
                }
                complete.set(prefix);
                for(int i=size-1;i<size+count-1;i++)
                    complete.quadTo(x(i),y(i),(x(i)+x(i+1))*.5f,(y(i)+y(i+1))*.5f);
                complete.lineTo(x(size+count-1),y(size+count-1));
                paint.setStyle(Paint.Style.STROKE);
            }
            canvas.drawPath(complete,paint);
        }
    }

    private static Geometry build(InkPage.Stroke stroke){
        float[] points=stroke.points;final Path path=new Path();
        if(stroke.pressures!=null){
            InkPage.outline(stroke,new InkPage.OutlineSink<RuntimeException>(){
                public void move(float x,float y){path.moveTo(x,y);}
                public void line(float x,float y){path.lineTo(x,y);}
                public void curve(float a,float b,float c,float d,float e,float f){path.cubicTo(a,b,c,d,e,f);}
                public void close(){path.close();}
            });return new Geometry(path,true,points.length/2,0,0);
        }
        if(points.length==2)return new Geometry(null,false,1,points[0],points[1]);
        path.moveTo(points[0],points[1]);
        if(stroke.kind==InkPage.KIND_FREEHAND&&points.length>4){
            // Freehand without pressure: curve through segment midpoints instead of a visible polyline.
            path.lineTo((points[0]+points[2])/2,(points[1]+points[3])/2);
            for(int i=2;i<points.length-2;i+=2)path.quadTo(points[i],points[i+1],(points[i]+points[i+2])/2,(points[i+1]+points[i+3])/2);
            path.lineTo(points[points.length-2],points[points.length-1]);
        }else for(int i=2;i<points.length;i+=2)path.lineTo(points[i],points[i+1]);
        return new Geometry(path,false,points.length/2,0,0);
    }
    private static void drawGeometry(Canvas canvas,Paint paint,Geometry geometry,int color,float width){
        paint.setColor(color);paint.setStrokeWidth(width);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        if(geometry.path==null){paint.setStyle(Paint.Style.FILL);canvas.drawCircle(geometry.dotX,geometry.dotY,width/2,paint);}
        else{paint.setStyle(geometry.fill?Paint.Style.FILL:Paint.Style.STROKE);canvas.drawPath(geometry.path,paint);}
    }
}
