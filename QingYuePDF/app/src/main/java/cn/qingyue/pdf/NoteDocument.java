package cn.qingyue.pdf;

import java.io.*;
import java.util.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

/** Vector note data. Coordinates use points and may extend on either axis on infinite paper. */
public final class NoteDocument {
    public static final int STROKE=0,LINE=1,CIRCLE=2,RECTANGLE=3,ARROW=4,IMAGE=5,TEXT=6;
    static final int MAX_ITEMS=10000,MAX_POINTS=1000000;
    /** Writing-tool styles stored with a stroke since wire v4; the values are mirrored by NoteInk. */
    public static final int STYLE_PLAIN=0,STYLE_PEN=1,STYLE_BALLPOINT=2,STYLE_PENCIL=3,STYLE_MARKER=4;
    static final float MIN_FACTOR=.05f,MAX_FACTOR=1.6f;
    /** Largest half width of a stroke whose vertices carry width factors. Self-contained on purpose. */
    static float reach(float width,float[] factors){
        if(factors==null)return width/2;float most=MIN_FACTOR;
        for(float value:factors)if(value==value)most=Math.max(most,Math.min(MAX_FACTOR,value));
        return width*most/2;
    }
    private static final int MAGIC=0x514e4f54,VERSION=4,MAX_PAGES=500;
    public final String template,size;
    public final double width,height;
    public double centerX,centerY,zoom=1;
    public boolean viewportSaved;
    private List<Item> items=new ArrayList<>();
    // Stable page tokens survive reordering. The limit is shared across all 500 pages.
    private static final int MAX_HISTORY = 30;
    private final ArrayDeque<Edit> undo=new ArrayDeque<>(), redo=new ArrayDeque<>();
    private static final class Edit {
        final String token;
        final List<Item> items;
        Edit(String token,List<Item> items){this.token=token;this.items=items;}
    }
    private long nextId=1;
    // Process-local save identity; wire format v3 remains unchanged.
    private Object saveSession=new Object();
    private long revision;
    boolean readFromPreviewV4;
    private final ArrayList<Page> pages=new ArrayList<>();
    private int currentPage;
    private static final class Page {
        final String token;
        List<Item> items; double x,y,zoom; boolean saved;
        long contentRevision;
        Page(List<Item> items,double x,double y,double zoom,boolean saved){this(UUID.randomUUID().toString(),items,x,y,zoom,saved);}
        Page(String token,List<Item> items,double x,double y,double zoom,boolean saved){this.token=token;this.items=items;this.x=x;this.y=y;this.zoom=zoom;this.saved=saved;}
    }

