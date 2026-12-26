package cn.qingyue.pdf;

import java.util.*;

public final class ToolbarDraftTest {
    private static void check(boolean value,String msg){if(!value)throw new AssertionError(msg);}
    public static void main(String[] args){
        List<String> available=Arrays.asList("pen","image","marker","eraser","lasso","hand","color","width","quick1","pageManager");
        ToolbarDraft draft=new ToolbarDraft("pen,image,read,eraser",null,available);
        check(draft.pinned.equals(Arrays.asList("pen","image","eraser")),"filter unavailable actions");
        String blue=ToolbarDraft.id(draft.pens.get(1));
        check(draft.movePen(blue,0)&&draft.penIndex(blue)==0,"drag within pen box");
        check(draft.place(blue,1)&&!draft.place(blue,1),"pin stable key");
        check(draft.place("quick1",0)&&draft.place(blue,3)&&draft.place(blue,2),"drag before/after");
        check(draft.order().contains("read")&&draft.order().contains(blue),"other editor's commands stay available");
        check(!draft.place("unavailable",0)&&!draft.place(blue,-1),"bad drop");
        check(draft.matches("pen,image,read,eraser",null)&&!draft.matches("pen,image",null),"stale layout");
        check(!draft.matches("pen,image,read,eraser",""),"stale pen list");
        ToolbarDraft cancel=new ToolbarDraft(draft.opened,draft.openedBox,available);
        check(cancel.penIndex(blue)==1&&!cancel.pinned.contains(blue),"cancel does not mutate opening snapshot");
        ToolbarDraft reopened=new ToolbarDraft(draft.order(),draft.box(),available);
        check(reopened.penIndex(blue)==0&&reopened.pinned.get(2).equals(blue),"round trip");
        check(reopened.removePen(blue)&&!reopened.order().contains(blue),"removing a pen also unpins it");
        check(!reopened.add(reopened.pens.get(0))&&!reopened.add(new NotePenPresets.Preset("pen",0,Float.NaN)),"reject invalid duplicates");
        reopened.reset(true);check(reopened.pinned.contains("pageManager"),"restore legacy tools");
        reopened.reset(false);check(reopened.order().equals(ToolbarOrder.DEFAULT),"restore defaults");
        ToolbarDraft empty=new ToolbarDraft("","",available);check(empty.order().isEmpty()&&empty.pens.isEmpty(),"empty is deliberate");
        int cases=0;
        for(int n=1;n<=32;n++)for(int from=-1;from<n;from++)for(int to=-1;to<(from<0?n+1:n);to++){
            List<Integer> want=new ArrayList<>();for(int i=0;i<n;i++)if(i!=from)want.add(i);
            if(to>=0)want.add(to,from);
            for(int i=0;i<n;i++)check(ToolbarDraft.previewSlot(i,from,to)==want.indexOf(i),"preview/drop mismatch");
            cases++;
        }
        System.out.println("Toolbar drag previews: "+cases+" arrangements, persistence, cancel, stale saves, reset and preset keys passed.");
    }
}
