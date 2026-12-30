package cn.qingyue.pdf;

import android.app.Application;
import android.os.Build;

public final class QingYueApplication extends Application {
    private static volatile QingYueApplication current;
    static QingYueApplication instance() { return current; }
    @Override public void onCreate() {
        super.onCreate();
        current=this;
        CrashDiagnostics.install(this);
        if(Build.VERSION.SDK_INT==23&&Build.SUPPORTED_ABIS.length>0&&"x86_64".equals(Build.SUPPORTED_ABIS[0])){
            LegacyPdfFontMapper.install(this);
        }
        PdfPageInsertion.startRecovery(this);
    }
}