    public static final class Item {
        public final long id;
        public final int type,color;
        public final float width;
        /** Stroke vertices, or x1,y1,x2,y2 for geometry/image bounds. */
        public final double[] points;
        public final String image,text;
        /** Freehand strokes only (wire v4): width factor per vertex, or null for one constant width. */
        public final float[] pressures;
        /** One of the STYLE_ constants; STYLE_PLAIN for shapes and for ink stored before v4. */
        public final int style;
        private final double left,top,right,bottom;
        private final float eraseReach;
        public Item(long id,int type,int color,float width,double[] points,String image){this(id,type,color,width,points,image,"");}
        public Item(long id,int type,int color,float width,double[] points,String image,String text){this(id,type,color,width,points,image,text,null,STYLE_PLAIN);}
        public Item(long id,int type,int color,float width,double[] points,String image,String text,float[] pressures,int style){
            this(id,type,color,width,points,image,text,pressures,style,false);
        }
        /** The decoder already owns fresh arrays. The public constructors still isolate external inputs. */
        private Item(long id,int type,int color,float width,double[] points,String image,String text,float[] pressures,int style,boolean owned){
            this.id=id;this.type=type;this.color=color;this.width=width;this.points=owned?points:points.clone();this.image=image==null?"":image;this.text=text==null?"":text;
            this.pressures=owned||pressures==null?pressures:pressures.clone();this.style=style;
            validate();
            double l=points[0],t=points[1],r=l,b=t;for(int i=2;i<points.length;i+=2){l=Math.min(l,points[i]);r=Math.max(r,points[i]);t=Math.min(t,points[i+1]);b=Math.max(b,points[i+1]);}
            if(type==ARROW){double[] a=arrowHeads(points,width);for(int i=0;i<4;i+=2){l=Math.min(l,a[i]);r=Math.max(r,a[i]);t=Math.min(t,a[i+1]);b=Math.max(b,a[i+1]);}}
            left=l;top=t;right=r;bottom=b;eraseReach=reach(width,this.pressures);
        }
        private void validate(){
            if(id<=0||type<STROKE||type>TEXT||!finite(width)||width<=0||width>200||points.length<2||points.length%2!=0||points.length>MAX_POINTS*2)throw new IllegalArgumentException("无效的笔记图形");
            if(type!=STROKE&&points.length!=4)throw new IllegalArgumentException("无效的图形坐标");
            for(double v:points)if(!finite(v))throw new IllegalArgumentException("无效的笔记坐标");
            if(style<STYLE_PLAIN||style>STYLE_MARKER||(type!=STROKE&&(style!=STYLE_PLAIN||pressures!=null)))throw new IllegalArgumentException("无效的笔迹样式");
            if(pressures!=null){if(pressures.length!=points.length/2)throw new IllegalArgumentException("无效的压感数据");for(float v:pressures)if(!finite(v)||v<0||v>4)throw new IllegalArgumentException("无效的压感数据");}
            if(type==IMAGE&&(!image.matches("[a-zA-Z0-9_-]+\\.(jpg|jpeg|png|webp)")||points[2]<=points[0]||points[3]<=points[1]))throw new IllegalArgumentException("无效的笔记图片");
            if(type==TEXT&&(text.isEmpty()||text.length()>16000||points[2]-points[0]<24||points[3]<=points[1]))throw new IllegalArgumentException("无效的文本框");
            // For TEXT only, image stores an optional local qingyue://source URI (v2 wire slot).
            if(type==TEXT&&!image.isEmpty()&&(!image.startsWith("qingyue://source?")||image.length()>60000))throw new IllegalArgumentException("无效的笔记来源链接");
        }
        /** True when this item has optional brush data in addition to its v3 geometry. */
        boolean extended(){return pressures!=null||style!=STYLE_PLAIN;}
        /** Item geometry is read-only after publication, as in save snapshots and undo entries. */
        private Item(Item source,long id,int color){
            if(id<=0)throw new IllegalArgumentException("无效的笔记项目编号");
            this.id=id;this.color=color;type=source.type;width=source.width;
            image=source.image;text=source.text;style=source.style;
            points=source.points;pressures=source.pressures;
            left=source.left;top=source.top;right=source.right;bottom=source.bottom;eraseReach=source.eraseReach;
        }
        public Item withId(long newId){return new Item(this,newId,color);}
        public Item withColor(int value){return color==value?this:new Item(this,id,value);}
        /** Same vertices moved or scaled: per-vertex pressure still applies. */
        public Item withGeometry(double[] moved,float newWidth){return new Item(id,type,color,newWidth,moved,image,text,pressures!=null&&moved.length==points.length?pressures:null,style);}
        public Item bounds(double x,double y,double w,double h){return new Item(id,type,color,width,new double[]{x,y,x+w,y+h},image,text);}
        public Item withText(String value,float size,int ink,double height){return new Item(id,TEXT,ink,size,new double[]{left,top,right,top+height},image,value);}
        public double left(){return left;}
        public double top(){return top;}
        public double right(){return right;}
        public double bottom(){return bottom;}
        public boolean near(double x,double y,double radius){
            if(type==IMAGE||type==TEXT)return x>=left()-radius&&x<=right()+radius&&y>=top()-radius&&y<=bottom()+radius;
            double r=radius+(pressures==null?width*.5:reach(width,pressures));
            if(x<left()-r||x>right()+r||y<top()-r||y>bottom()+r)return false;
            if(type==STROKE||type==LINE||type==ARROW){
                if(points.length==2)return Math.hypot(x-points[0],y-points[1])<=r;
                for(int i=2;i<points.length;i+=2)if(segmentDistance(x,y,points[i-2],points[i-1],points[i],points[i+1])<=r)return true;
                if(type==ARROW){double[] a=arrowHeads(points,width);return segmentDistance(x,y,points[2],points[3],a[0],a[1])<=r||segmentDistance(x,y,points[2],points[3],a[2],a[3])<=r;}
                return false;
            }
            double l=left(),t=top(),rr=right(),b=bottom();
            if(type==RECTANGLE)return segmentDistance(x,y,l,t,rr,t)<=r||segmentDistance(x,y,rr,t,rr,b)<=r||segmentDistance(x,y,rr,b,l,b)<=r||segmentDistance(x,y,l,b,l,t)<=r;
            double cx=(l+rr)/2,cy=(t+b)/2,rx=(rr-l)/2,ry=(b-t)/2;
            if(rx==0||ry==0)return segmentDistance(x,y,l,t,rr,b)<=r;
            double angle=Math.atan2((y-cy)/ry,(x-cx)/rx);
            return Math.hypot(x-cx-rx*Math.cos(angle),y-cy-ry*Math.sin(angle))<=r;
        }
    }
    private NoteDocument(String template,String size){
        if(!Arrays.asList("blank","ruled","grid").contains(template))throw new IllegalArgumentException("未知的纸张背景");
        this.template=template;this.size=size;double[] mm;
        switch(size){case "A3":mm=new double[]{297,420};break;case "A4":mm=new double[]{210,297};break;case "A5":mm=new double[]{148,210};break;case "B4":mm=new double[]{250,353};break;case "B5":mm=new double[]{176,250};break;case "Letter":mm=new double[]{215.9,279.4};break;case "infinite":mm=new double[]{0,0};break;default:throw new IllegalArgumentException("未知的纸张大小");}
        width=mm[0]*72/25.4;height=mm[1]*72/25.4;centerX=width/2;centerY=height/2;pages.add(new Page(items,centerX,centerY,zoom,false));
    }
    public static NoteDocument create(String template,String size){return new NoteDocument(template,size);}
    public boolean infinite(){return width==0;}
    public List<Item> items(){return Collections.unmodifiableList(items);}
    public int pageCount(){return pages.size();}
    public int currentPage(){return currentPage;}
    /** Process-local page identity. A disk reload gives each page a new token. */
    public String pageToken(int index){return pages.get(index).token;}
    long pageRevision(int index){return pages.get(index).contentRevision;}
    boolean canAddPage(){return pages.size()<MAX_PAGES;}
    /** Returns -1 if the captured page was deleted or belongs to another load. */
    public int pageIndex(String token){if(token==null)return -1;for(int i=0;i<pages.size();i++)if(pages.get(i).token.equals(token))return i;return -1;}
    public List<Item> pageItems(int index){if(index<0||index>=pages.size())throw new IndexOutOfBoundsException();return Collections.unmodifiableList(index==currentPage?items:pages.get(index).items);}
    // A preview must not select the neighboring page or clear the current undo stack.
    double pageZoom(int index, double fit) { Page p=pages.get(index); return p.saved ? p.zoom : fit; }
    double pageCenterX(int index) { Page p=pages.get(index); return p.saved ? p.x : width/2; }
    double pageCenterY(int index) { Page p=pages.get(index); return p.saved ? p.y : height/2; }
    private void storePage(){Page p=pages.get(currentPage);p.items=items;p.x=centerX;p.y=centerY;p.zoom=zoom;p.saved=viewportSaved;}
    public void selectPage(int index){if(index<0||index>=pages.size())throw new IndexOutOfBoundsException();if(index==currentPage)return;storePage();currentPage=index;Page p=pages.get(index);items=p.items;centerX=p.x;centerY=p.y;zoom=p.zoom;viewportSaved=p.saved;touch();}
    Object saveSession(){return saveSession;}
    public long revision(){return revision;}
    private void touch(){if(revision==Long.MAX_VALUE){saveSession=new Object();revision=0;}else revision++;}
    public void setViewport(double x,double y,double scale,boolean saved){
        if(Double.doubleToLongBits(centerX)==Double.doubleToLongBits(x)&&Double.doubleToLongBits(centerY)==Double.doubleToLongBits(y)
                &&Double.doubleToLongBits(zoom)==Double.doubleToLongBits(scale)&&viewportSaved==saved)return;
        centerX=x;centerY=y;zoom=scale;viewportSaved=saved;touch();
    }
    public void clearViewport(){if(viewportSaved){viewportSaved=false;touch();}}
    public int addPage(){return insertPage(pages.size());}
    enum PageChange {MOVE,COPY,DELETE}
    static int pageLimit(){return MAX_PAGES;}
    public int duplicatePage(){return changePages(PageChange.COPY,new int[]{currentPage},currentPage+1);}
    public int deletePage(){return changePages(PageChange.DELETE,new int[]{currentPage},0);}
    /** Clearing an active page is one undoable edit. */
    public void clearPage(){if(!items.isEmpty())commit(new ArrayList<>());}

