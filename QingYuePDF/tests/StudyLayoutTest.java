package cn.qingyue.pdf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class StudyLayoutTest {
    private static int checks;
    private static void require(boolean value) { checks++; if(!value)throw new AssertionError("check "+checks); }
    public static void main(String[] args) {
        List<String> available=Arrays.asList("pen","pencil","marker","eraser","hand","lasso","color","width","text");
        require(ToolbarOrder.encode(ToolbarOrder.read(null,available)).equals("pen,marker,eraser,lasso,hand,color,width"));
        require(ToolbarOrder.read("text,marker,pen,text,old,undo,more",available).equals(Arrays.asList("text","marker","pen")));
        require(ToolbarOrder.read("",available).isEmpty());
        require(ToolbarOrder.read(null,Collections.singleton("pen")).equals(Collections.singletonList("pen")));
        require(ToolbarOrder.migrate(null,null).equals(ToolbarOrder.DEFAULT));
        require(ToolbarOrder.migrate("",null).isEmpty());
        require(ToolbarOrder.migrate("text,pen","marker,eraserActions").equals("text,pen,eraserActions"));
        require(ToolbarOrder.migrate(null,"marker,pen").equals("marker,pen,image"));
        List<String> note=Arrays.asList("pen","image","marker","hand","header","read","text");
        List<String> compact=Arrays.asList("pen","image","marker","hand","text");
        List<String> pdf=Arrays.asList("pen","marker","hand","text","eraserActions");
        require(ToolbarOrder.read(null,note).equals(Arrays.asList("pen","marker","image","hand")));
        String fromNote=ToolbarOrder.merge("header,pen,image,marker,read",Arrays.asList("marker","image","pen"),compact);
        require(fromNote.equals("header,marker,image,pen,read"));
        String fromPdf=ToolbarOrder.merge(fromNote,Arrays.asList("pen","hand","eraserActions"),pdf);
        require(fromPdf.equals("header,pen,image,hand,read,eraserActions"));
        require(ToolbarOrder.read(fromPdf,note).equals(Arrays.asList("header","pen","image","hand","read")));
        require(ToolbarOrder.read(fromPdf,pdf).equals(Arrays.asList("pen","hand","eraserActions")));
        require(ToolbarOrder.merge(fromPdf,Collections.emptyList(),note).equals("eraserActions"));
        require(ToolbarOrder.merge("pen,old,favorite.obsolete,pen",Arrays.asList("hand","hand","marker"),note).equals("hand,marker"));
        require(ToolbarOrder.merge(ToolbarOrder.DEFAULT,ToolbarOrder.read(null,pdf),pdf).equals(ToolbarOrder.DEFAULT));
        require(!StudyLayout.dual(839,840,true));
        require(StudyLayout.dual(840,840,true));
        require(!StudyLayout.dual(1440,840,false));
        require(StudyLayout.left(840,24,360,Float.NaN)==408);
        for(float density:new float[]{1,1.25f,1.5f,2,2.625f,3.5f}){
            int gap=Math.round(24*density),min=Math.round(360*density);
            for(int w=Math.round(840*density);w<Math.round(1800*density);w+=13){
                for(float ratio:new float[]{-4,0,.21f,.5f,.61f,1,Float.POSITIVE_INFINITY}){
                    int left=StudyLayout.left(w,gap,min,ratio);
                    require(left>=min&&w-gap-left>=min);
                    if(ratio==.5f)require(Math.abs(w-gap-left*2)<=1);
                }
            }
        }
        System.out.println("PASS StudyLayoutTest "+checks+" toolbar order, responsive breakpoint, split constraints");
    }
}
