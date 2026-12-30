package cn.qingyue.pdf;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small, forward-rejecting sidecar for bookmarks, highlights, text and placed images. */
public final class ReaderDocument {
    private static final int MAGIC=0x51524452, VERSION=3;
    static final int MAX_PHOTOS=5000;
    private static final int MAX_BOOKMARKS=5000, MAX_MARKUPS=20000, MAX_BOXES=200000;

    public static final class Box {
        /** Coordinates use the displayed page width as one unit and a top-left origin. */
        public final float left,top,right,bottom;
        public Box(float left,float top,float right,float bottom){
            if(!finite(left)||!finite(top)||!finite(right)||!finite(bottom)||left<0||right>1
                    ||top<0||bottom<top||right<left)throw new IllegalArgumentException("Invalid box");
            this.left=left;this.top=top;this.right=right;this.bottom=bottom;
        }
        public boolean intersects(float l,float t,float r,float b){return right>=l&&left<=r&&bottom>=t&&top<=b;}
    }

    public static final class Bookmark {
        public final String id,label;public final int page;public final long createdAt;
        public Bookmark(String id,int page,String label,long createdAt){
            this.id=required(id,80);this.label=clean(label,240);if(page<0)throw new IllegalArgumentException("page");
            this.page=page;this.createdAt=Math.max(0,createdAt);
        }
    }

    public static final class Markup {
        public final String id,quote;public final int page,color;public final long createdAt;
        public final List<Box> boxes;
        public Markup(String id,int page,int color,String quote,List<Box> boxes,long createdAt){
            this.id=required(id,80);if(page<0)throw new IllegalArgumentException("page");this.page=page;
            this.color=color;this.quote=clean(quote,4096);if(boxes==null||boxes.isEmpty()||boxes.size()>4096)throw new IllegalArgumentException("boxes");
            this.boxes=Collections.unmodifiableList(new ArrayList<>(boxes));this.createdAt=Math.max(0,createdAt);
        }
    }
    /** Page-width-normalized position and font size, with a top-left display origin. */
    public static final class TextBox {
        public final String id,text;public final int page,color;public final float x,y,size;public final long createdAt;
        final float layoutWidth,layoutHeight;
        final List<String> lines;
        public TextBox(String id,int page,String text,int color,float x,float y,float size,long createdAt){
            this.id=required(id,80);if(page<0||!finite(x)||!finite(y)||!finite(size)||x<0||x>1||y<0||size<=0||size>.2f)throw new IllegalArgumentException("Invalid text box");
            this.page=page;this.text=cleanText(text);if(this.text.isEmpty())throw new IllegalArgumentException("Empty text box");this.color=color;this.x=x;this.y=y;this.size=size;this.createdAt=Math.max(0,createdAt);
            // Store the original editable text. Soft wraps are shared by the screen, previews and export.
            int columns=Math.max(1,(int)(1.000001f/size));
            ArrayList<String> rows=new ArrayList<>();
            int start=0,length=0,widest=0;
            for(int at=0;at<this.text.length();){
                int code=this.text.codePointAt(at);
                if(code=='\n'||length==columns){
                    rows.add(this.text.substring(start,at));
                    widest=Math.max(widest,length);
                    length=0;
                    start=at+(code=='\n'?1:0);
                }
                if(code!='\n')length++;
                at+=Character.charCount(code);
            }
            rows.add(this.text.substring(start));
            lines=Collections.unmodifiableList(rows);
            layoutWidth=Math.min(1f,Math.max(.06f,Math.max(widest,length)*size));
            layoutHeight=rows.size()*size*1.25f;
        }
    }
    /** Immutable placement. The file is local and its unique name survives page insertion and restore. */
    public static final class Photo {
        private static final java.util.regex.Pattern NAME=java.util.regex.Pattern.compile(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png)");
        public final String file;
        public final int page;
        public final Box bounds;
        public static boolean validName(String name){return name!=null&&NAME.matcher(name).matches();}
        public Photo(String file,int page,Box bounds){
            if(!validName(file)||page<0||bounds==null||bounds.left>=bounds.right||bounds.top>=bounds.bottom)
                throw new IllegalArgumentException("Invalid PDF photo");
            this.file=file;this.page=page;this.bounds=bounds;
        }
        static Photo fit(String file,int page,int pixelsWide,int pixelsHigh,Box visible){
            if(pixelsWide<=0||pixelsHigh<=0)throw new IllegalArgumentException("Image dimensions");
            float scale=Math.min(.68f*(visible.right-visible.left)/pixelsWide,.68f*(visible.bottom-visible.top)/pixelsHigh);
            float halfW=pixelsWide*scale*.5f,halfH=pixelsHigh*scale*.5f;
            float x=(visible.left+visible.right)*.5f,y=(visible.top+visible.bottom)*.5f;
            return new Photo(file,page,new Box(x-halfW,y-halfH,x+halfW,y+halfH));
        }
        Photo moved(float dx,float dy,float pageHeight){
            Box b=bounds;
            dx=Math.max(-b.left,Math.min(dx,1-b.right));
            dy=Math.max(-b.top,Math.min(dy,pageHeight-b.bottom));
            return new Photo(file,page,new Box(Math.max(0,b.left+dx),Math.max(0,b.top+dy),
                    Math.min(1,b.right+dx),Math.min(pageHeight,b.bottom+dy)));
        }
        /** Project the drag onto the original diagonal. A corner never crosses its fixed opposite. */
        Photo resized(boolean left,boolean top,float dx,float dy,float minEdge,float pageHeight){
            Box b=bounds;
            float w=b.right-b.left,h=b.bottom-b.top,anchorX=left?b.right:b.left,anchorY=top?b.bottom:b.top;
            float limit=Math.min((left?anchorX:1-anchorX)/w,(top?anchorY:pageHeight-anchorY)/h);
            float ratio=1+((left?-dx:dx)*w+(top?-dy:dy)*h)/(w*w+h*h);
            float scale=Math.min(limit,Math.max(Math.min(1,minEdge/Math.max(w,h)),ratio));
            return new Photo(file,page,new Box(left?Math.max(0,anchorX-w*scale):anchorX,
                    top?Math.max(0,anchorY-h*scale):anchorY,left?anchorX:Math.min(1,anchorX+w*scale),
                    top?anchorY:Math.min(pageHeight,anchorY+h*scale)));
        }
    }