    /**
     * Change the page order in one commit. The destination is the index of the first
     * selected page in the final document, not a potentially ambiguous old page index.
     * Selected pages always retain their original relative order.
     */
    int changePages(PageChange change,int[] indices,int destination){
        if(change==null||indices==null||indices.length==0)throw new IllegalArgumentException("请先选择页面");
        int count=pageCount();
        BitSet mask=new BitSet(count);
        for(int i:indices){
            if(i<0||i>=count||mask.get(i))throw new IllegalArgumentException("页面已变化，请重新选择");
            mask.set(i);
        }
        if(change==PageChange.DELETE&&indices.length>=count)throw new IllegalStateException("至少保留一页纸张");
        if(change==PageChange.COPY&&indices.length>MAX_PAGES-count)throw new IllegalStateException("复制后会超过 "+MAX_PAGES+" 页，请减少选择");
        int last=change==PageChange.COPY?count:count-indices.length;
        if(change!=PageChange.DELETE&&(destination<0||destination>last))throw new IllegalArgumentException("目标页码超出范围");

        storePage();
        Page active=pages.get(currentPage);
        ArrayList<Page> group=new ArrayList<>(indices.length),next=new ArrayList<>(count+indices.length);
        for(int i=0;i<count;i++){
            if(mask.get(i))group.add(pages.get(i));
            if(!mask.get(i)||change==PageChange.COPY)next.add(pages.get(i));
        }
        if(change==PageChange.DELETE){
            if(mask.get(currentPage)){
                int following=currentPage-mask.get(0,currentPage).cardinality();
                active=next.get(Math.min(following,next.size()-1));
            }
            for(Page removed:group){discard(undo,removed.token);discard(redo,removed.token);}
        }else if(change==PageChange.COPY){
            long total=0;
            for(Page source:group)total+=source.items.size();
            if(total>Long.MAX_VALUE-nextId)throw new IllegalStateException("笔记项目已达上限");
            // Only records and IDs are duplicated. Keep a single operation within an eighth of the heap.
            if(total>Math.max(MAX_ITEMS,Runtime.getRuntime().maxMemory()/8/144))throw new IllegalStateException("这批页面笔迹太多，请分批复制");
            long id=nextId;
            for(Page source:group){
                ArrayList<Item> copy=new ArrayList<>(source.items.size());
                for(Item item:source.items)copy.add(item.withId(id++));
                next.add(destination++,new Page(copy,source.x,source.y,source.zoom,source.saved));
            }
            nextId=id;
            active=next.get(destination-group.size());
        }else {
            next.addAll(destination,group);
            if(pages.equals(next))return currentPage;
        }
        pages.clear();pages.addAll(next);
        currentPage=pages.indexOf(active);
        items=active.items;centerX=active.x;centerY=active.y;zoom=active.zoom;viewportSaved=active.saved;
        touch();return currentPage;
    }
    /** Inserts an empty page before index (0..pageCount), selecting the new page. */
    public int insertPage(int index){if(index<0||index>pages.size())throw new IndexOutOfBoundsException();if(pages.size()>=MAX_PAGES)throw new IllegalStateException("页数已达上限");storePage();pages.add(index,new Page(new ArrayList<>(),width/2,height/2,1,false));if(currentPage>=index)currentPage++;selectPage(index);touch();return currentPage;}
    public void movePage(int from,int to){
        if(from<0||to<0||from>=pages.size()||to>=pages.size())throw new IndexOutOfBoundsException();
        if(from!=to)changePages(PageChange.MOVE,new int[]{from},to);
    }
    public long newId(){if(nextId==Long.MAX_VALUE)throw new IllegalStateException("笔记项目已达上限");return nextId++;}
    public Item find(long id){for(Item item:items)if(item.id==id)return item;return null;}
    public void add(Item item){List<Item> next=new ArrayList<>(items);next.add(item);commit(next);}
    public void replace(Item item){List<Item> next=new ArrayList<>(items);for(int i=0;i<next.size();i++)if(next.get(i).id==item.id){next.set(i,item);commit(next);return;}}
    /** Applies group transforms, paste, delete or layer order as one history entry. */
    public void applyItems(List<Item> next){if(next==null)throw new IllegalArgumentException("无效的笔记项目");if(!items.equals(next))commit(new ArrayList<>(next));}
    public void remove(Set<Long> ids){List<Item> next=new ArrayList<>();for(Item item:items)if(!ids.contains(item.id))next.add(item);if(next.size()!=items.size())commit(next);}
    public void remove(long id){remove(Collections.singleton(id));}
    /** Commits one eraser gesture as one history entry. Preview pieces may share their source id. */
    public boolean applyErasure(List<Item> preview){
        if(preview==null||preview.equals(items))return false;
        ArrayList<Item> next=new ArrayList<>(preview.size());HashSet<Long> used=new HashSet<>();
        for(Item item:preview){
            long id=item.id;
            if(!used.add(id)){id=newId();used.add(id);item=item.withId(id);}
            next.add(item);
        }
        commit(next);return true;
    }
    /** Pure geometry transform for live eraser preview; image items are untouched. */
    public static List<Item> eraseSweep(List<Item> source,double ax,double ay,double bx,double by,double radius){
        return eraseSweep(source,ax,ay,bx,by,radius,false,false,null);
    }
    static List<Item> eraseSweep(List<Item> source,double ax,double ay,double bx,double by,double radius,
                                 boolean whole,boolean onlyMarker,Integer onlyColor){
        if(source==null||!finite(ax)||!finite(ay)||!finite(bx)||!finite(by)||!finite(radius)||radius<=0)
            throw new IllegalArgumentException("无效的橡皮轨迹");
        ArrayList<Item> result=null;
        for(int index=0;index<source.size();index++){
            Item item=source.get(index);
            boolean marker=item.type==STROKE&&(item.style==STYLE_MARKER||(item.style==STYLE_PLAIN&&(item.color>>>24)==0x55));
            if(item.type==IMAGE||item.type==TEXT||(onlyMarker&&!marker)
                    ||(onlyColor!=null&&((onlyColor^item.color)&0xffffff)!=0)){
                if(result!=null)result.add(item);continue;
            }
            // The eraser cuts along the centre line; the widest point of a pressure stroke decides the reach.
            double effective=radius+item.eraseReach;
            if(Math.max(ax,bx)+effective<item.left()||Math.min(ax,bx)-effective>item.right()||
                    Math.max(ay,by)+effective<item.top()||Math.min(ay,by)-effective>item.bottom()){
                if(result!=null)result.add(item);continue;
            }
            List<double[]> paths=erasablePaths(item);boolean hit=false;
            for(double[] path:paths){if(path.length==2)hit=segmentDistance(path[0],path[1],ax,ay,bx,by)<=effective;
                else for(int i=2;i<path.length&&!hit;i+=2)hit=segmentsNear(path[i-2],path[i-1],path[i],path[i+1],ax,ay,bx,by,effective);
                if(hit)break;}
            if(!hit){if(result!=null)result.add(item);continue;}
            if(result==null){
                result=new ArrayList<>(source.size());
                for(int i=0;i<index;i++)result.add(source.get(i));
            }
            if(whole)continue;
            int firstPiece=result.size();
            // Only a freehand stroke's own path carries pressure; shape outlines are synthesized.
            final float[] pressure=item.type==STROKE?item.pressures:null;final int style=item.type==STROKE?item.style:STYLE_PLAIN;
            for(double[] path:paths){if(path.length==2){if(segmentDistance(path[0],path[1],ax,ay,bx,by)>effective)result.add(new Item(item.id,STROKE,item.color,item.width,path,"","",pressure,style));continue;}
            ArrayList<Double> kept=new ArrayList<>();ArrayList<Float> keptPressure=pressure==null?null:new ArrayList<>();
            for(int i=2;i<path.length;i+=2){
                double x0=path[i-2],y0=path[i-1],x1=path[i],y1=path[i+1];
                float p0=pressure==null?1:pressure[i/2-1],p1=pressure==null?1:pressure[i/2];
                double[] cut=eraseInterval(x0,y0,x1,y1,ax,ay,bx,by,effective);
                if(cut==null){if(kept.isEmpty())keep(kept,keptPressure,x0,y0,p0);keep(kept,keptPressure,x1,y1,p1);continue;}
                if(cut[0]>0){if(kept.isEmpty())keep(kept,keptPressure,x0,y0,p0);keep(kept,keptPressure,x0+(x1-x0)*cut[0],y0+(y1-y0)*cut[0],(float)(p0+(p1-p0)*cut[0]));}
                flushErasedPiece(item,kept,keptPressure,style,result);
                if(cut[1]<1){keep(kept,keptPressure,x0+(x1-x0)*cut[1],y0+(y1-y0)*cut[1],(float)(p0+(p1-p0)*cut[1]));keep(kept,keptPressure,x1,y1,p1);}
            }
            flushErasedPiece(item,kept,keptPressure,style,result);
            }
            if(item.type==CIRCLE||item.type==RECTANGLE)joinClosedSeam(result,firstPiece);
        }
        if(result==null)return source;
        long points=0;if(result.size()>MAX_ITEMS)throw new IllegalArgumentException("这份笔记的图形过多，请新建一份笔记");
        for(Item item:result){points+=item.points.length/2;if(points>MAX_POINTS)throw new IllegalArgumentException("这份笔记的笔迹过多，请新建一份笔记");}
        return result;
    }
    private static void keep(ArrayList<Double> points,ArrayList<Float> pressures,double x,double y,float pressure){points.add(x);points.add(y);if(pressures!=null)pressures.add(pressure);}
    private static void flushErasedPiece(Item source,ArrayList<Double> points,ArrayList<Float> pressures,int style,List<Item> out){
        if(!points.isEmpty()){
            double[] coordinates=new double[points.size()];for(int i=0;i<coordinates.length;i++)coordinates[i]=points.get(i);
            float[] kept=null;if(pressures!=null){kept=new float[pressures.size()];for(int i=0;i<kept.length;i++)kept[i]=pressures.get(i);}
            out.add(new Item(source.id,STROKE,source.color,source.width,coordinates,"","",kept,style));
            points.clear();if(pressures!=null)pressures.clear();
        }
    }
    private static void joinClosedSeam(ArrayList<Item> pieces,int firstIndex){
        if(pieces.size()-firstIndex<2)return;Item first=pieces.get(firstIndex),last=pieces.get(pieces.size()-1);
        if(Math.hypot(last.points[last.points.length-2]-first.points[0],last.points[last.points.length-1]-first.points[1])>1e-8)return;
        double[] joined=Arrays.copyOf(last.points,last.points.length+first.points.length-2);
        System.arraycopy(first.points,2,joined,last.points.length,first.points.length-2);
        pieces.set(firstIndex,new Item(first.id,STROKE,first.color,first.width,joined,""));pieces.remove(pieces.size()-1);
    }
    static List<double[]> erasablePaths(Item item){
        double[] p=item.points;if(item.type==STROKE||item.type==LINE)return Collections.singletonList(p);
        if(item.type==ARROW){double[] a=arrowHeads(p,item.width);return Arrays.asList(new double[]{p[0],p[1],p[2],p[3]},
                new double[]{p[2],p[3],a[0],a[1]},new double[]{p[2],p[3],a[2],a[3]});}
        double l=item.left(),t=item.top(),r=item.right(),b=item.bottom();
        if(item.type==RECTANGLE)return Collections.singletonList(new double[]{l,t,r,t,r,b,l,b,l,t});
        int segments=64;double[] outline=new double[(segments+1)*2];
        for(int i=0;i<=segments;i++){double angle=2*Math.PI*i/segments;outline[i*2]=(l+r)/2+(r-l)/2*Math.cos(angle);outline[i*2+1]=(t+b)/2+(b-t)/2*Math.sin(angle);}
        return Collections.singletonList(outline);
    }
    static boolean segmentsNear(double ax,double ay,double bx,double by,double cx,double cy,double dx,double dy,double radius){
        double ux=bx-ax,uy=by-ay,vx=dx-cx,vy=dy-cy,den=ux*vy-uy*vx;
        if(Math.abs(den)>1e-12){double wx=cx-ax,wy=cy-ay,s=(wx*vy-wy*vx)/den,t=(wx*uy-wy*ux)/den;if(s>=0&&s<=1&&t>=0&&t<=1)return true;}
        return segmentDistance(ax,ay,cx,cy,dx,dy)<=radius||segmentDistance(bx,by,cx,cy,dx,dy)<=radius||
                segmentDistance(cx,cy,ax,ay,bx,by)<=radius||segmentDistance(dx,dy,ax,ay,bx,by)<=radius;
    }
    /** A capsule is convex, so its intersection with each ink segment is one interval. */
    private static double[] eraseInterval(double x0,double y0,double x1,double y1,double ax,double ay,double bx,double by,double radius){
        if(Math.max(x0,x1)+radius<Math.min(ax,bx)||Math.min(x0,x1)-radius>Math.max(ax,bx)||
                Math.max(y0,y1)+radius<Math.min(ay,by)||Math.min(y0,y1)-radius>Math.max(ay,by))return null;
        double squared=radius*radius,lo=0,hi=1;
        for(int i=0;i<48;i++){double a=lo+(hi-lo)/3,b=hi-(hi-lo)/3;
            if(eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,a)<eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,b))hi=b;else lo=a;}
        double min=(lo+hi)/2;
        if(eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,min)>squared)return null;
        double start=0,end=1;
        if(eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,0)>squared){lo=0;hi=min;for(int i=0;i<48;i++){double mid=(lo+hi)/2;if(eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,mid)>squared)lo=mid;else hi=mid;}start=hi;}
        if(eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,1)>squared){lo=min;hi=1;for(int i=0;i<48;i++){double mid=(lo+hi)/2;if(eraserDistanceSquared(x0,y0,x1,y1,ax,ay,bx,by,mid)>squared)hi=mid;else lo=mid;}end=lo;}
        return end-start>1e-12?new double[]{start,end}:null;
    }
    private static double eraserDistanceSquared(double x0,double y0,double x1,double y1,double ax,double ay,double bx,double by,double t){
        double x=x0+(x1-x0)*t,y=y0+(y1-y0)*t,dx=bx-ax,dy=by-ay,den=dx*dx+dy*dy;
        double u=den==0?0:Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/den));
        double ex=x-ax-u*dx,ey=y-ay-u*dy;return ex*ex+ey*ey;
    }
    private static void discard(ArrayDeque<Edit> history,String token){
        for(Iterator<Edit> it=history.iterator();it.hasNext();)if(it.next().token.equals(token))it.remove();
    }
    private void replaceContent(List<Item> next){
        items=next;
        Page page=pages.get(currentPage);
        page.items=next;
        page.contentRevision++;
        touch();
    }
    private void commit(List<Item> next){
        validateItems(next);
        String token=pageToken(currentPage);
        discard(redo,token);
        undo.addLast(new Edit(token,items));
        if(undo.size()>MAX_HISTORY)undo.removeFirst();
        replaceContent(next);
    }
    private boolean history(ArrayDeque<Edit> from,ArrayDeque<Edit> to){
        String token=pageToken(currentPage);
        for(Iterator<Edit> it=from.descendingIterator();it.hasNext();){
            Edit edit=it.next();
            if(!edit.token.equals(token))continue;
            if(to!=null){
                it.remove();
                to.addLast(new Edit(token,items));
                if(to.size()>MAX_HISTORY)to.removeFirst();
                replaceContent(edit.items);
            }
            return true;
        }
        return false;
    }
    public boolean canUndo(){return history(undo,null);}
    public boolean canRedo(){return history(redo,null);}
    public boolean undo(){return history(undo,redo);}
    public boolean redo(){return history(redo,undo);}
    public NoteDocument copy(){
        storePage();
        NoteDocument d=new NoteDocument(template,size);
        d.pages.clear();
        for(Page p:pages){
            // Content changes always replace the list. Saving only needs a new viewport per page.
            Page copy=new Page(p.token,p.items,p.x,p.y,p.zoom,p.saved);
            copy.contentRevision=p.contentRevision;
            d.pages.add(copy);
        }
        d.currentPage=currentPage;d.items=d.pages.get(currentPage).items;d.nextId=nextId;
        d.centerX=centerX;d.centerY=centerY;d.zoom=zoom;d.viewportSaved=viewportSaved;
        d.saveSession=saveSession;d.revision=revision;
        return d;
    }
    private static void validateItems(List<Item> items){
        if(items.size()>MAX_ITEMS)throw new IllegalArgumentException("这份笔记的图形过多，请新建一份笔记");
        int count=0;Set<Long> ids=new HashSet<>();
        for(Item item:items){item.validate();if(!ids.add(item.id))throw new IllegalArgumentException("重复的图形编号");count+=item.points.length/2;if(count>MAX_POINTS)throw new IllegalArgumentException("这份笔记的笔迹过多，请新建一份笔记");}
    }
    public static void write(OutputStream stream,NoteDocument d)throws IOException{
        d.storePage();
        Set<Long> allIds=new HashSet<>();
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(stream));
        out.writeInt(MAGIC);out.writeInt(3);out.writeUTF(d.template);out.writeUTF(d.size);
        out.writeInt(d.pages.size());out.writeInt(d.currentPage);
        for(Page page:d.pages){
            validateItems(page.items);
            if(!finite(page.x)||!finite(page.y)||!finite(page.zoom)||page.zoom<.025||page.zoom>32)throw new IOException("无效的笔记视图坐标");
            out.writeBoolean(page.saved);out.writeDouble(page.x);out.writeDouble(page.y);out.writeDouble(page.zoom);out.writeInt(page.items.size());
            for(Item item:page.items){
                if(!allIds.add(item.id))throw new IOException("跨页重复的图形编号");
                out.writeLong(item.id);out.writeInt(item.type);out.writeInt(item.color);out.writeFloat(item.width);out.writeUTF(item.image);
                out.writeInt(item.points.length);for(double point:item.points)out.writeDouble(point);
                out.writeUTF(item.text);
            }
        }
        out.flush();
    }
    /** Hydrate optional ink only after the complete sidecar passed validation. */
    void restoreInk(Map<Long,Item> rich){
        storePage();
        for(Page page:pages){
            ArrayList<Item> restored=null;
            for(int i=0;i<page.items.size();i++){
                Item item=rich.get(page.items.get(i).id);
                if(item!=null){
                    if(restored==null)restored=new ArrayList<>(page.items);
                    restored.set(i,item);
                }
            }
            if(restored!=null)page.items=restored;
        }
        items=pages.get(currentPage).items;
    }
    public static NoteDocument read(InputStream stream)throws IOException{
        try{DataInputStream in=new DataInputStream(new BufferedInputStream(stream));if(in.readInt()!=MAGIC)throw new IOException("不支持的笔记版本");int version=in.readInt();if(version<1||version>VERSION)throw new IOException("不支持的笔记版本");NoteDocument d=create(in.readUTF(),in.readUTF());d.readFromPreviewV4=version==4;int pageCount=version>=3?in.readInt():1,active=version>=3?in.readInt():0;if(pageCount<1||pageCount>MAX_PAGES||active<0||active>=pageCount)throw new IOException("笔记页数无效");d.pages.clear();Set<Long> allIds=new HashSet<>();
            for(int page=0;page<pageCount;page++){boolean saved=in.readBoolean();double x=in.readDouble(),y=in.readDouble(),scale=in.readDouble();if(!finite(x)||!finite(y)||!finite(scale)||scale<.025||scale>32)throw new IOException("笔记视图数据损坏");int count=in.readInt();if(count<0||count>MAX_ITEMS)throw new IOException("笔记项目数量无效");int total=0;ArrayList<Item> pageItems=new ArrayList<>(count);for(int n=0;n<count;n++){long id=in.readLong();int type=in.readInt(),color=in.readInt();float width=in.readFloat();String image=in.readUTF();int len=in.readInt();if(len<2||len%2!=0||len>MAX_POINTS*2||(total+=len/2)>MAX_POINTS)throw new IOException("笔记坐标数量无效");double[] p=new double[len];for(int j=0;j<len;j++)p[j]=in.readDouble();String text=version==1?"":in.readUTF();float[] pressures=null;int style=STYLE_PLAIN;if(version>=4){style=in.readUnsignedByte();int pressureCount=in.readInt();if(pressureCount!=0&&pressureCount!=len/2)throw new IOException("笔记压感数据无效");if(pressureCount>0){pressures=new float[pressureCount];for(int j=0;j<pressureCount;j++)pressures[j]=in.readFloat();}}if(!allIds.add(id))throw new IOException("重复的图形编号");pageItems.add(new Item(id,type,color,width,p,image,text,pressures,style,true));if(id==Long.MAX_VALUE)throw new IOException("笔记项目编号无效");d.nextId=Math.max(d.nextId,id+1);}validateItems(pageItems);d.pages.add(new Page(pageItems,x,y,scale,saved));}d.currentPage=active;Page p=d.pages.get(active);d.items=p.items;d.centerX=p.x;d.centerY=p.y;d.zoom=p.zoom;d.viewportSaved=p.saved;if(in.read()!=-1)throw new IOException("笔记末尾数据损坏");return d;
        }catch(IllegalArgumentException e){throw new IOException("笔记数据损坏",e);}
    }
    public static double segmentDistance(double x,double y,double ax,double ay,double bx,double by){double dx=bx-ax,dy=by-ay;double denominator=dx*dx+dy*dy;double t=denominator==0?0:Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/denominator));return Math.hypot(x-ax-t*dx,y-ay-t*dy);}
    static double[] arrowHeads(double[] p,float width){double a=Math.atan2(p[3]-p[1],p[2]-p[0]),length=Math.min(Math.hypot(p[2]-p[0],p[3]-p[1])*.4,Math.max(12,width*4));return new double[]{p[2]-length*Math.cos(a-.5),p[3]-length*Math.sin(a-.5),p[2]-length*Math.cos(a+.5),p[3]-length*Math.sin(a+.5)};}
    static boolean finite(double value){return !Double.isNaN(value)&&!Double.isInfinite(value);}
}

