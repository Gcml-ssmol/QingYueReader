package cn.qingyue.pdf;
import android.content.Context;
import java.io.*;import java.nio.file.Files;import java.util.*;import java.util.concurrent.*;
public final class EpubConversionUiTest {
    private static int checks;
    private static final String ID="11111111-1111-1111-1111-111111111111";
    private static void check(boolean condition,String description){if(!condition)throw new AssertionError(description);checks++;}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("epub-ui-test").toFile();Context app=new Context(root);
        LibraryItem item=new LibraryItem();item.id=ID;LibraryStore.ITEMS.add(item);
        try(FileOutputStream out=new FileOutputStream(new File(app.getFilesDir(),ID+".pdf"))){out.write(new byte[]{1,2,3});}
        testReplayAndBinding(app);testCancellation(app);testFailure(app);
        System.out.println("EpubConversionUiTest: "+checks+" checks passed");
        System.exit(0);
    }
    private static void testReplayAndBinding(Context app)throws Exception{
        PdfEpubExporter.entered=new CountDownLatch(1);PdfEpubExporter.release=new CountDownLatch(1);PdfEpubExporter.fail=false;
        EpubConversionCoordinator.Session job=EpubConversionCoordinator.start(app,ID,"书","作者",0,5,EpubConversionCoordinator.Kind.FULL,false);
        check(PdfEpubExporter.entered.await(3,TimeUnit.SECONDS),"worker entered");
        CountDownLatch first=new CountDownLatch(1);EpubConversionCoordinator.Listener old=(s,v)->first.countDown();
        job.attach(old);check(first.await(3,TimeUnit.SECONDS),"initial attach replayed");job.detach(old);
        CountDownLatch finish=new CountDownLatch(1);EpubConversionCoordinator.Listener rotated=(s,v)->{if(v.terminal())finish.countDown();};
        job.attach(rotated);PdfEpubExporter.release.countDown();check(finish.await(3,TimeUnit.SECONDS),"rotated listener completes");
        check(EpubConversionCoordinator.find(job.id())==job,"session retained by ID");
        check(EpubConversionCoordinator.canSave(job.id(),job.snapshot()),"matching full result eligible for SAF");
        check(!EpubConversionCoordinator.canSave("other",job.snapshot()),"other picker ID rejected");
        check(job.snapshot().epub.isFile()&&job.snapshot().epub.length()==3,"private result retained");
        awaitMissing(new File(job.snapshot().epub.getParentFile(),"source.pdf"));
        check(true,"immutable source snapshot cleaned");
        PdfEpubExporter.entered=new CountDownLatch(1);PdfEpubExporter.release=new CountDownLatch(1);
        EpubConversionCoordinator.Session other=EpubConversionCoordinator.start(app,ID,"另一书","",0,3,EpubConversionCoordinator.Kind.SAMPLE,false);
        check(PdfEpubExporter.entered.await(3,TimeUnit.SECONDS),"other Activity's job entered");
        boolean busy=false;try{EpubConversionCoordinator.start(app,ID,"书","",0,5,EpubConversionCoordinator.Kind.FULL,false);}
        catch(IllegalStateException expected){busy=true;}
        check(busy,"busy start rejects a second running job");
        check(job.snapshot().epub.isFile()&&EpubConversionCoordinator.canSave(job.id(),job.snapshot()),
                "busy rejection leaves prior successful result saveable");
        other.cancel();awaitState(other,EpubConversionCoordinator.State.CANCELED);
        EpubConversionCoordinator.releaseWhenDone(other.id());PdfEpubExporter.release.countDown();
        File privateBook=job.snapshot().epub;
        EpubConversionCoordinator.releaseWhenDone(job.id());
        check(EpubConversionCoordinator.find(job.id())==null,"released session removed from registry");
        check(!privateBook.exists(),"released private EPUB cleaned");
    }
    private static void testCancellation(Context app)throws Exception{
        PdfEpubExporter.entered=new CountDownLatch(1);PdfEpubExporter.release=new CountDownLatch(1);
        EpubConversionCoordinator.Session job=EpubConversionCoordinator.start(app,ID,"书","",0,3,EpubConversionCoordinator.Kind.SAMPLE,false);
        check(PdfEpubExporter.entered.await(3,TimeUnit.SECONDS),"sample entered");
        check(job.cancel(),"cancel accepted");
        awaitState(job,EpubConversionCoordinator.State.CANCELED);
        check(!EpubConversionCoordinator.canSave(job.id(),job.snapshot()),"sample/canceled result cannot be saved");
        awaitMissing(new File(new File(app.getCacheDir(),"epub-conversions"),job.id()));
        check(true,"canceled temp dir cleaned");
        EpubConversionCoordinator.releaseWhenDone(job.id());
        check(EpubConversionCoordinator.find(job.id())==null,"canceled session released");
        PdfEpubExporter.release.countDown();
    }
    private static void testFailure(Context app)throws Exception{
        PdfEpubExporter.entered=null;PdfEpubExporter.release=null;PdfEpubExporter.fail=true;
        EpubConversionCoordinator.Session job=EpubConversionCoordinator.start(app,ID,"书","",0,5,EpubConversionCoordinator.Kind.FULL,false);
        awaitState(job,EpubConversionCoordinator.State.FAILED);
        check(job.snapshot().error!=null,"failure retained for UI");
        check(!EpubConversionCoordinator.canSave(job.id(),job.snapshot()),"failed result cannot be saved");
        PdfEpubExporter.fail=false;
    }
    private static void awaitState(EpubConversionCoordinator.Session job,EpubConversionCoordinator.State wanted)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(System.nanoTime()<deadline){if(job.snapshot().state==wanted)return;Thread.sleep(10);}
        throw new AssertionError("timed out awaiting "+wanted+", was "+job.snapshot().state);
    }
    private static void awaitMissing(File file)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(System.nanoTime()<deadline){if(!file.exists())return;Thread.sleep(10);}
        throw new AssertionError("temporary file still exists: "+file);
    }
}
