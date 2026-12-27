package android.graphics.pdf;
import android.graphics.*;import android.os.ParcelFileDescriptor;
public final class PdfRenderer implements AutoCloseable {
    public PdfRenderer(ParcelFileDescriptor descriptor){}
    public Page openPage(int page){return new Page();}
    public void close(){}
    public static final class Page implements AutoCloseable {
        public static final int RENDER_MODE_FOR_DISPLAY=1;
        public int getWidth(){return 100;}
        public int getHeight(){return 1000;}
        public void render(Bitmap bitmap,Object clip,Matrix matrix,int mode){bitmap.draw();}
        public void close(){}
    }
}
