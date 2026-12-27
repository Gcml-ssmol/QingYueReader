package cn.qingyue.pdf;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Prepare independent assets for a cross-note paste. Only publish a complete set. */
final class NoteClipboardFiles {
    private static final long MAX_BYTES=64L*1024*1024;
    private final ArrayList<File> created=new ArrayList<>();

    List<NoteDocument.Item> prepare(Context context,File cache,NoteClipboard clip,String destination) throws IOException {
        if(!clip.images)return clip.items;
        boolean same=destination.equals(clip.owner);
        HashMap<String,String> replacements=new HashMap<>();
        ArrayList<NoteDocument.Item> result=new ArrayList<>(clip.items.size());
        long remaining=MAX_BYTES;
        try{
            for(NoteDocument.Item item:clip.items){
                if(item.type!=NoteDocument.IMAGE){result.add(item);continue;}
                String name=replacements.get(item.image);
                if(name==null){
                    if(!NoteStore.imageExists(context,clip.owner,item.image))
                        throw new IOException("原笔记或图片已移除，未粘贴任何内容");
                    name=item.image;
                    if(!same){
                        File source=new File(NoteStore.imagesDirectory(context,clip.owner),name);
                        name=UUID.randomUUID().toString()+name.substring(name.lastIndexOf('.'));
                        remaining-=copy(context,cache,source,destination,name,remaining);
                    }
                    replacements.put(item.image,name);
                }
                result.add(same?item:new NoteDocument.Item(item.id,item.type,item.color,item.width,item.points,name));
            }
            return result;
        }catch(IOException|RuntimeException e){
            rollback();
            throw e;
        }
    }

    private long copy(Context context,File cache,File source,String dest,String name,long remaining)throws IOException{
        File stage=File.createTempFile("qingyue-clip-",".tmp",cache);
        long size=0,expected=source.length();
        try{
            try(FileInputStream in=new FileInputStream(source);FileOutputStream out=new FileOutputStream(stage)){
                byte[] data=new byte[32*1024];
                for(int n;(n=in.read(data))!=-1;){
                    size+=n;
                    if(size>remaining)throw new IOException("图片总大小超过 64 MB，请分批复制");
                    out.write(data,0,n);
                }
                out.getFD().sync();
            }
            if(size==0||size!=expected)throw new IOException("原图片读取不完整，未粘贴任何内容");
            // Keep the storage lock only for the final short rename, never during stream I/O.
            synchronized(NoteStore.class){
                File target=new File(NoteStore.imagesDirectory(context,dest),name);
                if(target.exists()||!stage.renameTo(target))throw new IOException("图片写入失败，请检查存储空间");
                created.add(target);
            }
            return size;
        }finally{if(stage.exists())stage.delete();}
    }

    void rollback(){
        synchronized(NoteStore.class){
            for(File file:created)file.delete();
            created.clear();
        }
    }
}
