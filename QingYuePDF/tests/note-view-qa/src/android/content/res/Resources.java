package android.content.res; public class Resources {
    private final android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
    public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}
    public static class Configuration {public int screenHeightDp=600;}
    public Configuration getConfiguration(){return new Configuration();}
}
