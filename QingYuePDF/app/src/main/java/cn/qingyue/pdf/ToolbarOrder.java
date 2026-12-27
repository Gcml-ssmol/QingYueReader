package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;

/** One order for every editor. The fixed buttons never participate in a draft. */
final class ToolbarOrder {
    static final String DEFAULT = "pen,marker,image,eraser,lasso,hand,color,width";
    static final String FULL = "pen,ballpoint,pencil,marker,eraser,eraserActions,hand,lasso,select,line,circle,rectangle,arrow,penbox,color,width,image,stylus,fit,search,lassoActions,trash,text,read,header";
    private ToolbarOrder() {}

    static ArrayList<String> read(String value, Collection<String> available) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String id : (value == null ? DEFAULT : value).split(",")) {
            if (!id.isEmpty() && available.contains(id)) out.add(id);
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

    /** Keep a deliberate empty layout. Prefer the user's note order if both legacy keys exist. */
    static String migrate(String notes, String pdf) {
        if (notes == null && pdf == null) return DEFAULT;
        LinkedHashSet<String> order = new LinkedHashSet<>(Arrays.asList((notes != null ? notes : pdf).split(",")));
        order.remove("");
        if (notes != null && pdf != null && Arrays.asList(pdf.split(",")).contains("eraserActions")) {
            order.add("eraserActions");
        }
        if (notes == null && pdf != null && !order.isEmpty()) order.add("image");
        return encode(order);
    }

    /** Replace only tools supported by this editor. Keep other modes' commands in their slots. */
    static String merge(String previous, Collection<String> edited, Collection<String> available) {
        ArrayList<String> chosen = read(encode(edited),available);
        LinkedHashSet<String> order = new LinkedHashSet<>();
        int next = 0;
        for (String id : new LinkedHashSet<>(Arrays.asList(previous.split(",")))) {
            if (available.contains(id)) {
                if (next < chosen.size()) order.add(chosen.get(next++));
            } else if (!id.isEmpty() && (","+FULL+",").contains(","+id+",")) {
                order.add(id);
            }
        }
        while (next < chosen.size()) order.add(chosen.get(next++));
        return encode(order);
    }
}
