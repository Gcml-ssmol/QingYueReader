package cn.qingyue.pdf;

import java.util.*;
import cn.qingyue.pdf.ReaderDocument.Box;
import cn.qingyue.pdf.PdfSelectionLayout.Unit;

/** Device-independent selection geometry, text and endpoint regression cases. */
public final class PdfSelectionSmoke {
    private static int checks;
    private static void eq(Object expected,Object actual){
        if(!Objects.equals(expected,actual))throw new AssertionError("Expected ["+expected+"] got ["+actual+"]");
        checks++;
    }
    private static final class Page {
        StringBuilder raw=new StringBuilder();
        ArrayList<Box> boxes=new ArrayList<>();
        Page line(String text,float x,float y){
            if(raw.length()>0){raw.append('\n');boxes.add(null);}
            for(int i=0;i<text.length();i++){
                raw.append(text.charAt(i));boxes.add(new Box(x,y,x+.011f,y+.020f));x+=.012f;
            }
            return this;
        }
        PdfSelectionLayout get(int page){
            return new PdfSelectionLayout(PdfTextFlow.fromLayer(page,raw.toString(),boxes),false);
        }
    }
    static String expand(PdfSelectionLayout p,int i,Unit unit){
        int[] r=p.expand(i,i,unit);
        return p.text(r[0],r[1]);
    }
    public static void main(String[] args){
        PdfSelectionLayout p=new Page().line("Dr. Lane’s test is 3.14. Next!",.1f,.1f)
                .line("More words.",.1f,.13f).line("New block.",.1f,.21f).get(0);
        eq("Lane’s",expand(p,5,Unit.WORD));
        eq("3.14",expand(p,15,Unit.WORD));
        eq("Dr. Lane’s test is 3.14.",expand(p,8,Unit.SENTENCE));
        eq("Next!",expand(p,20,Unit.SENTENCE));
        eq("Dr. Lane’s test is 3.14. Next! More words.",expand(p,5,Unit.PARAGRAPH));
        eq("Dr. Lane’s test is 3.14. Next! More words.\nNew block.",expand(p,5,Unit.PAGE));
        eq(-1,p.hit(.98f,.11f,.008f,false));
        eq(-1,p.hit(.15f,.84f,.008f,false));
        eq(-1,p.hit(Float.NaN,.1f,0,true));
        eq(0,p.hit(.098f,.113f,.008f,false));
        eq(p.rowEnd(0),p.hit(.98f,.123f,.008f,true));
        eq(3,p.boxes(0,p.last()).size());
        eq(1,p.boxes(1,2).size());
        Box lane=p.box(3);
        eq(1,p.excerpt("Lane’s",lane.left,lane.top).size());
        eq(0,p.excerpt("Lane’s",.85f,.09f).size());
        eq(0,p.excerpt("Lane",p.box(12).left,p.box(12).top).size());
        eq(3,p.excerpt(p.text(3,p.last())+"\nNext page",lane.left,lane.top).size());
        PdfSelectionLayout cn=new Page().line("他说：“晴阅！”.",.05f,.1f).line("第二句。下一句？",.05f,.13f).get(1);
        eq("第二句。",expand(cn,10,Unit.SENTENCE));
        eq("下一句？",expand(cn,cn.last(),Unit.SENTENCE));
        eq("中文，全角！x²¼",expand(new Page().line("中文 ， 全角！x²¼",.08f,.10f).get(1),0,Unit.PAGE));
        eq("office é 👩‍💻 🇨🇳",expand(new Page().line("oﬃce e\u0301 👩‍💻 🇨🇳",.08f,.1f).get(2),0,Unit.PAGE));
        eq(2,new Page().line("👩‍💻🇨🇳",.1f,.05f).get(3).size());
        eq("cooperate",expand(new Page().line("co\u00ad",.08f,.10f).line("operate",.08f,.13f).get(1),0,Unit.PAGE));
        eq("information",expand(new Page().line("infor-",.08f,.10f).line("mation",.08f,.13f).get(1),0,Unit.PAGE));
        PdfSelectionLayout wrap=new Page().line("infor-",.08f,.10f).line("mation",.08f,.13f).get(1);
        eq("information",expand(wrap,0,Unit.WORD));
        eq(2,wrap.excerpt("information",wrap.box(0).left,wrap.box(0).top).size());
        eq("information",expand(wrap,wrap.last(),Unit.WORD));
        eq("mation",expand(new Page().line("infor-",.08f,.10f).line("mation",.08f,.35f).get(1),8,Unit.WORD));
        Box ligature=new Box(.1f,.1f,.15f,.13f);
        PdfSelectionLayout fi=new PdfSelectionLayout(PdfTextFlow.fromLayer(0,"fi",Arrays.asList(ligature,ligature)),false);
        eq(1,fi.size());
        eq("fi",fi.text(0,0));
        eq("co-operate",expand(new Page().line("co-operate",.08f,.10f).get(2),0,Unit.WORD));
        Page columns=new Page();
        for(int i=0;i<3;i++)columns.line("left"+i,.1f,.1f+i*.03f).line("right"+i,.6f,.1f+i*.03f);
        PdfSelectionLayout pairs=columns.get(3);
        eq("left0 left1 left2\nright0 right1 right2",pairs.text(0,pairs.last()));
        eq("left0 left1 left2",expand(pairs,pairs.hit(.11f,.14f,.001f,false),Unit.PARAGRAPH));
        eq("right1",expand(pairs,pairs.hit(.61f,.14f,.001f,false),Unit.WORD));
        eq(-1,pairs.hit(.48f,.1f,.01f,false));
        eq(6,pairs.boxes(0,pairs.last()).size());
        Page narrow=new Page();
        for(int i=0;i<4;i++){
            narrow.line("This is textbook line "+i,.20f,.10f+.03f*i);
            narrow.line("Other side "+i,.51f,.10f+.03f*i);
        }
        PdfSelectionLayout tight=narrow.get(5);
        eq("This is textbook line 0 This is textbook line 1 This is textbook line 2 This is textbook line 3",
                expand(tight,0,Unit.PARAGRAPH));
        eq(8,tight.boxes(0,tight.last()).size());
        PdfSelectionLayout wideSpace=new Page().line("wide",.40f,.1f).line("gap",.483f,.1f).get(6);
        eq("wide gap",wideSpace.text(0,wideSpace.last()));
        OcrHocr.Page scan=new OcrHocr.Page(1000,1400,Arrays.asList(
                new OcrHocr.Word("Hello",80,90,152,110),new OcrHocr.Word("中文",160,90,200,110)));
        PdfSelectionLayout image=new PdfSelectionLayout(PdfTextFlow.fromScan(2,scan),true);
        eq("Hello 中文",image.text(0,image.last()));
        eq(6,image.hit(.194f,.102f,0,false));
        eq("Hello",expand(image,2,Unit.WORD));
        PdfSelectionRange range=new PdfSelectionRange(p,3,8);
        range.beginHandle(true);range.drag(0,11);
        eq(false,range.reversed());
        eq(p.text(8,11),range.text());
        range.cancelDrag();eq("Lane’s",range.text());
        range.beginHandle(false);range.add(cn);range.drag(1,1);
        eq(p.text(3,p.last())+"\n他说",range.text());
        eq(2,range.snapshot().size());
        eq(3,range.boxes(0).size());eq(1,range.boxes(1).size());
        range.drag(0,0);eq(true,range.reversed());eq(1,range.snapshot().size());
        range.cancelDrag();range.beginWord();range.drag(0,6);eq("Lane’s",range.text());
        range.expand(Unit.SENTENCE);eq("Dr. Lane’s test is 3.14.",range.text());
        range.expand(Unit.PAGE);eq(p.text(0,p.last()),range.text());
        eq(0,new Page().get(0).size());
        PdfSelectionRange many=new PdfSelectionRange(p,0,2);
        for(int i=1;i<8;i++)eq(true,many.add(new Page().line("Line",.12f,.15f).get(i)));
        eq(false,many.add(new Page().line("Limit",.12f,.15f).get(8)));
        many.beginWord();many.drag(7,3);eq(8,many.snapshot().size());
        System.out.println("PASS selection text, geometry, scan, direction, columns, pages ("+checks+" checks)");
    }
}
