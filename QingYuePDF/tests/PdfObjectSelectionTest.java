package cn.qingyue.pdf;

import java.util.*;
import cn.qingyue.pdf.ReaderDocument.*;
import cn.qingyue.pdf.PdfObjectSelection.Op;

public final class PdfObjectSelectionTest {
    static int checks;
    private static void check(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    private static void close(float a,float b){check(Math.abs(a-b)<.00001,"distance "+a+" != "+b);}
    private static List<InkPage.Stroke> ink(){
        return Arrays.asList(new InkPage.Stroke(0x77aabbcc,.01f,new float[]{.08f,.11f,.68f,.5f},0,new float[]{.2f,1.1f}),
            InkPage.shape(InkPage.KIND_RECTANGLE,0xff123456,.004f,.15f,.26f,.46f,.67f),
            new InkPage.Stroke(0xff334455,.007f,new float[]{.96f,.98f}));
    }
    public static void main(String[] args){
        ReaderDocument doc=new ReaderDocument();
        TextBox box=doc.addTextBox(0,"题目一",0xff234567,.3f,.41f,.025f);
        Photo photo=new Photo(UUID.randomUUID()+".png",0,new Box(.45f,.4f,.63f,.47f));
        doc.replacePhotos(Arrays.asList(photo));
        PdfOverlayHistory layers=new PdfOverlayHistory();
        layers.bind(doc);layers.setWriter((images,texts)->{doc.replacePhotos(images);doc.replaceTextBoxes(texts);return true;});
        InkPage page=new InkPage(ink());
        PdfObjectSelection group=new PdfObjectSelection(0,1.33f,page.strokes(),layers.page(0),layers.text(0));
        group.select(page,new float[]{.02f,0,.81f,.83f},false,NoteEditorOps.ALL);
        check(group.count()==4&&group.ink.cardinality()==2,"rectangle selects handwriting, vector, image and text");
        PdfObjectSelection image=new PdfObjectSelection(0,1.33f,page.strokes(),layers.page(0),layers.text(0));
        image.select(page,new float[]{.25f,.24f,.71f,.2f,.64f,.52f,.22f,.55f},true,NoteEditorOps.IMAGE);
        check(image.count()==1&&image.photos.get(0),"filter only photos");
        check(!group.canRotate(),"mixed objects do not silently rotate");
        PdfObjectSelection aligned=group.changed(Op.ALIGN,0,0,0);
        close(aligned.strokes.get(1).left,.08f);close(aligned.images.get(0).bounds.left,.08f);close(aligned.texts.get(0).x,.08f);
        PdfObjectSelection moved=group.changed(Op.MOVE,-50,80,0);
        close(moved.strokes.get(0).left,0);close(moved.strokes.get(1).bottom,1.33f);
        close(moved.images.get(0).bounds.left,.37f);close(moved.texts.get(0).x,.22f);
        close(moved.strokes.get(0).right-moved.strokes.get(0).left,.60f);
        check(moved.strokes.get(2)==page.strokes().get(2),"outside ink untouched");
        PdfObjectSelection recolored=group.changed(Op.COLOR,0,0,0xff998877);
        check(recolored.images.get(0)==photo&&recolored.strokes.get(0).color==0x77998877&&recolored.texts.get(0).color==0xff998877,"alpha and image preserved");
        PdfObjectSelection front=group.changed(Op.FRONT,0,0,0);
        check(front.strokes.get(0)==page.strokes().get(2)&&front.ink.get(2),"z order");
        PdfObjectSelection scaled=group.changed(Op.SCALE,.8f,0,0);
        close(scaled.texts.get(0).size,.02f);close(scaled.images.get(0).bounds.right-scaled.images.get(0).bounds.left,.144f);
        PdfObjectSelection spin=new PdfObjectSelection(0,1.33f,page.strokes(),layers.page(0),layers.text(0));
        spin.select(page,new float[]{0,0,.8f,.8f},false,NoteEditorOps.GRAPHICS);
        check(spin.count()==1&&spin.canRotate(),"graphics only");
        InkPage.Stroke rotated=spin.changed(Op.ROTATE_RIGHT,0,0,0).strokes.get(1);
        close(rotated.right-rotated.left,.41f);close(rotated.bottom-rotated.top,.31f);
        List<NoteDocument.Item> clipboard=PdfClipboard.copy(group);
        check(clipboard.size()==4&&clipboard.get(2).style==NoteDocument.STYLE_MARKER,"clipboard kinds");
        PdfObjectSelection blank=new PdfObjectSelection(2,.75f,Collections.emptyList(),Collections.emptyList(),Collections.emptyList());
        PdfObjectSelection pasted=PdfClipboard.paste(blank,clipboard,new Box(0,0,1,.75f));
        check(pasted.count()==4&&pasted.images.get(0).page==2&&pasted.texts.get(0).text.equals(box.text),"paste across pages");
        check(pasted.strokes.get(0).hasPressure()&&pasted.strokes.get(1).kind==InkPage.KIND_RECTANGLE,"pressure and vector retained");
        check(pasted.l>=0&&pasted.r<=1&&pasted.t>=0&&pasted.b<=.75f,"bounds");
        String original="中文自动折行📚不应增加换行符号\n后续文字";
        NoteDocument.Item narrow=new NoteDocument.Item(605,NoteDocument.TEXT,0xff202020,20,
                new double[]{10,10,80,220},"",original);
        PdfObjectSelection copied=PdfClipboard.paste(blank,Collections.singletonList(narrow),new Box(0,0,1,.75f));
        check(copied.texts.get(0).text.equals(original),"do not commit soft wraps as newlines");
        check(PdfClipboard.copy(copied).get(0).text.equals(original),"multilingual text survives a clipboard round trip");
        PdfObjectSelection removed=group.changed(Op.DELETE,0,0,0);
        check(layers.edit(0,removed.images,removed.texts,page,removed.strokes)&&!group.current(page,layers),"revision checked");
        check(page.strokes().size()==1&&doc.photos().isEmpty()&&doc.textBoxes().isEmpty(),"mixed delete");
        check(layers.replay(0,false,page)&&doc.photos().size()==1&&doc.textBoxes().size()==1&&page.strokes().size()==3,"single undo for every object");
        System.out.println("PDF editing passed "+checks+" checks for mixed layers, bounds, history and clipboard.");
    }
}
