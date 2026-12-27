package cn.qingyue.pdf;

import java.util.*;

/** Page-local selection and item transforms; pressure and pen style travel with the stroke. */
final class NoteEditorOps {
    static final int HANDWRITING=1, GRAPHICS=2, TEXT=4, IMAGE=8, ALL=15;
    private NoteEditorOps(){}

    static int kind(NoteDocument.Item item){
        if(item.type==NoteDocument.STROKE)return HANDWRITING;
        if(item.type==NoteDocument.TEXT)return TEXT;
        if(item.type==NoteDocument.IMAGE)return IMAGE;
        return GRAPHICS;
    }
    static Set<Long> select(List<NoteDocument.Item> items,List<double[]> path,boolean freeform,int filter){
        LinkedHashSet<Long> ids=new LinkedHashSet<>();if(path==null||path.size()<(freeform?3:2))return ids;
        double l=Double.POSITIVE_INFINITY,t=l,r=Double.NEGATIVE_INFINITY,b=r;
        for(double[] point:path){l=Math.min(l,point[0]);t=Math.min(t,point[1]);r=Math.max(r,point[0]);b=Math.max(b,point[1]);}
        if(r-l<1||b-t<1)return ids;
        List<double[]> polygon=freeform?path:Arrays.asList(
                new double[]{l,t},new double[]{r,t},new double[]{r,b},new double[]{l,b});
        for(NoteDocument.Item item:items){
            double radius=item.type==NoteDocument.IMAGE||item.type==NoteDocument.TEXT?0:item.width/2.0;
            if((kind(item)&filter)==0||item.right()+radius<l||item.left()-radius>r||item.bottom()+radius<t||item.top()-radius>b)continue;
            if(intersectsPolygon(item,polygon))ids.add(item.id);
        }
        return ids;
    }
    private static boolean intersectsPolygon(NoteDocument.Item item,List<double[]> polygon){
        if(item.type==NoteDocument.IMAGE||item.type==NoteDocument.TEXT){
            double[][] corners={{item.left(),item.top()},{item.right(),item.top()},
                    {item.right(),item.bottom()},{item.left(),item.bottom()}};
            for(double[] corner:corners)if(inside(corner[0],corner[1],polygon))return true;
            for(double[] p:polygon)if(p[0]>=item.left()&&p[0]<=item.right()&&p[1]>=item.top()&&p[1]<=item.bottom())return true;
            for(int i=0;i<4;i++)for(int j=0;j<polygon.size();j++){
                double[] a=corners[i],b=corners[(i+1)%4],c=polygon.get(j),d=polygon.get((j+1)%polygon.size());
                if(cross(a[0],a[1],b[0],b[1],c[0],c[1],d[0],d[1]))return true;
            }
            return false;
        }
        // Vector shapes are outlines. Their bounding-box interior is empty paper.
        double radius=item.width/2.0;
        for(double[] points:NoteDocument.erasablePaths(item)){
            for(int i=0;i<points.length;i+=2)if(inside(points[i],points[i+1],polygon))return true;
            if(points.length==2){for(int j=0;j<polygon.size();j++){
                double[] a=polygon.get(j),b=polygon.get((j+1)%polygon.size());
                if(NoteDocument.segmentDistance(points[0],points[1],a[0],a[1],b[0],b[1])<=radius)return true;
            }}
            for(int i=2;i<points.length;i+=2)for(int j=0;j<polygon.size();j++){
                double[] a=polygon.get(j),b=polygon.get((j+1)%polygon.size());
                if(NoteDocument.segmentsNear(points[i-2],points[i-1],points[i],points[i+1],a[0],a[1],b[0],b[1],radius))return true;
            }
        }
        return false;
    }
    private static boolean inside(double x,double y,List<double[]> polygon){
        boolean result=false;for(int i=0,j=polygon.size()-1;i<polygon.size();j=i++){
            double[] a=polygon.get(i),b=polygon.get(j);
            if((a[1]>y)!=(b[1]>y)&&x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0])result=!result;
        }return result;
    }
    private static boolean cross(double ax,double ay,double bx,double by,double cx,double cy,double dx,double dy){
        double a=orientation(ax,ay,bx,by,cx,cy),b=orientation(ax,ay,bx,by,dx,dy);
        double c=orientation(cx,cy,dx,dy,ax,ay),d=orientation(cx,cy,dx,dy,bx,by);
        return a*b<=0&&c*d<=0&&Math.max(Math.min(ax,bx),Math.min(cx,dx))<=Math.min(Math.max(ax,bx),Math.max(cx,dx))&&Math.max(Math.min(ay,by),Math.min(cy,dy))<=Math.min(Math.max(ay,by),Math.max(cy,dy));
    }
    private static double orientation(double ax,double ay,double bx,double by,double cx,double cy){return (bx-ax)*(cy-ay)-(by-ay)*(cx-ax);}
    static NoteDocument.Item translated(NoteDocument.Item item,double dx,double dy){
        double[] points=item.points.clone();for(int i=0;i<points.length;i+=2){points[i]+=dx;points[i+1]+=dy;}
        return item.withGeometry(points,item.width);
    }
    static NoteDocument.Item scaled(NoteDocument.Item item,double x,double y,double factor){
        if(!NoteDocument.finite(factor)||factor<=0)throw new IllegalArgumentException("无效的缩放比例");
        double[] points=item.points.clone();for(int i=0;i<points.length;i+=2){points[i]=x+(points[i]-x)*factor;points[i+1]=y+(points[i+1]-y)*factor;}
        float width=item.type==NoteDocument.IMAGE?item.width:(float)Math.max(.2,Math.min(item.type==NoteDocument.TEXT?72:200,item.width*factor));
        return item.withGeometry(points,width);
    }
    static NoteDocument.Item recolored(NoteDocument.Item item,int rgb){
        if(item.type==NoteDocument.IMAGE)return item;
        int color=(item.color&0xff000000)|(rgb&0x00ffffff);
        return item.withColor(color);
    }
    static double[] bounds(List<NoteDocument.Item> items,Set<Long> ids){
        double l=Double.POSITIVE_INFINITY,t=l,r=Double.NEGATIVE_INFINITY,b=r;
        for(NoteDocument.Item item:items)if(ids==null||ids.contains(item.id)){l=Math.min(l,item.left());t=Math.min(t,item.top());r=Math.max(r,item.right());b=Math.max(b,item.bottom());}
        return l==Double.POSITIVE_INFINITY?null:new double[]{l,t,r,b};
    }
    /** Edges 0..2 are left/center/right; 3..5 are top/center/bottom. */
    static List<NoteDocument.Item> align(List<NoteDocument.Item> items,Set<Long> ids,int edge){
        if(ids.size()<2||edge<0||edge>5)throw new IllegalArgumentException("请先圈选至少两个对象");
        double[] box=bounds(items,ids);
        if(box==null)return items;
        int axis=edge/3;
        double part=(edge%3)*.5;
        double target=(1-part)*box[axis]+part*box[axis+2];
        ArrayList<NoteDocument.Item> result=new ArrayList<>(items.size());
        for(NoteDocument.Item item:items){
            if(ids.contains(item.id)){
                double start=axis==0?item.left():item.top(),end=axis==0?item.right():item.bottom();
                double delta=target-((1-part)*start+part*end);
                if(Math.abs(delta)>1e-6)item=translated(item,axis==0?delta:0,axis==1?delta:0);
            }
            result.add(item);
        }
        return result;
    }

    static boolean canRotate(List<NoteDocument.Item> items,Set<Long> ids){
        if(ids.isEmpty())return false;
        for(NoteDocument.Item item:items)
            if(ids.contains(item.id)&&(item.type==NoteDocument.TEXT||item.type==NoteDocument.IMAGE))return false;
        return true;
    }

    static List<NoteDocument.Item> rotate(List<NoteDocument.Item> items,Set<Long> ids,boolean clockwise,double width,double height){
        if(!canRotate(items,ids))throw new IllegalArgumentException("旋转仅支持手写笔迹和图形");
        double[] box=bounds(items,ids);
        if(box==null)return items;
        double x=(box[0]+box[2])/2,y=(box[1]+box[3])/2;
        double w=box[3]-box[1],h=box[2]-box[0];
        if(width>0&&(w>width||h>height))throw new IllegalArgumentException("旋转后超出纸张，请先缩小选区");
        double nx=width==0?x:Math.max(w/2,Math.min(width-w/2,x));
        double ny=width==0?y:Math.max(h/2,Math.min(height-h/2,y));
        int sign=clockwise?1:-1;
        ArrayList<NoteDocument.Item> result=new ArrayList<>(items.size());
        for(NoteDocument.Item item:items){
            if(ids.contains(item.id)){
                double[] p=item.points.clone();
                for(int k=0;k<p.length;k+=2){
                    double dx=p[k]-x,dy=p[k+1]-y;
                    p[k]=nx-sign*dy;p[k+1]=ny+sign*dx;
                }
                item=item.withGeometry(p,item.width);
            }
            result.add(item);
        }
        return result;
    }

    static List<NoteDocument.Item> wholeStrokeErase(List<NoteDocument.Item> source,double ax,double ay,double bx,double by,double radius){
        return NoteDocument.eraseSweep(source,ax,ay,bx,by,radius,true,false,null);
    }
}
