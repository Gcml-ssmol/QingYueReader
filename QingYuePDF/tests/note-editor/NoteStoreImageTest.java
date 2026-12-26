package cn.qingyue.pdf;

import android.content.Context;
import java.io.*;
import java.nio.file.Files;

/** Real NoteStore with the existing desktop Context/AtomicFile shims. */
public final class NoteStoreImageTest {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Context context=new Context(Files.createTempDirectory("qingyue-editor-store-").toFile());
        NoteDocument first=NoteStore.create(context,"first","blank","A4");
        NoteStore.create(context,"second","blank","A4");
        File image=new File(NoteStore.imagesDirectory(context,"first"),"shared_1.png");
        try(FileOutputStream out=new FileOutputStream(image)){out.write(new byte[]{1,2,3});}
        check(NoteStore.imageExists(context,"first","shared_1.png"),"clipboard may reuse an image owned by its note");
        check(!NoteStore.imageExists(context,"second","shared_1.png"),"clipboard must not borrow another note's image");
        check(!NoteStore.imageExists(context,"first","../shared_1.png"),"image lookup must reject traversal");
        first.add(new NoteDocument.Item(first.newId(),NoteDocument.IMAGE,0xffffffff,1,new double[]{20,20,120,90},"shared_1.png"));
        first.duplicatePage();NoteStore.save(context,"first",first);
        NoteDocument reopened=NoteStore.load(context,"first");
        check(reopened.pageCount()==2&&reopened.pageItems(0).get(0).id!=reopened.pageItems(1).get(0).id,"saved duplicate pages keep separate item IDs");
        check(reopened.pageItems(0).get(0).image.equals(reopened.pageItems(1).get(0).image)&&NoteStore.imageExists(context,"first","shared_1.png"),"duplicated image reference survives save/reopen");
        for(int page=0;page<reopened.pageCount();page++)check(BasicNoteExportBounds.forItems(reopened,reopened.pageItems(page)).width>0,"export bounds accept duplicated image page");
        NoteDocument.Item source=reopened.items().get(0),twice=source.withId(933);
        NoteClipboard.copy("first",java.util.Arrays.asList(source,twice),new java.util.HashSet<>(java.util.Arrays.asList(source.id,twice.id)));
        NoteClipboardFiles transfer=new NoteClipboardFiles();
        java.util.List<NoteDocument.Item> paste=transfer.prepare(context,context.getFilesDir(),NoteClipboard.get(),"second");
        String filename=paste.get(0).image;
        check(!filename.equals(source.image)&&filename.equals(paste.get(1).image),"the destination owns just one new copy of repeated image data");
        File second=new File(NoteStore.imagesDirectory(context,"second"),filename);
        check(java.util.Arrays.equals(Files.readAllBytes(second.toPath()),Files.readAllBytes(image.toPath())),"copied image bytes identical");
        File pdfDir=new File(context.getFilesDir(),"pdf-images");
        NoteClipboardFiles toPdf=new NoteClipboardFiles();
        java.util.List<NoteDocument.Item> objects=toPdf.preparePdf(context,context.getFilesDir(),NoteClipboard.get(),pdfDir);
        check(!objects.get(0).image.equals(objects.get(1).image),"PDF placements require distinct file IDs even for repeated images");
        for(NoteDocument.Item o:objects)check(java.util.Arrays.equals(Files.readAllBytes(new File(pdfDir,o.image).toPath()),
                Files.readAllBytes(image.toPath())),"each PDF placement owns a complete image");
        File cache=new File(context.getFilesDir(),"temporary-clipboard");
        NoteClipboardFiles snapshot=new NoteClipboardFiles();
        java.util.List<NoteDocument.Item> safe=snapshot.preparePdf(context,context.getFilesDir(),
                NoteClipboard.pdf("pdf",objects,pdfDir,null),cache);
        toPdf.rollback();
        check(pdfDir.list().length==0,"closing the source can prune cut images");
        NoteClipboard.publish(NoteClipboard.pdf("pdf",safe,cache,snapshot::rollback));
        NoteClipboardFiles fromPdf=new NoteClipboardFiles();
        java.util.List<NoteDocument.Item> returned=fromPdf.prepare(context,context.getFilesDir(),NoteClipboard.get(),"second");
        check(returned.size()==2&&NoteStore.imageExists(context,"second",returned.get(1).image),
                "paste still works after the PDF reader has closed");
        fromPdf.rollback();
        NoteDocument.Item missing=new NoteDocument.Item(819,NoteDocument.IMAGE,-1,1,new double[]{0,0,32,32},"missing.png");
        NoteClipboard.copy("first",java.util.Arrays.asList(source,missing),new java.util.HashSet<>(java.util.Arrays.asList(source.id,missing.id)));
        check(cache.list().length==0,"replacing the clipboard releases only its temporary files");
        try{
            new NoteClipboardFiles().prepare(context,context.getFilesDir(),NoteClipboard.get(),"second");
            throw new AssertionError("a failed image cannot be silently skipped");
        }catch(IOException expected){}
        check(second.getParentFile().list().length==1,"a failure on the second image rolls back the first one");
        NoteStore.delete(context,"first");check(!NoteStore.imageExists(context,"first","shared_1.png"),"deleted note cannot own clipboard images");
        check(second.isFile(),"deleting the source leaves the pasted image intact");
        transfer.rollback();
        check(!second.exists(),"leaving the destination before applying rolls back only newly allocated files");
        System.out.println("note-editor store/image: OK");
    }
}
