package cn.qingyue.pdf;
import android.content.Context;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.concurrent.*;

public final class NoteStoreTest {
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static NoteDocument disk(Context c,String id)throws IOException{try(InputStream in=new FileInputStream(new File(c.getFilesDir(),"notes/"+id+"/document.qnote"))){return NoteDocument.read(in);}}
    private static void compatibleInk(Context context)throws Exception{
        String id="compatible-ink";
        NoteDocument d=NoteStore.create(context,id,"blank","A4");
        File folder=new File(context.getFilesDir(),"notes/"+id),primary=new File(folder,"document.qnote");
        float[] pressure={.2f,.8f,1.2f};
        for(int i=0;i<2;i++)d.add(new NoteDocument.Item(d.newId(),NoteDocument.STROKE,0xff000000,2,
                new double[]{i,2,3,4,5,6},"","",pressure,NoteDocument.STYLE_PEN));
        NoteStore.save(context,id,d);
        File ink=new File(folder,NoteInkFile.NAME);
        byte[] before=Files.readAllBytes(primary.toPath()),beforeInk=Files.readAllBytes(ink.toPath());
        check(java.nio.ByteBuffer.wrap(before).getInt(4)==3,"all brush types have a released-app geometry file");
        check(java.util.Arrays.equals(NoteStore.load(context,id).items().get(1).pressures,pressure),"exact pressure round trip");
        d.add(new NoteDocument.Item(d.newId(),NoteDocument.LINE,0xff000000,2,new double[]{1,2,3,4},""));
        for(String target:new String[]{"ink-","document.qnote"}){
            android.util.AtomicFile.leaveStagingForPrefix=target;
            try{NoteStore.save(context,id,d);throw new AssertionError("silent rename failure reported success");}catch(IOException expected){}
            check(java.util.Arrays.equals(before,Files.readAllBytes(primary.toPath())),"prior primary remains committed");
            check(java.util.Arrays.equals(beforeInk,Files.readAllBytes(ink.toPath())),"prior brush file remains committed");
            check(NoteStore.hasPending(context,id),"retry retains rich pending revision");
        }
        NoteStore.save(context,id,d);
        byte[] current=Files.readAllBytes(primary.toPath());
        File prepared=new File(folder,NoteInkFile.pendingName(NoteInkFile.digest().digest(current)));
        Files.move(ink.toPath(),prepared.toPath());
        check(NoteStore.load(context,id).items().get(1).style==NoteDocument.STYLE_PEN&&ink.isFile(),"restart after primary commit recovers the staged brush file");
        NoteDocument base=disk(context,id);
        NoteDocument.Item changed=base.items().get(0);
        base.replace(new NoteDocument.Item(changed.id,changed.type,changed.color,changed.width,new double[]{7,8,9,10,11,12},""));
        try(OutputStream out=new FileOutputStream(primary)){NoteDocument.write(out,base);}
        NoteDocument edited=NoteStore.load(context,id);
        check(edited.items().get(0).pressures==null&&java.util.Arrays.equals(pressure,edited.items().get(1).pressures),"a legacy edit cannot attach stale pressure to changed vertices");
        byte[] broken=Files.readAllBytes(ink.toPath());broken[broken.length-1]^=1;Files.write(ink.toPath(),broken);
        edited=NoteStore.load(context,id);
        check(edited.items().size()==3&&edited.items().get(1).pressures==null,"corrupt optional data leaves primary intact");
    }
    private static void legacyInkRollback(Context context)throws Exception{
        String id="legacy-ink-rollback";
        NoteDocument d=NoteStore.create(context,id,"blank","A4");
        long stroke=d.newId();
        double[] points={10,20,30,40};
        float[] light={.2f,.3f},heavy={.8f,.9f};
        d.add(new NoteDocument.Item(stroke,NoteDocument.STROKE,0xff000000,2,points,"","",light,NoteDocument.STYLE_PEN));
        NoteStore.save(context,id,d);
        File ink=new File(context.getFilesDir(),"notes/"+id+"/"+NoteInkFile.NAME),backup=new File(ink+".bak");
        Files.copy(ink.toPath(),backup.toPath());
        d.replace(new NoteDocument.Item(stroke,NoteDocument.STROKE,0xff000000,2,points,"","",heavy,NoteDocument.STYLE_PEN));
        NoteStore.save(context,id,d);
        check(java.util.Arrays.equals(NoteStore.load(context,id).find(stroke).pressures,heavy),"old rollback cannot overwrite newly committed pressure");
        Files.move(ink.toPath(),backup.toPath());
        d.replace(new NoteDocument.Item(stroke,NoteDocument.STROKE,0xff000000,2,points,""));
        NoteStore.save(context,id,d);
        check(NoteStore.load(context,id).find(stroke).pressures==null,"removing the last brush style also supersedes a rollback-only sidecar");
    }
    public static void main(String[] args)throws Exception{
        Context context=new Context(Files.createTempDirectory("qingyue-note-test-").toFile());Field f=NoteStore.class.getDeclaredField("worker");f.setAccessible(true);ExecutorService worker=(ExecutorService)f.get(null);
        try{
            compatibleInk(context);
            legacyInkRollback(context);
            NoteDocument d=NoteStore.create(context,"first","grid","infinite");check(NoteStore.exists(context,"first"),"new note exists");check(NoteStore.load(context,"first").template.equals("grid"),"create/load disk roundtrip");
            CountDownLatch blocked=new CountDownLatch(1),release=new CountDownLatch(1);worker.submit(()->{blocked.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}});blocked.await();
            d.add(new NoteDocument.Item(d.newId(),NoteDocument.LINE,0xff000000,2,new double[]{-10,-20,100,200},""));NoteStore.saveAsync(context,"first",d,m->{throw new AssertionError(m);});check(NoteStore.load(context,"first").items().size()==1,"pending snapshot immediately available on reopen");d.add(new NoteDocument.Item(d.newId(),NoteDocument.RECTANGLE,0xff111111,3,new double[]{10,20,110,220},""));NoteStore.save(context,"first",d);release.countDown();worker.submit(()->{}).get();check(disk(context,"first").items().size()==2,"older async save cannot replace newer pause save");
            d.addPage();d.add(new NoteDocument.Item(d.newId(),NoteDocument.IMAGE,0xffffffff,1,new double[]{0,0,80,80},"test.jpg"));NoteStore.save(context,"first",d);check(disk(context,"first").pageCount()==2&&disk(context,"first").items().get(0).image.equals("test.jpg"),"all pages persisted");NoteDocument pendingCopy=NoteStore.load(context,"first");pendingCopy.selectPage(0);check(pendingCopy.items().size()==2,"earlier page preserved in snapshot");
            CountDownLatch blocked2=new CountDownLatch(1),release2=new CountDownLatch(1);worker.submit(()->{blocked2.countDown();try{release2.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}});blocked2.await();NoteStore.saveAsync(context,"first",d,m->{throw new AssertionError(m);});File image=new File(NoteStore.imagesDirectory(context,"first"),"test.jpg");try(OutputStream out=new FileOutputStream(image)){out.write(1);}NoteStore.delete(context,"first");release2.countDown();worker.submit(()->{}).get();check(!NoteStore.exists(context,"first"),"queued snapshot cannot resurrect deleted note");check(!image.exists(),"deleting note deletes private image assets");NoteStore.save(context,"first",d);check(!NoteStore.exists(context,"first"),"late lifecycle save cannot resurrect deleted note");
            try{NoteStore.imagesDirectory(context,"first");throw new AssertionError("deleted image directory recreated");}catch(IOException expected){}try{NoteStore.imagesDirectory(context,"not-created");throw new AssertionError("missing note image directory created");}catch(IOException expected){}NoteDocument recreated=NoteStore.create(context,"first","blank","A5");check(recreated.items().isEmpty()&&disk(context,"first").size.equals("A5"),"explicit create clears tombstone");try{NoteStore.imagesDirectory(context,"../outside");throw new AssertionError("unsafe note id");}catch(IOException expected){}
            int committed=android.util.AtomicFile.completedWrites;
            NoteDocument reopened=NoteStore.load(context,"first");NoteStore.save(context,"first",reopened);
            NoteStore.save(context,"first",recreated);NoteStore.saveAsync(context,"first",recreated,null);worker.submit(()->{}).get();
            check(android.util.AtomicFile.completedWrites==committed,"unchanged content must not rewrite qnote");
            long revision=recreated.revision();recreated.setViewport(120,210,1.25,true);
            check(recreated.revision()>revision,"changed viewport advances save revision");
            NoteStore.save(context,"first",recreated);check(android.util.AtomicFile.completedWrites==committed+1,"changed viewport persists once");
            recreated.setViewport(120,210,1.25,true);NoteStore.save(context,"first",recreated);
            check(android.util.AtomicFile.completedWrites==committed+1,"same viewport does not rewrite qnote");
            recreated.add(new NoteDocument.Item(recreated.newId(),NoteDocument.LINE,0xff111111,2,new double[]{1,1,10,10},""));
            android.util.AtomicFile.failNextWrite=true;
            try{NoteStore.save(context,"first",recreated);throw new AssertionError("injected write must fail");}catch(IOException expected){}
            check(NoteStore.hasPending(context,"first"),"failed write retains dirty snapshot");
            check(NoteStore.load(context,"first").items().size()==1,"same-process reopen sees failed-write snapshot");
            check(disk(context,"first").items().isEmpty(),"failed write does not replace committed disk data");
            NoteStore.save(context,"first",recreated);
            check(!NoteStore.hasPending(context,"first")&&disk(context,"first").items().size()==1,"retry commits and clears dirty snapshot");
            recreated.add(new NoteDocument.Item(recreated.newId(),NoteDocument.RECTANGLE,0xff222222,2,new double[]{2,2,12,12},""));
            java.util.concurrent.atomic.AtomicReference<String> asyncFailure=new java.util.concurrent.atomic.AtomicReference<>();
            android.util.AtomicFile.failNextWrite=true;NoteStore.saveAsync(context,"first",recreated,asyncFailure::set);worker.submit(()->{}).get();
            check(asyncFailure.get()!=null&&NoteStore.hasPending(context,"first"),"failed async write reports error and retains pending snapshot");
            check(disk(context,"first").items().size()==1,"failed async write leaves prior disk version readable");
            NoteStore.save(context,"first",recreated);check(disk(context,"first").items().size()==2,"pause retry commits failed async revision");
            NoteDocument neverSavedOlder=recreated.copy();
            check(neverSavedOlder.saveSession()==recreated.saveSession(),"snapshot keeps the live weak session token");
            neverSavedOlder.add(new NoteDocument.Item(neverSavedOlder.newId(),NoteDocument.CIRCLE,0xff333333,2,new double[]{3,3,13,13},""));
            recreated.add(new NoteDocument.Item(recreated.newId(),NoteDocument.CIRCLE,0xff444444,2,new double[]{4,4,14,14},""));
            recreated.add(new NoteDocument.Item(recreated.newId(),NoteDocument.LINE,0xff555555,2,new double[]{5,5,15,15},""));
            NoteStore.save(context,"first",recreated);int latestWrites=android.util.AtomicFile.completedWrites;
            NoteStore.save(context,"first",neverSavedOlder);NoteStore.saveAsync(context,"first",neverSavedOlder,null);worker.submit(()->{}).get();
            check(android.util.AtomicFile.completedWrites==latestWrites&&disk(context,"first").items().size()==4,"never-saved older revision cannot overwrite newer committed revision");
            java.util.concurrent.atomic.AtomicInteger receipts=new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicReference<String> problem=new java.util.concurrent.atomic.AtomicReference<>();
            synchronized(NoteStore.class){
                // The backup / writer disk lock is held. A UI save must still enqueue promptly.
                Thread ui=new Thread(()->{
                    for(int page=0;page<4;page++){
                        recreated.addPage();
                        NoteStore.saveAsync(context,"first",recreated,problem::set,receipts::incrementAndGet);
                    }
                });
                ui.start();ui.join(2000);
                check(!ui.isAlive(),"UI save must not wait for the disk transaction lock");
                check(NoteStore.hasPending(context,"first"),"latest page is available to a backup during a burst");
            }
            worker.submit(()->{}).get();
            check(receipts.get()==1&&problem.get()==null&&disk(context,"first").pageCount()==5,"only the coalesced page count is acknowledged");
            recreated.addPage();
            android.util.AtomicFile.failNextWrite=true;
            NoteStore.saveAsync(context,"first",recreated,problem::set,receipts::incrementAndGet);
            worker.submit(()->{}).get();
            check(receipts.get()==1&&problem.get()!=null&&disk(context,"first").pageCount()==5,"failure must not be acknowledged");
            NoteStore.saveAsync(context,"first",recreated,problem::set,receipts::incrementAndGet);
            worker.submit(()->{}).get();
            check(receipts.get()==2&&disk(context,"first").pageCount()==6,"retry saves the failed page exactly once");
            System.out.println("NoteStoreTest passed: atomic disk roundtrip, pending reopen, stale async save, deletion races, image cleanup and unsafe ID rejection. Desktop Android shims only; no device claim.");
        }finally{worker.shutdownNow();}
    }
}
