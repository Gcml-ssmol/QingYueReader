package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;

/** Stable names only. Fixed actions are not part of the editable list. */
final class ToolbarOrder {
    static final String DEFAULT = "pen,marker,eraser,lasso,hand,color,width";
    private ToolbarOrder() {}

    static ArrayList<String> read(String value, Collection<String> available) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String id : (value == null ? DEFAULT : value).split(",")) {
            if (available.contains(id)) out.add(id);
        }
        return new ArrayList<>(out);
    }

    static String encode(Collection<String> list) {
        StringBuilder out = new StringBuilder();
        for (String id : list) {
            if (out.length() > 0) out.append(',');
            out.append(id);
        }
        return out.toString();
    }

    static ArrayList<String> preserveStandalone(String previous,Collection<String> edited,boolean compact) {
        ArrayList<String> ids=new ArrayList<>(edited);
        if(compact) for(String id:previous.split(",")) {
            if(("read".equals(id)||"header".equals(id))&&!ids.contains(id))ids.add(id);
        }
        return ids;
    }
}
