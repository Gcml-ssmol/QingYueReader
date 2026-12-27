package android.graphics;
public class Bitmap {
    public enum Config{ARGB_8888}
    public final int width,height;
    private boolean recycled;
    public Bitmap(){this(1,1);}
    public Bitmap(int width,int height){this.width=width;this.height=height;}
    public int getAllocationByteCount(){return width*height*4;}
    public int getWidth(){return width;}
    public int getHeight(){return height;}
    public boolean isRecycled(){return recycled;}
    public void recycle(){recycled=true;}
    public static Bitmap createScaledBitmap(Bitmap before,int w,int h,boolean filter){
        if(before.recycled||!filter||w<1||h<1||w>before.width||h>before.height)throw new AssertionError("invalid photo resize");
        return new Bitmap(w,h);
    }
}
