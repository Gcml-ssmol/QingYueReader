package cn.qingyue.pdf;

import cn.qingyue.pdf.PdfTextSearch.PageText;
import cn.qingyue.pdf.PdfTextSearch.Token;
import cn.qingyue.pdf.ReaderDocument.Box;
import java.text.BreakIterator;
import java.util.*;

/** A page in reading order, plus a separate vertical index for touch hit testing. */
final class PdfSelectionLayout {
    enum Unit { WORD, SENTENCE, PARAGRAPH, PAGE }
    final PageText page;
    final boolean scan,typed;
    final int turn;
    private final float aspect;
    private final Row[] rows,vertical;
    private final int[] lineOf;
    private final float[] bottomOfPrefix;
    private final int[] hanBreaks;
    private static final class Row {
        final int first;
        int last;
        float left,top,right,bottom;
        boolean paragraph,possibleGutter;
        Row(int first,Box b){
            this.first=last=first;
            left=b.left;top=b.top;right=b.right;bottom=b.bottom;
        }
        float height(){return bottom-top;}
        float center(){return (top+bottom)*.5f;}
        boolean follows(Row prev){
            float h=Math.max(height(),prev.height());
            float gap=top-prev.bottom;
            if(center()<=prev.center()+.30f*h||gap>h*1.32f)return false;
            if(right<prev.left||left>prev.right)return false;
            if(Math.min(height(),prev.height())<.58f*h)return false;
            return left-prev.left<1.22f*h;
        }
        boolean contains(Box b,boolean narrow){
            float h=Math.max(height(),b.bottom-b.top);
            if(Math.abs(center()-(b.top+b.bottom)*.5f)>h*.55f)return false;
            float gap=Math.max(b.left-right,left-b.right);
            float threshold=Math.max(.024f,h*1.6f);
            if(narrow)return gap<threshold;
            if(b.left-right>=threshold&&b.left>=.3f&&right<=.7f)possibleGutter=true;
            return gap<Math.max(.047f,h*2.6f);
        }
        void add(int index,Box b){
            last=index;left=Math.min(left,b.left);top=Math.min(top,b.top);
            right=Math.max(right,b.right);bottom=Math.max(bottom,b.bottom);
        }
    }