    private static String cleanText(String value){if(value==null)return "";String result=value.replace("\r\n","\n").replace('\r','\n').replace('\u0000',' ').replace("\t","    ");if(result.length()>8192)throw new IllegalArgumentException("文字框最多 8192 个字符（制表符按四个空格计算）");return result;}

    private final ArrayList<Bookmark> bookmarks=new ArrayList<>();
    private final ArrayList<Markup> markups=new ArrayList<>();
    private final ArrayList<TextBox> textBoxes=new ArrayList<>();

    private final ArrayList<Photo> photos=new ArrayList<>();
    public List<Photo> photos(){return Collections.unmodifiableList(new ArrayList<>(photos));}
    public List<Photo> photos(int page){
        ArrayList<Photo> result=new ArrayList<>();
        for(Photo p:photos)if(p.page==page)result.add(p);
        return result;
    }
    void replacePhotos(List<Photo> values){
        if(values==null||values.size()>MAX_PHOTOS)throw new IllegalArgumentException("Too many PDF photos");
        HashSet<String> names=new HashSet<>();
        for(Photo item:values)if(item==null||!names.add(item.file))throw new IllegalArgumentException("Duplicate PDF photo");
        photos.clear();photos.addAll(values);
    }

    public List<Bookmark> bookmarks(){return Collections.unmodifiableList(new ArrayList<>(bookmarks));}
    public List<Markup> markups(){return Collections.unmodifiableList(new ArrayList<>(markups));}
    public List<Markup> markups(int page){ArrayList<Markup> result=new ArrayList<>();for(Markup item:markups)if(item.page==page)result.add(item);return Collections.unmodifiableList(result);}
    public List<TextBox> textBoxes(){return Collections.unmodifiableList(new ArrayList<>(textBoxes));}
    public void replaceTextBoxes(List<TextBox> boxes){if(boxes==null||boxes.size()>5000)throw new IllegalArgumentException("Invalid text boxes");HashSet<String> ids=new HashSet<>();for(TextBox box:boxes)if(box==null||!ids.add(box.id))throw new IllegalArgumentException("Duplicate text box");textBoxes.clear();textBoxes.addAll(boxes);}
    public List<TextBox> textBoxes(int page){ArrayList<TextBox> result=new ArrayList<>();for(TextBox item:textBoxes)if(item.page==page)result.add(item);return Collections.unmodifiableList(result);}
    public TextBox addTextBox(int page,String text,int color,float x,float y,float size){if(textBoxes.size()>=5000)throw new IllegalStateException("Too many text boxes");TextBox item=new TextBox(UUID.randomUUID().toString(),page,text,color,x,y,size,System.currentTimeMillis());textBoxes.add(item);return item;}
    public TextBox updateTextBox(TextBox old,String text,int color,float x,float y,float size){if(old==null)throw new IllegalArgumentException("text box");for(int i=0;i<textBoxes.size();i++)if(textBoxes.get(i).id.equals(old.id)){TextBox item=new TextBox(old.id,old.page,text,color,x,y,size,old.createdAt);textBoxes.set(i,item);return item;}throw new IllegalArgumentException("Unknown text box");}
    /** Detached snapshot suitable for worker-thread persistence/export. Items are immutable. */
    public ReaderDocument copy(){ReaderDocument result=new ReaderDocument();result.bookmarks.addAll(bookmarks);result.markups.addAll(markups);result.textBoxes.addAll(textBoxes);result.photos.addAll(photos);return result;}
    /** Preserve stable IDs and coordinates while their original pages move. */
    public ReaderDocument insertingPage(int index,int oldCount)throws IOException {
        if(index<0||index>oldCount)throw new IOException("插页位置无效");
        ReaderDocument result=new ReaderDocument();
        for(Bookmark b:bookmarks)result.bookmarks.add(new Bookmark(b.id,shift(b.page,index,oldCount),b.label,b.createdAt));
        for(Markup m:markups)result.markups.add(new Markup(m.id,shift(m.page,index,oldCount),m.color,m.quote,m.boxes,m.createdAt));
        for(TextBox t:textBoxes)result.textBoxes.add(new TextBox(t.id,shift(t.page,index,oldCount),t.text,t.color,t.x,t.y,t.size,t.createdAt));
        for(Photo p:photos)result.photos.add(new Photo(p.file,shift(p.page,index,oldCount),p.bounds));
        return result;
    }
    private static int shift(int page,int index,int oldCount)throws IOException {if(page<0||page>=oldCount)throw new IOException("批注页码超出原文档，已取消插页");return page>=index?page+1:page;}
    /** Object ids follow the original. Duplicate pages get independent annotations and image files. */
    ReaderDocument rearranged(int[] original,int[] copies,Map<String,String> photoCopies)throws IOException{
        ReaderDocument next=new ReaderDocument();
        int boxes=0;
        for(Bookmark b:bookmarks){
            ensurePage(b.page,original.length);
            if(original[b.page]>=0)next.bookmarks.add(new Bookmark(b.id,original[b.page],b.label,b.createdAt));
            if(copies[b.page]>=0)next.bookmarks.add(new Bookmark(UUID.randomUUID().toString(),copies[b.page],b.label,b.createdAt));
        }
        for(Markup m:markups){
            ensurePage(m.page,original.length);
            if(original[m.page]>=0){next.markups.add(new Markup(m.id,original[m.page],m.color,m.quote,m.boxes,m.createdAt));boxes+=m.boxes.size();}
            if(copies[m.page]>=0){next.markups.add(new Markup(UUID.randomUUID().toString(),copies[m.page],m.color,m.quote,m.boxes,m.createdAt));boxes+=m.boxes.size();}
        }
        for(TextBox t:textBoxes){
            ensurePage(t.page,original.length);
            if(original[t.page]>=0)next.textBoxes.add(new TextBox(t.id,original[t.page],t.text,t.color,t.x,t.y,t.size,t.createdAt));
            if(copies[t.page]>=0)next.textBoxes.add(new TextBox(UUID.randomUUID().toString(),copies[t.page],t.text,t.color,t.x,t.y,t.size,t.createdAt));
        }
        for(Photo p:photos){
            ensurePage(p.page,original.length);
            if(original[p.page]>=0)next.photos.add(new Photo(p.file,original[p.page],p.bounds));
            if(copies[p.page]>=0){
                String file=UUID.randomUUID().toString()+p.file.substring(p.file.lastIndexOf('.'));
                photoCopies.put(p.file,file);
                next.photos.add(new Photo(file,copies[p.page],p.bounds));
            }
        }
        if(next.bookmarks.size()>MAX_BOOKMARKS||next.markups.size()>MAX_MARKUPS||boxes>MAX_BOXES
                ||next.textBoxes.size()>5000||next.photos.size()>MAX_PHOTOS)throw new IOException("复制后会超出批注数量上限，请减少选择");
        return next;
    }
    private static void ensurePage(int page,int count)throws IOException{
        if(page<0||page>=count)throw new IOException("批注页码超出原文档，已取消操作");
    }

