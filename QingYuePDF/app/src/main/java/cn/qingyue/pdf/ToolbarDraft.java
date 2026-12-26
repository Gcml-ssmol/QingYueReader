package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import cn.qingyue.pdf.NotePenPresets.Preset;

/** A local transaction. Neither a drag preview nor Cancel writes to the shared toolbar. */
final class ToolbarDraft {
    final String opened, openedBox;
    final ArrayList<String> pinned;
    final ArrayList<Preset> pens;
    private final LinkedHashSet<String> available = new LinkedHashSet<>();
    private String base;

    ToolbarDraft(String order, String box, Collection<String> tools) {
        opened = base = order;
        openedBox = box;
        pens = NotePenPresets.read(box);
        for (String key : tools) if (!key.startsWith("favorite.")) available.add(key);
        for (Preset pen : pens) available.add(id(pen));
        pinned = ToolbarOrder.read(order, available);
    }

    // Preserve the v1.20 stable key. Changing an item's position must never change its ink.
    static String id(Preset p) {
        return "favorite." + p.tool + "." + Integer.toHexString(p.color) + "." + Float.floatToIntBits(p.width);
    }
    static boolean favorite(String id) { return id.startsWith("favorite."); }
    int penIndex(String key) {
        for (int i=0; i<pens.size(); i++) if (id(pens.get(i)).equals(key)) return i;
        return -1;
    }
    Preset pen(String key) {
        int index=penIndex(key);
        return index<0?null:pens.get(index);
    }
    boolean add(Preset pen) {
        if (!NotePenPresets.valid(pen) || pens.size()>=NotePenPresets.LIMIT || NotePenPresets.contains(pens,pen)) return false;
        pens.add(pen);
        available.add(id(pen));
        return true;
    }
    boolean removePen(String key) {
        int index=penIndex(key);
        if (index<0) return false;
        pens.remove(index);
        available.remove(key);
        pinned.remove(key);
        return true;
    }
    boolean movePen(String key,int to) {
        int from=penIndex(key);
        if (from<0 || from==to || to<0 || to>=pens.size()) return false;
        pens.add(to,pens.remove(from));
        return true;
    }
    boolean place(String key,int to) {
        if (!available.contains(key) || to<0) return false;
        int from=pinned.indexOf(key);
        to=Math.min(to, pinned.size()-(from<0?0:1));
        if (from==to) return false;
        if (from>=0) pinned.remove(from);
        pinned.add(to,key);
        return true;
    }
    void reset(boolean full) {
        base=full?ToolbarOrder.FULL:ToolbarOrder.DEFAULT;
        pinned.clear();
        pinned.addAll(ToolbarOrder.read(base,available));
    }
    String order() {
        return ToolbarOrder.merge(base,pinned,available);
    }
    String box() {
        String data=NotePenPresets.write(pens);
        return data.equals(NotePenPresets.write(NotePenPresets.read(openedBox)))?openedBox:data;
    }
    boolean matches(String order,String box) {
        return opened.equals(order) && java.util.Objects.equals(openedBox,box);
    }

    /** Slot of a stationary icon while the lifted icon goes from 'from' to 'to'.
     * -1 means an external insertion/removal. No list is mutated until release. */
    static int previewSlot(int current,int from,int to) {
        if (current==from) return to;
        int compact=current-(from>=0 && current>from?1:0);
        return compact+(to>=0 && compact>=to?1:0);
    }
}
