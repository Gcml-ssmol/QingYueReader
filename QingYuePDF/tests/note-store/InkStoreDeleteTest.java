package cn.qingyue.pdf;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;

public final class InkStoreDeleteTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("qingyue-ink-delete-").toFile();
        try {
            String removed = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
            String kept = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
            String[] suffixes = {".ink", ".ink.bak", ".ink.new"};
            for (String suffix : suffixes) {
                check(new File(dir, removed + "-0" + suffix).createNewFile(), "create removed file");
                check(new File(dir, kept + "-0" + suffix).createNewFile(), "create kept file");
            }
            InkStore.pending.put(removed + "-0", Collections.emptyList());
            InkStore.pending.put(kept + "-0", Collections.emptyList());
            InkStore.deleteDocument(dir, removed);
            for (String suffix : suffixes) {
                check(!new File(dir, removed + "-0" + suffix).exists(), "removed suffix " + suffix);
                check(new File(dir, kept + "-0" + suffix).exists(), "kept suffix " + suffix);
            }
            check(!InkStore.pending.containsKey(removed + "-0"), "removed pending ink");
            check(InkStore.pending.containsKey(kept + "-0"), "kept pending ink");
            InkStore.deleteDocument(dir, kept);
            for (String suffix : suffixes) check(!new File(dir, kept + "-0" + suffix).exists(), "last suffix " + suffix);
            check(InkStore.pending.isEmpty(), "last pending ink");
            InkStore.deleteDocument(dir, kept);
            System.out.println("InkStoreDeleteTest passed: remove one, retain others, remove last, clear pending and repeated removal.");
        } finally {
            InkStore.pending.clear();
            File[] files = dir.listFiles();
            if (files != null) for (File file : files) file.delete();
            dir.delete();
        }
    }
}
