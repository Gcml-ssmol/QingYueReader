package cn.qingyue.pdf;

import java.io.File;
import java.io.IOException;

final class AtomicCommit {
    private AtomicCommit() {}

    // Framework AtomicFile may only log a failed final rename (.new) or rollback-file
    // removal (.bak). Call under the writer lock before marking data durable.
    static boolean complete(File target) {
        return target.isFile() && !new File(target + ".new").exists()
                && !new File(target + ".bak").exists();
    }

    static void require(File target) throws IOException {
        if (!complete(target)) {
            throw new IOException("文件尚未提交：" + target.getName());
        }
    }
}
