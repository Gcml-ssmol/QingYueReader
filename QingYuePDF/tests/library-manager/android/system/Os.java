package android.system;
public final class Os {
    public static void link(String oldPath, String newPath) throws ErrnoException {
        try {
            java.nio.file.Files.createLink(java.nio.file.Paths.get(newPath), java.nio.file.Paths.get(oldPath));
        } catch (java.io.IOException e) { throw new ErrnoException(e); }
    }
}
