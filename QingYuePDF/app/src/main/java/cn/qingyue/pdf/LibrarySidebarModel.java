package cn.qingyue.pdf;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** Counts the library categories shown in navigation, excluding deleted items. */
public final class LibrarySidebarModel {
    public final int all;
    public final int unfiled;
    public final int trashed;
    public final Map<String,Integer> folders;

    private LibrarySidebarModel(int all,int unfiled,int trashed,Map<String,Integer> folders){
        this.all=all;this.unfiled=unfiled;this.trashed=trashed;
        this.folders=Collections.unmodifiableMap(folders);
    }
    public static LibrarySidebarModel from(Collection<LibraryItem> items){
        TreeMap<String,Integer> folders=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        int all=0,unfiled=0,trashed=0;
        if(items!=null)for(LibraryItem item:items){
            if(item==null)continue;
            if(item.isTrashed()){trashed++;continue;}
            all++;String folder=item.folder==null?"":item.folder.trim();
            if(folder.isEmpty())unfiled++;
            else folders.put(folder,folders.containsKey(folder)?folders.get(folder)+1:1);
        }
        return new LibrarySidebarModel(all,unfiled,trashed,folders);
    }
}