    public boolean bookmarked(int page){for(Bookmark item:bookmarks)if(item.page==page)return true;return false;}
    public Bookmark addBookmark(int page,String label){
        if(bookmarks.size()>=MAX_BOOKMARKS)throw new IllegalStateException("Too many bookmarks");
        Bookmark item=new Bookmark(UUID.randomUUID().toString(),page,bookmarkName(label),System.currentTimeMillis());bookmarks.add(item);return item;
    }
    /** Keep stable identity, target page and creation time when the visible name changes. */
    public boolean renameBookmark(String id,String label){String name=bookmarkName(label);for(int i=0;i<bookmarks.size();i++){Bookmark old=bookmarks.get(i);if(old.id.equals(id)){bookmarks.set(i,new Bookmark(old.id,old.page,name,old.createdAt));return true;}}return false;}
    static String bookmarkName(String value){
        StringBuilder result=new StringBuilder();boolean space=false;
        if(value!=null)for(int offset=0;offset<value.length();){int cp=value.codePointAt(offset);offset+=Character.charCount(cp);if(Character.isISOControl(cp)||Character.isWhitespace(cp)||Character.getType(cp)==Character.FORMAT){space=result.length()>0;continue;}if(space&&result.length()<240)result.append(' ');space=false;if(result.length()+Character.charCount(cp)>240)break;result.appendCodePoint(cp);}
        String name=result.toString().trim();if(name.isEmpty())throw new IllegalArgumentException("请输入书签名称");return name;
    }
    public Markup addMarkup(int page,int color,String quote,List<Box> boxes){
        Markup item=new Markup(UUID.randomUUID().toString(),page,color,quote,boxes,System.currentTimeMillis());
        addMarkups(Collections.singletonList(item));return item;
    }
    /** Validate the whole selection before publishing any page. */
    void addMarkups(List<Markup> additions){
        if(additions.size()>MAX_MARKUPS-markups.size())throw new IllegalStateException("Too many markups");
        int available=MAX_BOXES;
        for(Markup m:markups)available-=m.boxes.size();
        for(Markup m:additions){
            available-=m.boxes.size();
            if(available<0)throw new IllegalStateException("Too many highlight rectangles");
        }
        markups.addAll(additions);
    }
    public boolean remove(String id){
        for(int i=0;i<bookmarks.size();i++)if(bookmarks.get(i).id.equals(id)){bookmarks.remove(i);return true;}
        for(int i=0;i<markups.size();i++)if(markups.get(i).id.equals(id)){markups.remove(i);return true;}
        for(int i=0;i<textBoxes.size();i++)if(textBoxes.get(i).id.equals(id)){textBoxes.remove(i);return true;}return false;
    }
    public boolean removeBookmarkAt(int page){boolean changed=false;for(int i=bookmarks.size()-1;i>=0;i--)if(bookmarks.get(i).page==page){bookmarks.remove(i);changed=true;}return changed;}

