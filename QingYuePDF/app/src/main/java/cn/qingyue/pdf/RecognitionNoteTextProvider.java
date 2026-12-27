package cn.qingyue.pdf;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Indexes TEXT objects in the current single-page NoteDocument wire format. */
public final class RecognitionNoteTextProvider implements GlobalSearchContentProvider {
    @Override public String providerId(){return "note-text-main-v2";}
    @Override public String channel(){return GlobalSearchSource.CHANNEL_NOTE_TEXT;}
    @Override public boolean supports(GlobalSearchLibrarySource.LibraryDocument d){return d!=null&&d.isNote();}
    @Override public String fingerprint(Context c,GlobalSearchLibrarySource.LibraryDocument d,
            GlobalSearchSource.Cancellation token)throws IOException {
        return text(c,d,token).fingerprint;
    }
    @Override public void read(Context c,GlobalSearchLibrarySource.LibraryDocument d,Sink sink,
            GlobalSearchSource.Cancellation token)throws IOException {
        TextSnapshot value=text(c,d,token);
        if(!value.body.isEmpty())sink.accept(new Text(0,"文本框",value.body,
                GlobalSearchSource.JUMP_NOTE_PAGE,""));
    }
    private static TextSnapshot text(Context c,GlobalSearchLibrarySource.LibraryDocument d,
            GlobalSearchSource.Cancellation token)throws IOException {
        if(token!=null&&token.isCancelled())throw new InterruptedIOException("搜索索引已取消");
        NoteDocument note=NoteStore.load(c,d.id);
        StringBuilder out=new StringBuilder();
        for(NoteDocument.Item item:note.items()){
            if(token!=null&&token.isCancelled())throw new InterruptedIOException("搜索索引已取消");
            if(item.type==NoteDocument.TEXT){
                if(out.length()+item.text.length()>2_000_000)throw new IOException("笔记文本超过索引上限");
                if(out.length()>0)out.append('\n');out.append(item.text);
            }
        }
        if(out.length()==0)return new TextSnapshot("","");
        return new TextSnapshot(out.toString(),digest(out.toString().getBytes(StandardCharsets.UTF_8)));
    }
    private static String digest(byte[] bytes)throws IOException {
        try {MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] hash=md.digest(bytes);
            StringBuilder out=new StringBuilder();for(byte b:hash)out.append(String.format("%02x",b&255));return out.toString();
        }catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }
    private static final class TextSnapshot {
        final String body,fingerprint;
        TextSnapshot(String body,String fingerprint){this.body=body;this.fingerprint=fingerprint;}
    }
}
