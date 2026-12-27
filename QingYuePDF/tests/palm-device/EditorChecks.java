package cn.qingyue.pdf;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Looper;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.util.UUID;

/**
 * Runs the same native page/benchmark fixtures in a framework-initialized process.
 * No app_process font bootstrap or access to production note directories is required.
 */
public final class EditorChecks extends Instrumentation {
    private boolean benchmark,display;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);benchmark=args!=null&&"notes".equals(args.getString("suite"));display=args!=null&&"display".equals(args.getString("suite"));start();
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        PrintStream log=System.out;
        File temp=new File(getTargetContext().getCacheDir(),"editor-qa-"+UUID.randomUUID());
        try{
            if(!temp.mkdir())throw new IllegalStateException("Cannot create fixture directory");
            if(Looper.myLooper()==null)Looper.prepare();
            System.setOut(new PrintStream(output,true,"UTF-8"));
            if(display){
                if(android.os.Build.VERSION.SDK_INT>=29)new InkDisplayChecks(this).run();
                else System.out.println("SKIP display list checks below API 29");
            }else if(benchmark){
                NoteBenchmark.dir=temp;NoteBenchmark.run();
            }else{
                PagePullChecks.dir=temp;PagePullChecks.runChecks();
                if(PagePullChecks.failures!=0)throw new AssertionError("failed checks: "+PagePullChecks.failures);
            }
            code=Activity.RESULT_OK;
        }catch(Throwable error){result.putString("failure",Log.getStackTraceString(error));}
        finally{
            System.setOut(log);result.putString("checks",output.toString());
            File[] files=temp.listFiles();
            if(files!=null)for(File file:files)if(file.isFile())file.delete();
            new File(temp,"notes").delete();temp.delete();
        }
        finish(code,result);
    }
}
