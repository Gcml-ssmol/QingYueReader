package cn.qingyue.pdf;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import cn.qingyue.pdf.ReaderDocument.Box;
import cn.qingyue.pdf.PdfTextSearch.PageText;
import cn.qingyue.pdf.PdfTextSearch.Token;

/** Reading text is independent from the case folding and punctuation folding used for search. */
final class PdfTextFlow {
    private PdfTextFlow(){}

    static PageText fromLayer(int page,String raw,List<Box> boxes){
        StringBuilder text=new StringBuilder();
        ArrayList<Token> tokens=new ArrayList<>();
        boolean space=false,soft=false;
        int previous=-1;
        for(int offset=0;raw!=null&&offset<raw.length();){
            int start=offset,cp=raw.codePointAt(start);
            offset+=Character.charCount(cp);
            if(cp==0xad){soft=true;continue;}
            if(cp==0x200b||cp==0xfeff||cp==0x2060||cp==0xfffd)continue;
            if(Character.isWhitespace(cp)||Character.isSpaceChar(cp)){
                space=true;
                continue;
            }
            if(Character.isISOControl(cp)||Character.getType(cp)==Character.FORMAT)continue;
            offset=clusterEnd(raw,start);
            // Some PDF fonts map one physical ligature to multiple Unicode letters.
            // Don't leave two indistinguishable drag stops at exactly the same point.
            if(boxes!=null&&start<boxes.size()&&boxes.get(start)!=null&&Character.isLetter(cp)){
                while(offset<raw.length()&&offset<boxes.size()&&boxes.get(offset)==boxes.get(start)
                        &&Character.isLetter(raw.codePointAt(offset)))offset=clusterEnd(raw,offset);
            }
            Box box=rangeBox(boxes,start,offset);
            if(box==null||box.left>=box.right||box.top>=box.bottom)continue;
            // Normalize combining marks and common typographic ligatures, not e.g. Chinese punctuation or exponents.
            String part=raw.substring(start,offset);
            if(cp>=0xfb00&&cp<=0xfb06)part=Normalizer.normalize(part,Normalizer.Form.NFKC);
            else if(part.length()>1)part=Normalizer.normalize(part,Normalizer.Form.NFC);
            if(text.length()!=0&&space&&!soft&&needsSpace(previous,cp))text.append(' ');
            int a=text.length();text.append(part);
            tokens.add(new Token(part,box,a,text.length()));
            previous=part.codePointBefore(part.length());space=false;soft=false;
        }
        return new PageText(page,text.toString(),tokens);
    }

    /** Keep combining marks, variation selectors, flags and joined emoji under a single handle. */
    static int clusterEnd(String s,int start){
        int first=s.codePointAt(start),end=start+Character.charCount(first);
        if(flag(first)&&end<s.length()&&flag(s.codePointAt(end)))end+=2;
        while(end<s.length()){
            int cp=s.codePointAt(end),type=Character.getType(cp);
            if(type==Character.NON_SPACING_MARK||type==Character.COMBINING_SPACING_MARK||
                    type==Character.ENCLOSING_MARK||(cp>=0x1f3fb&&cp<=0x1f3ff)){
                end+=Character.charCount(cp);
            }else if(cp==0x200d&&end+1<s.length()&&!Character.isWhitespace(s.codePointAt(end+1))){
                end+=1+Character.charCount(s.codePointAt(end+1));
            }else break;
        }
        return end;
    }
    private static boolean flag(int cp){return cp>=0x1f1e6&&cp<=0x1f1ff;}
    static boolean cjk(int cp){
        return cp>=0x3400&&cp<=0x9fff||cp>=0xf900&&cp<=0xfaff||cp>=0x20000&&cp<=0x323af
                ||cp>=0x3040&&cp<=0x30ff||cp>=0xac00&&cp<=0xd7af;
    }
    static boolean needsSpace(int a,int b){
        if(a<0||b<0)return false;
        if(cjk(a)&&cjk(b))return false;
        if("，、。；：！？）》」』】〉….,;:!?)]}%".indexOf(b)>=0)return false;
        if("（《「『【〈([".indexOf(a)>=0)return false;
        if(cjk(b)&&"、，。！？；：…）》」』】〉“‘".indexOf(a)>=0)return false;
        return !cjk(a)||"（《「『【〈“‘".indexOf(b)<0;
    }
    private static Box rangeBox(List<Box> boxes,int start,int end){
        Box acc=null;
        for(int i=start;boxes!=null&&i<end&&i<boxes.size();i++){
            Box b=boxes.get(i);
            if(b==null||b==acc)continue;
            acc=acc==null?b:new Box(Math.min(acc.left,b.left),Math.min(acc.top,b.top),
                    Math.max(acc.right,b.right),Math.max(acc.bottom,b.bottom));
        }
        return acc;
    }

    /** hOCR supplies word rectangles, not per-character outlines. Work in displayed page-width units. */
    static PageText fromScan(int page,OcrHocr.Page scan){
        StringBuilder raw=new StringBuilder();
        ArrayList<Box> boxes=new ArrayList<>();
        OcrHocr.Word previous=null;
        for(OcrHocr.Word word:scan.words){
            if(raw.length()+word.text.length()+1>200000)throw new IllegalArgumentException("本页识别文字过多");
            if(previous!=null){
                boolean another=Math.abs((word.top+word.bottom)-(previous.top+previous.bottom))
                        >Math.max(word.bottom-word.top,previous.bottom-previous.top);
                if(another||word.left>previous.right+Math.max(1,(word.bottom-word.top)*.12f)){
                    raw.append(another?'\n':' ');boxes.add(null);
                }
            }
            float total=0;
            for(int i=0;i<word.text.length();i=clusterEnd(word.text,i))total+=advance(word.text.codePointAt(i));
            float prefix=0;
            for(int i=0;i<word.text.length();){
                int end=clusterEnd(word.text,i);
                float left=word.left+(word.right-word.left)*(prefix/total);
                prefix+=advance(word.text.codePointAt(i));
                float right=word.left+(word.right-word.left)*(prefix/total);
                Box b=new Box(left/scan.width,(float)word.top/scan.width,Math.min(1,right/scan.width),(float)word.bottom/scan.width);
                raw.append(word.text,i,end);while(boxes.size()<raw.length())boxes.add(b);
                i=end;
            }
            previous=word;
        }
        return fromLayer(page,raw.toString(),boxes);
    }
    private static float advance(int cp){
        if(cjk(cp)||cp>=0x3000||"MWmw".indexOf(cp)>=0)return 1;
        return "ilIjft.,'!:;|".indexOf(cp)>=0?.32f:.62f;
    }
}
