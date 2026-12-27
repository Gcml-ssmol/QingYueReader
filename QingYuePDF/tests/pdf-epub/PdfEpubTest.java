package cn.qingyue.pdf;

import android.content.Context;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;

/** Synthetic real PDFBox round trip; desktop OCR is injected, not a device test. */
public final class PdfEpubTest {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        File root = new File(System.getProperty("smoke.root")); root.mkdirs();
        File cache = new File(root, "cache"); cache.mkdirs();
        PDFBoxResourceLoader.init(new Context());
        File source = new File(root, "synthetic.pdf");
        try (PDDocument pdf = new PDDocument()) {
            for (int i = 0; i < 3; i++) pdf.addPage(new PDPage());
            PDDocumentOutline outline = new PDDocumentOutline();
            pdf.getDocumentCatalog().setDocumentOutline(outline);
            PDOutlineItem chapter = new PDOutlineItem(); chapter.setTitle("合成章节 & 一");
            chapter.setDestination(pdf.getPage(0)); outline.addLast(chapter);
            try (PDPageContentStream stream = new PDPageContentStream(pdf, pdf.getPage(0))) {
                stream.beginText(); stream.setFont(PDType1Font.HELVETICA, 12);
                stream.newLineAtOffset(60, 700); stream.showText("Hello synthetic chapter with enough text."); stream.endText();
            }
            pdf.save(source);
        }
        byte[] original = Files.readAllBytes(source.toPath());
        PdfEpubExporter.Options options = new PdfEpubExporter.Options("题<目", "作&者", 0, 3,
                "", "", false);
        int[] calls = {0};
        PdfEpubExporter.OcrAdapter injected = (c, f, p, token) -> {
            calls[0]++;
            return p == 1 ? new PdfEpubExporter.OcrData("第二页中文小说。\n下一句延续。", 87)
                    : new PdfEpubExporter.OcrData("", 12);
        };
        File output = new File(cache, "synthetic.epub");
        PdfEpubExporter.Report report = PdfEpubExporter.convert(new Context(), source, output,
                options, new OcrCancellation(), null, injected);
        check(report.pages == 3 && report.ocrPages == 2 && report.blankPages == 1,
                "report pages/OCR/blank");
        check(report.chapters == 1 && report.chapterPreviews.get(0).title.equals("合成章节 & 一"),
                "PDF outline not used");
        check(calls[0] == 2, "unexpected OCR count");
        check(Arrays.equals(original, Files.readAllBytes(source.toPath())), "source modified");
        check(Files.readAllBytes(output.toPath()).length > 0, "EPUB missing");
        validateZip(output, false);
        File retry = new File(cache, "retry.epub");
        PdfEpubExporter.convert(new Context(), source, retry, options, new OcrCancellation(), null,
                (c, f, p, token) -> { throw new IOException("OCR cache was missed"); });
        check(calls[0] == 2, "cache retry called OCR");
        OcrSidecar.value = "短校订";
        File corrected = new File(cache, "corrected.epub");
        PdfEpubExporter.Report correctedReport = PdfEpubExporter.convert(new Context(), source,
                corrected, new PdfEpubExporter.Options("校订", "", 1, 2,
                        "00000000-0000-0000-0000-000000000001",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", false),
                new OcrCancellation(), null,
                (c, f, p, t) -> { throw new IOException("verified short correction was ignored"); });
        check(correctedReport.ocrPages == 0 && correctedReport.blankPages == 0,
                "verified short sidecar replaced by OCR");
        try (ZipFile zip = new ZipFile(corrected)) {
            check(text(zip, "OEBPS/chapter-0001.xhtml").contains("短校订"),
                    "short sidecar missing from EPUB");
        }
        check(correctedReport.chapterPreviews.get(0).title.equals("合成章节 & 一"),
                "partial range did not inherit preceding bookmark");
        OcrSidecar.value = "";
        File cancelled = new File(cache, "cancelled.epub");
        OcrCancellation token = new OcrCancellation();
        try {
            PdfEpubExporter.convert(new Context(), source, cancelled, options, token,
                    (done, total, page, stage) -> { if (done >= 1) token.cancel(); }, injected);
            throw new AssertionError("cancelled conversion succeeded");
        } catch (InterruptedIOException expected) { check(!cancelled.exists(), "cancel left EPUB"); }
        EpubBook novel = EpubBook.fromPages("书<名", "作&者", Arrays.asList(
                "1\n第一行汉字接续\n跨页", "续句。\n\n第二段。\n12"), 0);
        check(novel.chapters().get(0).paragraphs.get(0).contains("跨页续句"), "cross-page reflow");
        check(!novel.chapters().get(0).paragraphs.toString().contains("12"), "footer retained");
        EpubBook indented = EpubBook.fromPages("缩进", "", Arrays.asList(
                "第一段跨\n行中\n  第二段起\n续行。"), 0);
        check(indented.chapters().get(0).paragraphs.size() == 2,
                "indented paragraph merged with previous paragraph");
        check(indented.author().isEmpty(), "blank author was replaced");
        EpubBook repeatedDialogue = EpubBook.fromPages("对白", "", Arrays.asList(
                "他说。\n甲的正文。", "他说。\n乙的正文。", "他说。\n丙的正文。"), 0);
        check(repeatedDialogue.chapters().get(0).paragraphs.toString().contains("他说。"),
                "repeated dialogue removed as header");
        String hocr = "<div class='ocr_page' title='bbox 0 0 1000 1000'>"
                + "<span class='ocrx_word' title='bbox 100 100 300 120'>普通一行文字</span>"
                + "<span class='ocrx_word' title='bbox 140 140 360 160'>缩进第二段文字</span>"
                + "</div>";
        check(EpubOcrText.reflowHints("普通一行文字\n缩进第二段文字", hocr)
                .contains("\n  缩进第二段文字"), "hOCR indentation missing");
        check(EpubOcrText.reflowHints("普通一行文字\n缩进第二段文字\n正文不能丢", hocr)
                .contains("正文不能丢"), "partial hOCR replaced complete OCR text");
        check(EpubBook.fromPages("小节", "", Arrays.asList("1"), 0)
                .chapters().get(0).paragraphs.contains("1"), "single-line section number discarded");
        File withCover = new File(cache, "synthetic-cover.epub");
        BufferedImage image = new BufferedImage(24, 32, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream(); ImageIO.write(image, "jpg", jpeg);
        EpubWriter.write(novel, withCover, jpeg.toByteArray(), new OcrCancellation());
        validateZip(withCover, true);
        System.out.println("PdfEpubTest passed; synthetic EPUBs: " + output + " and " + withCover);
    }
    static void validateZip(File file, boolean cover) throws Exception {
        try (ZipFile zip = new ZipFile(file)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            ZipEntry first = entries.nextElement();
            check(first.getName().equals("mimetype") && first.getMethod() == ZipEntry.STORED,
                    "mimetype order/compression");
            check(text(zip, "mimetype").equals("application/epub+zip"), "mimetype content");
            for (String path : new String[]{"META-INF/container.xml", "OEBPS/content.opf",
                    "OEBPS/nav.xhtml", "OEBPS/toc.ncx", "OEBPS/chapter-0001.xhtml"}) {
                check(zip.getEntry(path) != null, "missing " + path);
                if (path.endsWith("xml") || path.endsWith("xhtml"))
                    DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zip.getInputStream(zip.getEntry(path)));
            }
            check(text(zip, "OEBPS/content.opf").contains("题&lt;目") || cover,
                    "title not escaped");
            check((zip.getEntry("OEBPS/cover.jpg") != null) == cover, "cover toggle");
        }
    }
    static String text(ZipFile zip, String name) throws Exception {
        try (InputStream in = zip.getInputStream(zip.getEntry(name));
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] block = new byte[4096]; int n;
            while ((n = in.read(block)) >= 0) out.write(block, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
