package cn.qingyue.pdf;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.util.Matrix;
import java.io.*;
import static cn.qingyue.pdf.PdfAnnotationExporter.*;

/** Embed the imported copy, never the sampled screen preview or a screenshot of the page. */
final class PdfPhotoExport {
    private PdfPhotoExport(){}
    static final class Unavailable extends IOException {
        Unavailable(int page){super("第 "+(page+1)+" 页的插图丢失或损坏，请重新插入后再导出");}
    }

    private static File source(File files,String id,ReaderDocument.Photo photo,BitmapFactory.Options size)throws IOException {
        File image=new File(ReaderStore.photoDirectory(files,id),photo.file);
        if(!image.isFile()||image.length()<=0||image.length()>32L*1024*1024)throw new Unavailable(photo.page);
        size.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(image.getAbsolutePath(),size);
        String mime=photo.file.endsWith(".jpg")?"image/jpeg":"image/png";
        if(!mime.equals(size.outMimeType)||size.outWidth<=0||size.outHeight<=0
                ||size.outWidth>2048||size.outHeight>2048)throw new Unavailable(photo.page);
        return image;
    }

    private static Bitmap decode(File file,int page)throws IOException {
        Bitmap image=BitmapFactory.decodeFile(file.getAbsolutePath());
        if(image==null)throw new Unavailable(page);
        return image;
    }

    static void draw(Canvas canvas,File files,String id,ReaderDocument.Photo photo)throws IOException {
        File source=source(files,id,photo,new BitmapFactory.Options());
        Bitmap image=decode(source,photo.page);
        try{
            ReaderDocument.Box b=photo.bounds;
            canvas.drawBitmap(image,null,new RectF(b.left,b.top,b.right,b.bottom),new Paint(Paint.FILTER_BITMAP_FLAG));
        }finally{image.recycle();}
    }

    static void append(PDDocument doc,PDPageContentStream stream,PDPage page,File files,String id,
            ReaderDocument.Photo photo,Cancellation cancellation)throws IOException {
        BitmapFactory.Options size=new BitmapFactory.Options();
        File file=source(files,id,photo,size);
        PDImageXObject image;
        if("image/jpeg".equals(size.outMimeType)){
            // All JPEG copies have already been EXIF-corrected and encoded as RGB by the importer.
            try(InputStream input=new BufferedInputStream(new FileInputStream(file))){
                image=new PDImageXObject(doc,input,COSName.DCT_DECODE,size.outWidth,size.outHeight,8,PDDeviceRGB.INSTANCE);
            }
        }else{
            Bitmap bitmap=decode(file,photo.page);
            try{image=encodePng(doc,bitmap,cancellation);}finally{bitmap.recycle();}
        }
        ReaderDocument.Box b=photo.bounds;
        float[] o=toPdf(page,b.left,b.bottom),right=toPdf(page,b.right,b.bottom),top=toPdf(page,b.left,b.top);
        stream.drawImage(image,new Matrix(right[0]-o[0],right[1]-o[1],top[0]-o[0],top[1]-o[1],o[0],o[1]));
    }

    private static PDImageXObject layer(PDDocument doc,int width,int height,boolean alpha)throws IOException {
        PDImageXObject image=new PDImageXObject(doc);
        image.setWidth(width);image.setHeight(height);image.setBitsPerComponent(8);
        image.setColorSpace(alpha?PDDeviceGray.INSTANCE:PDDeviceRGB.INSTANCE);
        return image;
    }

    /** Stream RGB and the optional soft mask a row at a time to the document's bounded scratch store. */
    private static PDImageXObject encodePng(PDDocument doc,Bitmap bitmap,Cancellation cancellation)throws IOException {
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        PDImageXObject color=layer(doc,w,h,false),mask=bitmap.hasAlpha()?layer(doc,w,h,true):null;
        int[] row=new int[w];
        byte[] rgb=new byte[w*3],alpha=new byte[w];
        try(OutputStream colors=color.getCOSObject().createOutputStream(COSName.FLATE_DECODE);
            OutputStream opacity=mask==null?null:mask.getCOSObject().createOutputStream(COSName.FLATE_DECODE)){
            for(int y=0;y<h;y++){
                if((y&31)==0)check(cancellation);
                bitmap.getPixels(row,0,w,0,y,w,1);
                for(int i=0,j=0;i<w;i++){
                    int p=row[i];rgb[j++]=(byte)(p>>>16);rgb[j++]=(byte)(p>>>8);rgb[j++]=(byte)p;
                    alpha[i]=(byte)(p>>>24);
                }
                colors.write(rgb);
                if(opacity!=null)opacity.write(alpha);
            }
        }
        if(mask!=null)color.getCOSObject().setItem(COSName.SMASK,mask);
        return color;
    }
}