/** Optional stroke data. Original v3 readers open document.qnote without this file. */
final class NoteInkFile {
    static final String NAME="document.qink";
    private static final int MAGIC=0x51494e31;
    private NoteInkFile(){}

    static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static String pendingName(byte[] fingerprint){
        StringBuilder name=new StringBuilder("ink-");
        for(byte b:fingerprint){
            name.append(Character.forDigit((b>>>4)&15,16));
            name.append(Character.forDigit(b&15,16));
        }
        return name.append(".qink").toString();
    }
    static int count(NoteDocument note){
        int count=0;
        for(int page=0;page<note.pageCount();page++)
            for(NoteDocument.Item item:note.pageItems(page))if(item.extended())count++;
        return count;
    }
    /** Bind each record to the actual vertices, including their order, in addition to the stable ID. */
    private static byte[] geometry(NoteDocument.Item item){
        MessageDigest hash=digest();
        byte[] block=new byte[1024];int used=0;
        for(double point:item.points){
            long bits=Double.doubleToLongBits(point);
            for(int shift=56;shift>=0;shift-=8)block[used++]=(byte)(bits>>>shift);
            if(used==block.length){hash.update(block);used=0;}
        }
        hash.update(block,0,used);
        return hash.digest();
    }
    static void write(OutputStream stream,NoteDocument note,int count)throws IOException{
        CRC32 crc=new CRC32();
        DataOutputStream out=new DataOutputStream(new CheckedOutputStream(new BufferedOutputStream(stream),crc));
        out.writeInt(MAGIC);out.writeInt(count);
        for(int page=0;page<note.pageCount();page++){
            for(NoteDocument.Item item:note.pageItems(page)){
                if(!item.extended())continue;
                out.writeLong(item.id);out.write(geometry(item));out.writeByte(item.style);
                out.writeInt(item.pressures==null?0:item.pressures.length);
                if(item.pressures!=null)for(float pressure:item.pressures)out.writeFloat(pressure);
            }
        }
        out.writeInt((int)crc.getValue());out.flush();
    }
    static void read(InputStream stream,NoteDocument note)throws IOException{
        CRC32 crc=new CRC32();
        DataInputStream in=new DataInputStream(new CheckedInputStream(new BufferedInputStream(stream),crc));
        if(in.readInt()!=MAGIC)throw new IOException("无效的笔刷文件");
        int count=in.readInt();
        if(count<0||count>500*NoteDocument.MAX_ITEMS)throw new IOException("无效的笔刷数量");
        Map<Long,NoteDocument.Item> strokes=new HashMap<>(),rich=new HashMap<>();
        for(int page=0;page<note.pageCount();page++)
            for(NoteDocument.Item item:note.pageItems(page))if(item.type==NoteDocument.STROKE)strokes.put(item.id,item);
        byte[] signature=new byte[32];
        for(int i=0;i<count;i++){
            long id=in.readLong();in.readFully(signature);
            int style=in.readUnsignedByte(),samples=in.readInt();
            if(style>NoteDocument.STYLE_MARKER||samples<0||samples>NoteDocument.MAX_POINTS)throw new IOException("无效的笔刷记录");
            NoteDocument.Item item=strokes.remove(id);
            boolean matches=item!=null&&(samples==0||samples==item.points.length/2)&&MessageDigest.isEqual(signature,geometry(item));
            float[] pressures=matches&&samples>0?new float[samples]:null;
            for(int j=0;j<samples;j++){
                float value=in.readFloat();
                if(!NoteDocument.finite(value)||value<0||value>4)throw new IOException("无效的笔刷压感");
                if(pressures!=null)pressures[j]=value;
            }
            if(matches)rich.put(id,new NoteDocument.Item(id,item.type,item.color,item.width,item.points,item.image,item.text,pressures,style));
        }
        int expected=(int)crc.getValue();
        if(in.readInt()!=expected||in.read()!=-1)throw new IOException("笔刷文件校验失败");
        note.restoreInk(rich);
    }
}
