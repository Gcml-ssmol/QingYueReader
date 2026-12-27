package android.util;
import java.io.*;
/** Test-only filesystem shim implementing atomic snapshot behavior. */
public final class AtomicFile {
    public static volatile boolean failNextWrite;
    public static volatile String leaveStagingForPrefix;
    public static volatile int completedWrites;
    private final File file,fresh;
    public AtomicFile(File file){this.file=file;fresh=new File(file+".new");}
    public FileInputStream openRead()throws IOException{
        File backup=new File(file+".bak");
        if(backup.isFile())java.nio.file.Files.move(backup.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return new FileInputStream(file);
    }
    public FileOutputStream startWrite()throws IOException{if(failNextWrite){failNextWrite=false;throw new IOException("injected write failure");}return new FileOutputStream(fresh);}
    public void finishWrite(FileOutputStream stream){try{stream.getFD().sync();stream.close();if(leaveStagingForPrefix!=null&&file.getName().startsWith(leaveStagingForPrefix)){leaveStagingForPrefix=null;return;}java.nio.file.Files.move(fresh.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);completedWrites++;}catch(IOException e){throw new RuntimeException(e);}}
    public void failWrite(FileOutputStream stream){try{stream.close();}catch(IOException ignored){}fresh.delete();}
}
