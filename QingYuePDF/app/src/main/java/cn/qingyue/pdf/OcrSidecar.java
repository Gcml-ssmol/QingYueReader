package cn.qingyue.pdf;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** User OCR corrections; stored separately from the immutable imported PDF. */
public final class OcrSidecar {
    private OcrSidecar() { }
    public static File directory(Context context,String docId) throws IOException {
        if (docId==null || !docId.matches("[0-9a-fA-F-]{36}")) throw new IOException("文档编号无效");
        return new File(new File(context.getFilesDir(),"recognition"),docId);
    }
    public static void save(Context context,String docId,int page,String sourceHash,String text) throws IOException {
        synchronized(TrashManager.class) {
        if (page<0 || page>1_000_000 || sourceHash==null || !sourceHash.matches("[0-9a-fA-F]{64}"))
            throw new IOException("OCR 来源无效");
        if (text==null || text.length()>2_000_000) throw new IOException("OCR 文字过长");
        if (TrashManager.isDeletionStaged(docId)) throw new IOException("文档正在删除，无法保存 OCR");
        LibraryStore.State library=LibraryStore.load(context);
        if(!library.allowSave||!library.damaged.isEmpty())throw new IOException("资料库当前不可写，无法保存 OCR");
        boolean live=false;
        for(LibraryItem item:library.items)if(docId.equals(item.id)&&!item.isNote()&&!item.isTrashed()){live=true;break;}
        if(!live)throw new IOException("文档已移除，无法保存 OCR");
        File dir=directory(context,docId);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法保存 OCR 结果");
        AtomicFile file=new AtomicFile(new File(dir,"page-"+page+".txt"));
        FileOutputStream out=null;
        try {
            out=file.startWrite();
            out.write(("QY-OCR-1\n"+sourceHash.toLowerCase()+"\n"+text).getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch(IOException failure) { if (out!=null) file.failWrite(out); throw failure; }
        }
    }
    public static String load(Context context,String docId,int page,String sourceHash) throws IOException {
        if (page<0 || page>1_000_000 || sourceHash==null || !sourceHash.matches("[0-9a-fA-F]{64}"))
            throw new IOException("OCR 来源无效");
        File target=new File(directory(context,docId),"page-"+page+".txt");
        if (!target.isFile() && !new File(target.getPath()+".bak").isFile()) return "";
        AtomicFile atomic=new AtomicFile(target);
        try(InputStream in=atomic.openRead()) {
            byte[] bytes=new byte[8_000_001]; int count=0,n;
            while((n=in.read(bytes,count,bytes.length-count))!=-1) {
                count+=n; if(count==bytes.length) throw new IOException("OCR 侧车过大");
            }
            String value=new String(bytes,0,count,StandardCharsets.UTF_8);
            String prefix="QY-OCR-1\n"+sourceHash.toLowerCase()+"\n";
            if (!value.startsWith(prefix)) return "";
            return value.substring(prefix.length());
        }
    }
    /** Library deletion/backup integration: treat this entire directory as user data. */
    public static void delete(Context context,String docId) throws IOException {
        File dir=directory(context,docId); File[] files=dir.listFiles();
        if (files!=null) for (File file:files) {
            if (!file.getName().matches("page-[0-9]+\\.txt(\\.bak)?") || !file.delete())
                throw new IOException("OCR 侧车删除失败");
        }
        if (dir.isDirectory() && !dir.delete()) throw new IOException("OCR 目录删除失败");
    }
}