    PdfSelectionLayout(PageText text,boolean scan){
        this(text,scan,false);
    }
    PdfSelectionLayout(PageText text,boolean scan,boolean typed){
        this.scan=scan;this.typed=typed;
        turn=text.turn;aspect=text.aspect;
        ArrayList<Row> lines=split(text,false);
        PageText ordered=typed?text:columnOrder(text,lines);
        if(!typed&&ordered==text){
            // A narrow gutter is easy to confuse with large word spacing. Recheck only
            // when multiple lines have a gap, and require paired rows before reordering.
            int candidates=0;
            for(Row row:lines)if(row.possibleGutter&&++candidates>=3){
                ordered=columnOrder(text,split(text,true));break;
            }
        }
        if(ordered!=text)lines=split(ordered,false);
        page=ordered;
        rows=lines.toArray(new Row[0]);
        lineOf=new int[size()];
        for(int i=0;i<rows.length;i++){
            Row r=rows[i];r.paragraph=i==0||!r.follows(rows[i-1]);
            if(typed&&i>0){
                r.paragraph=false;
                for(int k=page.tokens.get(r.first-1).end;k<page.tokens.get(r.first).start;k++)
                    if(page.text.charAt(k)=='\n'){r.paragraph=true;break;}
            }
            Arrays.fill(lineOf,r.first,r.last+1,i);
        }
        vertical=rows.clone();
        Arrays.sort(vertical,(a,b)->Float.compare(a.top,b.top));
        bottomOfPrefix=new float[vertical.length];
        float edge=0;
        for(int i=0;i<vertical.length;i++){
            edge=Math.max(edge,vertical[i].bottom);
            bottomOfPrefix[i]=edge;
        }
        // ICU on Android provides dictionary word breaks. Build the index off the UI thread.
        hanBreaks=wordBoundaries();
    }
    // All rows and column decisions use upright reading coordinates. Documents, touch
    // input and saved highlights stay in the displayed page's width-normalized system.
    private static float unit(float v){return Math.max(0,Math.min(1,v));}
    private static Box clipped(float l,float t,float r,float b){
        return new Box(unit(l),Math.max(0,t),unit(r),Math.max(0,b));
    }
    private Box upright(Box b){
        switch(turn){
            case 90:return clipped(b.top/aspect,(1-b.right)/aspect,b.bottom/aspect,(1-b.left)/aspect);
            case 180:return clipped(1-b.right,aspect-b.bottom,1-b.left,aspect-b.top);
            case 270:return clipped(1-b.bottom/aspect,b.left/aspect,1-b.top/aspect,b.right/aspect);
            default:return b;
        }
    }
    private Box displayed(Row r){
        switch(turn){
            case 90:return clipped(1-r.bottom*aspect,r.left*aspect,1-r.top*aspect,r.right*aspect);
            case 180:return clipped(1-r.right,aspect-r.bottom,1-r.left,aspect-r.top);
            case 270:return clipped(r.top*aspect,(1-r.right)*aspect,r.bottom*aspect,(1-r.left)*aspect);
            default:return clipped(r.left,r.top,r.right,r.bottom);
        }
    }
    private ArrayList<Row> split(PageText source,boolean narrow){
        ArrayList<Row> lines=new ArrayList<>();
        Row active=null;
        for(int i=0;i<source.tokens.size();i++){
            Box box=upright(source.tokens.get(i).box);
            if(active==null||!active.contains(box,narrow)){active=new Row(i,box);lines.add(active);}
            else active.add(i,box);
        }
        return lines;
    }
    /** Only reorder sustained, paired columns with a clear gutter. Leave single lines and headings in place. */
    private static PageText columnOrder(PageText text,ArrayList<Row> lines){
        if(lines.size()<6)return text;
        ArrayList<Row> order=new ArrayList<>();
        boolean changed=false;
        for(int i=0;i<lines.size();){
            int j=i;float gutterLeft=0,gutterRight=1;
            while(j+1<lines.size()){
                Row a=lines.get(j),b=lines.get(j+1);
                if(Math.abs(a.center()-b.center())>Math.max(a.height(),b.height())*.65f
                        ||a.right>=b.left||a.right>.70f||b.left<.30f||a.last-a.first<3||b.last-b.first<3)break;
                if(j>i&&(a.center()<=lines.get(j-2).center()||a.top-lines.get(j-2).bottom>a.height()*2.6f))break;
                gutterLeft=Math.max(gutterLeft,a.right);gutterRight=Math.min(gutterRight,b.left);
                if(gutterRight-gutterLeft<.024f)break;
                j+=2;
            }
            if(j-i>=6){
                for(int k=i;k<j;k+=2)order.add(lines.get(k));
                for(int k=i+1;k<j;k+=2)order.add(lines.get(k));
                i=j;changed=true;
            }else order.add(lines.get(i++));
        }
        if(!changed)return text;
        ArrayList<Token> tokens=new ArrayList<>(text.tokens.size());
        StringBuilder raw=new StringBuilder();
        for(Row row:order){
            if(raw.length()>0)raw.append(' ');
            for(int i=row.first;i<=row.last;i++){
                Token tok=text.tokens.get(i);
                if(i>row.first&&tok.start>text.tokens.get(i-1).end)raw.append(' ');
                int start=raw.length();raw.append(tok.text);
                tokens.add(new Token(tok.text,tok.box,start,raw.length()));
            }
        }
        return new PageText(text.page,raw.toString(),tokens);
    }
    private int[] wordBoundaries(){
        boolean hasHan=false;
        for(int i=0;i<size();i++)if(PdfTextFlow.cjk(cp(i))){hasHan=true;break;}
        if(!hasHan)return null;
        BreakIterator it=BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE);
        it.setText(page.text);
        int[] boundaries=new int[page.text.length()+1];
        int n=0;
        for(int p=it.first();p!=BreakIterator.DONE;p=it.next())boundaries[n++]=p;
        return Arrays.copyOf(boundaries,n);
    }

    int size(){return page.tokens.size();}
    int last(){return size()-1;}
    Box box(int index){return page.tokens.get(index).box;}
    int cp(int index){return page.tokens.get(index).text.codePointAt(0);}
    boolean rtl(int index){
        Row r=rows[lineOf[index]];
        return r.first!=r.last&&upright(box(r.first)).left>upright(box(r.last)).left;
    }
    private static float gap(float v,float low,float high){return Math.max(0,Math.max(low-v,v-high));}
    /** A tap must be close to ink. During a drag whitespace snaps to the nearer end of the current line. */
    int hit(float x,float y,float tolerance,boolean drag){
        if(Float.isNaN(x)||Float.isNaN(y)||Float.isInfinite(x)||Float.isInfinite(y)||size()==0)return -1;
        if(turn!=0){
            float x0=x;
            if(turn==180){x=1-x;y=aspect-y;}
            else{
                x=turn==90?y/aspect:1-y/aspect;
                y=turn==90?(1-x0)/aspect:x0/aspect;tolerance/=aspect;
            }
        }
        int lo=0,hi=vertical.length;
        while(lo<hi){int mid=(lo+hi)>>>1;if(vertical[mid].top<=y)lo=mid+1;else hi=mid;}
        int best=-1;
        float bestScore=Float.POSITIVE_INFINITY,bestY=Float.POSITIVE_INFINITY;
        for(int direction=-1;direction<=1;direction+=2){
            for(int r=direction<0?lo-1:lo;r>=0&&r<vertical.length;r+=direction){
                Row row=vertical[r];
                float bound=direction<0?y-bottomOfPrefix[r]:row.top-y;
                if(bound>(drag?bestY+.0002f:tolerance))break;
                float dy=gap(y,row.top,row.bottom);
                if(drag&&dy>bestY+.0002f)continue;
                float dx=gap(x,row.left,row.right);
                if(!drag&&(dy>tolerance||dx>tolerance))continue;
                float score=dx*dx+dy*dy*1.6f+.04f*(y-row.center())*(y-row.center());
                boolean closer=drag?(dy<bestY-.0002f||Math.abs(dy-bestY)<=.0002f&&score<bestScore)
                        :score<bestScore;
                if(closer){bestScore=score;bestY=dy;best=r;}
            }
        }
        if(best<0)return -1;
        Row row=vertical[best];
        best=-1;bestScore=Float.POSITIVE_INFINITY;
        for(int i=row.first;i<=row.last;i++){
            Box b=upright(box(i));
            float dx=gap(x,b.left,b.right),dy=gap(y,b.top,b.bottom);
            if(!drag&&(dx>tolerance||dy>tolerance))continue;
            float center=(b.left+b.right)*.5f-x;
            float score=dx*dx+dy*dy+.02f*center*center;
            if(score<bestScore){best=i;bestScore=score;}
        }
        return best;
    }

    float coverage(float left,float top,float right,float bottom){
        if(turn!=0){
            if(right<=0||bottom<=0||left>=1||top>=aspect)return 0;
            Box b=upright(clipped(left,top,right,bottom));
            left=b.left;top=b.top;right=b.right;bottom=b.bottom;
        }
        float result=0;
        for(Row row:vertical){
            if(row.top>=bottom)break;
            if(row.bottom<=top)continue;
            float w=Math.min(right,row.right)-Math.max(left,row.left);
            if(w>0)result+=w*(Math.min(bottom,row.bottom)-Math.max(top,row.top));
        }
        return turn%180==0?result:result*aspect*aspect;
    }
    private boolean newBlock(int i){
        return i>0&&lineOf[i]!=lineOf[i-1]&&rows[lineOf[i]].paragraph;
    }
    private boolean lineHyphen(int i){
        return !typed&&i>1&&lineOf[i]!=lineOf[i-1]&&!newBlock(i)&&cp(i-1)=='-'
                &&Character.isLetter(cp(i-2))&&!PdfTextFlow.cjk(cp(i-2))&&Character.isLowerCase(cp(i));
    }
    private boolean adjacent(int i){
        return i>0&&i<size()&&!newBlock(i)
                &&(page.tokens.get(i).start==page.tokens.get(i-1).end||lineHyphen(i));
    }
    private boolean basicWord(int i){
        int c=cp(i);
        return (Character.isLetterOrDigit(c)||c=='_')&&!PdfTextFlow.cjk(c);
    }
    private boolean wordChar(int i){
        if(basicWord(i))return true;
        if(i==0||i==last()||!adjacent(i)||!adjacent(i+1)||!basicWord(i-1)||!basicWord(i+1))return false;
        int c=cp(i);
        if(c=='.'||c==',')return Character.isDigit(cp(i-1))&&Character.isDigit(cp(i+1));
        return c=='\''||c==0x2019||c=='-'||c==0x2010||c==0x2011;
    }
    private int[] word(int i){
        int a=i,b=i;
        if(PdfTextFlow.cjk(cp(i))&&hanBreaks!=null){
            int p=Arrays.binarySearch(hanBreaks,page.tokens.get(i).start);
            if(p<0)p=-p-2;
            if(p>=0&&p+1<hanBreaks.length&&hanBreaks[p+1]-hanBreaks[p]<=12){
                while(a>0&&adjacent(a)&&PdfTextFlow.cjk(cp(a-1))
                        &&page.tokens.get(a-1).start>=hanBreaks[p])a--;
                while(b<last()&&adjacent(b+1)&&PdfTextFlow.cjk(cp(b+1))
                        &&page.tokens.get(b+1).end<=hanBreaks[p+1])b++;
                if(b-a>5){a=b=i;}
            }
        }else if(wordChar(i)){
            while(a>0&&adjacent(a)&&wordChar(a-1))a--;
            while(b<last()&&adjacent(b+1)&&wordChar(b+1))b++;
        }
        return new int[]{a,b};
    }
    private boolean terminator(int i){
        int c=cp(i);
        if(c!='.')return "!?。！？…".indexOf(c)>=0;
        if(i>0&&i<last()&&adjacent(i)&&adjacent(i+1)&&basicWord(i-1)&&basicWord(i+1))return false;
        if(i>0&&i<last()&&Character.isLetter(cp(i-1))){
            int start=page.tokens.get(i).start;
            int p=start;
            while(p>0&&start-p<=5&&Character.isLetter(page.text.charAt(p-1)))p--;
            String before=page.text.substring(p,start).toLowerCase(Locale.ROOT);
            if((" dr mr mrs ms prof fig vs e g i etc jr sr ").contains(" "+before+" "))return false;
            if(before.length()==1&&Character.isUpperCase(cp(i-1))&&Character.isUpperCase(cp(i+1)))return false;
        }
        return true;
    }
    private boolean sentenceTail(int i){return "”’」』》】\"')）".indexOf(cp(i))>=0||terminator(i);}
    private boolean sentenceBreak(int i){
        if(i<=0||newBlock(i))return true;
        if(sentenceTail(i)&&adjacent(i))return false;
        int j=i-1;
        while(j>=0&&!terminator(j)&&sentenceTail(j)&&adjacent(j))j--;
        return j>=0&&terminator(j);
    }

    /** Both ends are inclusive grapheme indices, never UTF-16 offsets. */
    int[] expand(int first,int end,Unit unit){
        if(first<0||first>end||end>=size())throw new IllegalArgumentException("Invalid selection");
        switch(unit){
            case PAGE:return new int[]{0,last()};
            case PARAGRAPH:
                while(first>0&&!newBlock(first))first--;
                while(end<last()&&!newBlock(end+1))end++;
                break;
            case SENTENCE:
                while(first>0&&!sentenceBreak(first))first--;
                while(end<last()&&!sentenceBreak(end+1))end++;
                break;
            case WORD:
                int[] a=word(first);
                if(first==end)return a;
                return new int[]{a[0],word(end)[1]};
        }
        return new int[]{first,end};
    }
    int rowStart(int i){return rows[lineOf[i]].first;}
    int rowEnd(int i){return rows[lineOf[i]].last;}

    String text(int first,int end){
        if(typed)return page.text.substring(page.tokens.get(first).start,page.tokens.get(end).end);
        StringBuilder out=new StringBuilder();
        for(int i=first;i<=end;i++){
            Token t=page.tokens.get(i);
            if(i>first){
                int a=cp(i-1),b=cp(i);
                if(newBlock(i))out.append('\n');
                else if(i-first>1&&lineHyphen(i))out.setLength(out.length()-1);
                else if(t.start>page.tokens.get(i-1).end&&PdfTextFlow.needsSpace(a,b))out.append(' ');
            }
            out.append(t.text);
        }
        return out.toString();
    }

    /** Match only the saved words at their original location. Do not mark an unrelated
     * occurrence when a document has changed or the OCR layer is no longer available. */
    List<Box> excerpt(String quote,float x,float y){
        if(quote==null||quote.isEmpty()||typed||size()==0)return Collections.emptyList();
        int near=hit(x+.0002f,y+.0002f,.008f,false);
        if(near<0)return Collections.emptyList();
        for(int shift=0;shift<=4;shift++){
            int from=near+(shift%2==1?-(shift+1)/2:shift/2);
            if(from<0||from>last()||!quote.startsWith(page.tokens.get(from).text))continue;
            int low=from,high=Math.min(last(),from+quote.length()*2+1);
            while(low<high){
                int middle=(low+high)>>>1;
                if(text(from,middle).length()<quote.length())low=middle+1;
                else high=middle;
            }
            // A cross-page quote contains a newline between the two page fragments.
            for(int to=low;to<=Math.min(low+1,last());to++){
                String part=text(from,to);
                if(!quote.equals(part)&&!(to==last()&&quote.startsWith(part+"\n")))continue;
                List<Box> found=boxes(from,to);
                Box first=found.get(0);
                if(Math.abs(x-first.left)<=.008f&&Math.abs(y-first.top)<=.008f)return found;
            }
        }
        return Collections.emptyList();
    }

    /** Row-sized rectangles make repainting an unchanged range independent of glyph count. */
    List<Box> boxes(int first,int end){
        List<Box> result=new ArrayList<>();
        for(int i=first;i<=end;){
            Row row=rows[lineOf[i]];
            int stop=Math.min(row.last,end);
            if(i==row.first&&stop==row.last){
                result.add(displayed(row));
            }else{
                Box start=box(i);
                float left=start.left,right=start.right,top=start.top,bottom=start.bottom;
                for(int j=i+1;j<=stop;j++){
                    Box b=box(j);
                    left=Math.min(left,b.left);right=Math.max(right,b.right);
                    top=Math.min(top,b.top);bottom=Math.max(bottom,b.bottom);
                }
                result.add(new Box(left,top,right,bottom));
            }
            i=stop+1;
        }
        return result;
    }
}