    public static ReaderDocument read(InputStream source)throws IOException {
        DataInputStream in=new DataInputStream(new BufferedInputStream(source));
        if(in.readInt()!=MAGIC)throw new IOException("Unknown reader sidecar");int version=in.readInt();if(version<1||version>VERSION)throw new IOException("Unknown reader sidecar");
        ReaderDocument result=new ReaderDocument();int bookmarkCount=in.readInt();
        if(bookmarkCount<0||bookmarkCount>MAX_BOOKMARKS)throw new IOException("Invalid bookmark count");
        try{
            for(int i=0;i<bookmarkCount;i++)result.bookmarks.add(new Bookmark(readString(in,80),in.readInt(),readString(in,240),in.readLong()));
            int markupCount=in.readInt(),totalBoxes=0;if(markupCount<0||markupCount>MAX_MARKUPS)throw new IOException("Invalid markup count");
            for(int i=0;i<markupCount;i++){
                String id=readString(in,80);int page=in.readInt(),color=in.readInt();long created=in.readLong();String quote=readString(in,4096);int count=in.readInt();
                if(count<1||count>4096||totalBoxes+count>MAX_BOXES)throw new IOException("Invalid box count");totalBoxes+=count;
                ArrayList<Box> boxes=new ArrayList<>();for(int b=0;b<count;b++)boxes.add(new Box(in.readFloat(),in.readFloat(),in.readFloat(),in.readFloat()));
                result.markups.add(new Markup(id,page,color,quote,boxes,created));
            }
            if(version>=2){int count=in.readInt();if(count<0||count>5000)throw new IOException("Invalid text box count");for(int i=0;i<count;i++)result.textBoxes.add(new TextBox(readString(in,80),in.readInt(),readString(in,8192),in.readInt(),in.readFloat(),in.readFloat(),in.readFloat(),in.readLong()));}
            if(version>=3){
                int count=in.readInt();
                if(count<0||count>MAX_PHOTOS)throw new IOException("Invalid photo count");
                ArrayList<Photo> entries=new ArrayList<>(count);
                for(int i=0;i<count;i++)entries.add(new Photo(readString(in,40),in.readInt(),
                        new Box(in.readFloat(),in.readFloat(),in.readFloat(),in.readFloat())));
                result.replacePhotos(entries);
            }
        }catch(IllegalArgumentException problem){throw new IOException("Invalid reader sidecar",problem);}
        if(in.read()!=-1)throw new IOException("Trailing reader data");return result;
    }

