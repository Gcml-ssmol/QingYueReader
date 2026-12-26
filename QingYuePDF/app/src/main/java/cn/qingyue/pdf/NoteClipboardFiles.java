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
        return prepare(context,cache,clip,destination,null);
    }
    List<NoteDocument.Item> preparePdf(Context context,File cache,NoteClipboard clip,File folder)throws IOException{
        if(!folder.isDirectory()&&!folder.mkdirs()&&!folder.isDirectory())throw new IOException("无法创建图片目录");
        return prepare(context,cache,clip,null,folder);
    }
    private List<NoteDocument.Item> prepare(Context context,File cache,NoteClipboard clip,String destination,File folder)throws IOException{
        if(!clip.images)return clip.items;
        boolean same=destination!=null&&destination.equals(clip.owner);
        HashMap<String,String> replacements=new HashMap<>();
        ArrayList<NoteDocument.Item> result=new ArrayList<>(clip.items.size());
        long remaining=MAX_BYTES;
        try{
            for(NoteDocument.Item item:clip.items){
                if(item.type!=NoteDocument.IMAGE){result.add(item);continue;}
                // Notes may reuse one file. PDF placements use the filename as their unique ID.
                String name=folder==null?replacements.get(item.image):null;
                if(name==null){
                    name=item.image;
                    File source;
                    if(clip.imageFolder!=null)source=new File(clip.imageFolder,name);
                    else {
                        if(!NoteStore.imageExists(context,clip.owner,name))throw new IOException("原笔记或图片已移除，未粘贴任何内容");
                        source=new File(NoteStore.imagesDirectory(context,clip.owner),name);
                    }
                    if(!source.isFile())throw new IOException("原图片已移除，请重新复制");
                    if(!same){
                        String suffix=name.substring(name.lastIndexOf('.'));
                        if(folder!=null){
                            if(suffix.equals(".jpeg"))suffix=".jpg";
                            if(!suffix.equals(".jpg")&&!suffix.equals(".png"))throw new IOException("请用相册导入此格式的图片");
                        }
                        name=UUID.randomUUID().toString()+suffix;
                        remaining-=copy(context,cache,source,destination,folder,name,remaining);
                    }
                    if(folder==null)replacements.put(item.image,name);
                }
                result.add(same?item:new NoteDocument.Item(item.id,item.type,item.color,item.width,item.points,name));
            }
            return result;
        }catch(IOException|RuntimeException|OutOfMemoryError e){
            rollback();
            throw e;
        }
    }

    private long copy(Context context,File cache,File source,String dest,File folder,String name,long remaining)throws IOException{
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
                File target=new File(folder!=null?folder:NoteStore.imagesDirectory(context,dest),name);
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
