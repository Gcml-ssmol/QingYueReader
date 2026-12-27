package cn.qingyue.pdf;

import java.util.*;
import java.lang.ref.WeakReference;

/**
 * Process-session ink history independent from PdfRenderer bitmaps and Activity instances.
 * Disk remains the source of truth; this bounded registry only preserves undo/redo state.
 */
final class InkHistoryRegistry {
    private static final int MAX_PAGES=80;
    private static final LinkedHashMap<String,InkPage> pages=new LinkedHashMap<String,InkPage>(32,.75f,true);
    // A window can still own an evicted history. Reuse it without retaining its ink in memory.
    private static final Map<String,WeakReference<InkPage>> evicted=new HashMap<>();
    private InkHistoryRegistry(){}
    static synchronized InkPage get(String key){
        InkPage page=pages.get(key);
        if(page==null){
            WeakReference<InkPage> reference=evicted.remove(key);
            if(reference!=null&&(page=reference.get())!=null)put(key,page);
        }
        return page;
    }
    static synchronized InkPage open(String key,List<InkPage.Stroke> loaded){
        InkPage page=get(key);
        if(page==null){page=new InkPage(loaded);put(key,page);}
        return page;
    }
    static synchronized void put(String key,InkPage page){evicted.remove(key);pages.put(key,page);trim();}
    static synchronized void removeDocument(String id){
        String prefix=id+"-";
        pages.keySet().removeIf(key->key.startsWith(prefix));
        evicted.keySet().removeIf(key->key.startsWith(prefix));
    }
    /** Drop only clean, history-free sessions. Open windows retain their own reference. */
    static synchronized void trimMemory(){
        evicted.values().removeIf(reference->reference.get()==null);
        Iterator<Map.Entry<String,InkPage>> it=pages.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<String,InkPage> entry=it.next();
            InkPage page=entry.getValue();
            if(page.canUndo()||page.canRedo())continue;
            evicted.put(entry.getKey(),new WeakReference<>(page));
            it.remove();
        }
    }
    private static void trim(){
        if(pages.size()<=MAX_PAGES)return;
        String key=pages.keySet().iterator().next();
        for(Map.Entry<String,InkPage> entry:pages.entrySet()){
            if(!entry.getValue().canUndo()&&!entry.getValue().canRedo()){key=entry.getKey();break;}
        }
        evicted.values().removeIf(reference->reference.get()==null);
        evicted.put(key,new WeakReference<>(pages.remove(key)));
    }
}