    public void write(OutputStream destination)throws IOException {
        int total=0;for(Markup item:markups)total+=item.boxes.size();
        if(bookmarks.size()>MAX_BOOKMARKS||markups.size()>MAX_MARKUPS||total>MAX_BOXES||textBoxes.size()>5000)throw new IOException("Reader sidecar is too large");
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(destination));out.writeInt(MAGIC);out.writeInt(photos.isEmpty()?2:VERSION);
        out.writeInt(bookmarks.size());for(Bookmark item:bookmarks){writeString(out,item.id);out.writeInt(item.page);writeString(out,item.label);out.writeLong(item.createdAt);}
        out.writeInt(markups.size());for(Markup item:markups){writeString(out,item.id);out.writeInt(item.page);out.writeInt(item.color);out.writeLong(item.createdAt);writeString(out,item.quote);out.writeInt(item.boxes.size());for(Box box:item.boxes){out.writeFloat(box.left);out.writeFloat(box.top);out.writeFloat(box.right);out.writeFloat(box.bottom);}}
        out.writeInt(textBoxes.size());for(TextBox item:textBoxes){writeString(out,item.id);out.writeInt(item.page);writeString(out,item.text);out.writeInt(item.color);out.writeFloat(item.x);out.writeFloat(item.y);out.writeFloat(item.size);out.writeLong(item.createdAt);}
        if(!photos.isEmpty()){
            out.writeInt(photos.size());
            for(Photo p:photos){
                writeString(out,p.file);out.writeInt(p.page);
                Box b=p.bounds;
                out.writeFloat(b.left);out.writeFloat(b.top);out.writeFloat(b.right);out.writeFloat(b.bottom);
            }
        }
        out.flush();
    }

    private static void writeString(DataOutputStream out,String value)throws IOException {byte[] bytes=value.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);}
    private static String readString(DataInputStream in,int maxCharacters)throws IOException {
        int length=in.readInt();if(length<0||length>maxCharacters*4)throw new IOException("Invalid string length");byte[] data=new byte[length];in.readFully(data);
        String value=new String(data,StandardCharsets.UTF_8);if(value.length()>maxCharacters)throw new IOException("String too long");return value;
    }
    private static String required(String value,int max){String clean=clean(value,max);if(clean.length()==0)throw new IllegalArgumentException("Required value");return clean;}
    private static String clean(String value,int max){if(value==null)return "";String clean=value.replace('\u0000',' ').trim();if(clean.length()<=max)return clean;return clean.substring(0,Character.isHighSurrogate(clean.charAt(max-1))?max-1:max);}
    private static boolean finite(float value){return !Float.isNaN(value)&&!Float.isInfinite(value);}
}
