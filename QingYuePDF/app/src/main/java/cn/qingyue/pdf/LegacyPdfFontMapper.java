package cn.qingyue.pdf;

import android.content.res.AssetManager;
import com.tom_roush.fontbox.FontBoxFont;
import com.tom_roush.fontbox.ttf.TTFParser;
import com.tom_roush.fontbox.ttf.TrueTypeFont;
import com.tom_roush.pdfbox.pdmodel.font.CIDFontMapping;
import com.tom_roush.pdfbox.pdmodel.font.FontMapper;
import com.tom_roush.pdfbox.pdmodel.font.FontMappers;
import com.tom_roush.pdfbox.pdmodel.font.FontMapping;
import com.tom_roush.pdfbox.pdmodel.font.PDCIDSystemInfo;
import com.tom_roush.pdfbox.pdmodel.font.PDFontDescriptor;
import java.io.IOException;
import java.io.InputStream;

/**
 * API 23 x86_64 can fault inside the AOT-compiled PDFBox 2.0.27.0
 * FontMapperImpl constructor, before it can read an ordinary Helvetica page.
 * Use the library's packaged substitute for missing fonts on that runtime.
 * Embedded fonts and the platform PDF renderer remain untouched.
 */
final class LegacyPdfFontMapper implements FontMapper {
    private final AssetManager assets;
    private TrueTypeFont substitute;

    static void install(QingYueApplication app){
        FontMappers.set(new LegacyPdfFontMapper(app.getAssets()));
    }
    private LegacyPdfFontMapper(AssetManager assets){this.assets=assets;}

    // Defer the only asset read until a PDF worker encounters an unembedded font.
    private synchronized TrueTypeFont font(){
        if(substitute==null){
            try(InputStream in=assets.open("com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf")){
                substitute=new TTFParser().parse(in);
            }catch(IOException unavailable){
                throw new IllegalStateException("无法读取 PDF 备用字体",unavailable);
            }
        }
        return substitute;
    }
    @Override public FontMapping<TrueTypeFont> getTrueTypeFont(String name,PDFontDescriptor descriptor){
        return new FontMapping<>(font(),true);
    }
    @Override public FontMapping<FontBoxFont> getFontBoxFont(String name,PDFontDescriptor descriptor){
        return new FontMapping<>(font(),true);
    }
    @Override public CIDFontMapping getCIDFont(String name,PDFontDescriptor descriptor,PDCIDSystemInfo info){
        return new CIDFontMapping(null,font(),true);
    }
}
