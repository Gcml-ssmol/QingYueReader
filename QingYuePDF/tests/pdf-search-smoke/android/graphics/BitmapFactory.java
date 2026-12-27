package android.graphics;

public class BitmapFactory {
    public static class Options {public boolean inJustDecodeBounds;public int outWidth,outHeight;public String outMimeType;}
    public static Bitmap decodeFile(String path){return decodeFile(path,null);}
    public static Bitmap decodeFile(String path,Options opts){
        try(java.io.FileInputStream input=new java.io.FileInputStream(path);
            java.io.BufferedInputStream data=new java.io.BufferedInputStream(input)){
            data.mark(12);int a=data.read();data.reset();
            java.awt.image.BufferedImage image=javax.imageio.ImageIO.read(data);
            if(image==null)return null;
            if(opts!=null){
                opts.outWidth=image.getWidth();opts.outHeight=image.getHeight();
                opts.outMimeType=a==0xff?"image/jpeg":"image/png";
                if(opts.inJustDecodeBounds)return null;
            }
            Bitmap out=new Bitmap(image.getWidth(),image.getHeight());out.pixels=image;return out;
        }catch(java.io.IOException ex){return null;}
    }
}
