package cn.qingyue.pdf;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.util.Size;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import static android.provider.MediaStore.Images.Media.*;

/** Scoped, read-only MediaStore access. No real paths, photo database or disk thumbnail cache. */
final class PhonePhotos {
    static final int PAGE=120;
    private PhonePhotos(){}
    static final class Entry {
        final long id,added;
        final String bucket,name;
        int count=1;
        Entry(long id,long added,String bucket,String name){
            this.id=id;this.added=added;this.bucket=bucket;this.name=name;
        }
        Uri uri(){return ContentUris.withAppendedId(EXTERNAL_CONTENT_URI,id);}
    }
    static final class Page {
        final ArrayList<Entry> items=new ArrayList<>();
        boolean more;
    }
    static Page list(ContentResolver resolver,boolean albums,String folder,Entry last,
                     CancellationSignal signal)throws IOException {
        String[] columns=albums?new String[]{_ID,DATE_ADDED,BUCKET_ID,BUCKET_DISPLAY_NAME}:new String[]{_ID,DATE_ADDED};
        String where=null;
        ArrayList<String> args=new ArrayList<>();
        if(folder!=null){
            if(folder.isEmpty())where=BUCKET_ID+" IS NULL";
            else{where=BUCKET_ID+"=?";args.add(folder);}
        }
        if(last!=null){
            where=(where==null?"":where+" AND ")+
                    "("+DATE_ADDED+"<? OR ("+DATE_ADDED+"=? AND "+_ID+"<?))";
            args.add(Long.toString(last.added));args.add(Long.toString(last.added));args.add(Long.toString(last.id));
        }
        String[] values=args.isEmpty()?null:args.toArray(new String[0]);
        Page result=new Page();
        LinkedHashMap<String,Entry> groups=new LinkedHashMap<>();
        final String sort=DATE_ADDED+" DESC, "+_ID+" DESC";
        Cursor opened;
        if(Build.VERSION.SDK_INT>=26&&!albums){
            Bundle query=new Bundle();
            if(where!=null)query.putString(ContentResolver.QUERY_ARG_SQL_SELECTION,where);
            if(values!=null)query.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,values);
            query.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER,sort);
            query.putInt(ContentResolver.QUERY_ARG_LIMIT,PAGE+1);
            try{opened=resolver.query(EXTERNAL_CONTENT_URI,columns,query,signal);}
            catch(IllegalArgumentException | UnsupportedOperationException legacy){
                opened=resolver.query(EXTERNAL_CONTENT_URI,columns,where,values,sort,signal);
            }
        }else opened=resolver.query(EXTERNAL_CONTENT_URI,columns,where,values,sort,signal);
        try(Cursor cursor=opened){
            if(cursor==null)throw new IOException("无法访问手机相册");
            while(cursor.moveToNext()){
                signal.throwIfCanceled();
                long id=cursor.getLong(0),added=cursor.getLong(1);
                if(albums){
                    String key=cursor.isNull(2)?"":cursor.getString(2);
                    Entry old=groups.get(key);
                    if(old!=null){old.count++;continue;}
                    String name=cursor.getString(3);
                    Entry group=new Entry(id,added,key,name==null||name.trim().isEmpty()?"其他照片":name);
                    groups.put(key,group);
                    result.items.add(group);
                }else{
                    if(result.items.size()>=PAGE){result.more=true;break;}
                    result.items.add(new Entry(id,added,null,null));
                }
            }
        }
        return result;
    }

    @SuppressWarnings("deprecation")
    static Bitmap thumb(ContentResolver resolver,Entry item,int side,CancellationSignal signal)throws IOException {
        signal.throwIfCanceled();
        if(Build.VERSION.SDK_INT>=29)return resolver.loadThumbnail(item.uri(),new Size(side,side),signal);
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inPreferredConfig=Bitmap.Config.RGB_565;
        if(side<224)options.inSampleSize=2;
        return MediaStore.Images.Thumbnails.getThumbnail(resolver,item.id,
                MediaStore.Images.Thumbnails.MINI_KIND,options);
    }
}
