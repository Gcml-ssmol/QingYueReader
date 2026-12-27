package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Offline, worker-thread PDF novel conversion. The input must be a private immutable snapshot. */
public final class PdfEpubExporter {
    public static final int MAX_PAGES = 2000;
    private static final long MAX_SOURCE = 512L * 1024 * 1024;
    private static final int MAX_PAGE_CHARS = 100_000, MAX_TOTAL_CHARS = 8_000_000;
    private static final String CACHE_VERSION = "QY-EPUB-OCR-2-zh-mixed-body-hocr\n";
    private static final int OCR_THRESHOLD = 24, LOW_CONFIDENCE = 50;
    public interface Progress { void update(int completed, int total, int pageIndex, String stage); }
    public interface OcrAdapter {
        OcrData recognize(Context context, File snapshotPdf, int pageIndex,
                OcrCancellation cancellation) throws IOException;
    }
    public static final class OcrData {
        public final String text, hocr; public final int confidence;
        public OcrData(String text, int confidence) {
            this(text, confidence, "");
        }
        public OcrData(String text, int confidence, String hocr) {
            this.text = text == null ? "" : text; this.hocr = hocr == null ? "" : hocr;
            this.confidence = Math.max(0, Math.min(100, confidence));
        }
    }
    public static final class Options {
        public final String title, author, documentId, libraryHash;
        public final int fromInclusive, toExclusive;
        public final boolean coverFirstPage;
        public Options(String title, String author, int fromInclusive, int toExclusive,
                String documentId, String libraryHash, boolean coverFirstPage) {
            this.title = title == null ? "" : title.trim(); this.author = author == null ? "" : author.trim();
            this.fromInclusive = fromInclusive; this.toExclusive = toExclusive;
            this.documentId = documentId == null ? "" : documentId;
            this.libraryHash = libraryHash == null ? "" : libraryHash;
            this.coverFirstPage = coverFirstPage;
        }
    }
    public static final class ChapterPreview {
        public final String title, excerpt; public final int sourcePage;
        ChapterPreview(String title, String excerpt, int page) {
            this.title = title; this.excerpt = excerpt; this.sourcePage = page;
        }
    }
    public static final class PageWarning {
        public enum Kind { OCR_USED, BLANK, LOW_CONFIDENCE, OCR_FAILED, IMAGE_NOT_PRESERVED }
        public final int pageIndex, confidence; public final Kind kind; public final String detail;
        PageWarning(int page, Kind kind, int confidence, String detail) {
            this.pageIndex = page; this.kind = kind; this.confidence = confidence; this.detail = detail;
        }
    }
    public static final class Report {
        public final int pages, characters, ocrPages, blankPages, lowConfidencePages, chapters;
        public final List<ChapterPreview> chapterPreviews;
        public final List<PageWarning> warnings;
        Report(int pages, int characters, int ocrPages, int blankPages, int lowConfidencePages,
                List<ChapterPreview> previews, List<PageWarning> warnings) {
            this.pages = pages; this.characters = characters; this.ocrPages = ocrPages;
            this.blankPages = blankPages; this.lowConfidencePages = lowConfidencePages;
            this.chapters = previews.size();
            this.chapterPreviews = Collections.unmodifiableList(new ArrayList<>(previews));
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        }
    }
    private PdfEpubExporter() { }

    public static Report convert(Context context, File immutableSnapshotPdf, File privateTempEpub,
            Options options, OcrCancellation cancellation, Progress progress, OcrAdapter injectedOrNull)
            throws IOException {
        if (context == null || immutableSnapshotPdf == null || !immutableSnapshotPdf.isFile()
                || privateTempEpub == null || options == null) throw new IOException("PDF 转换参数无效");
        if (immutableSnapshotPdf.length() <= 0 || immutableSnapshotPdf.length() > MAX_SOURCE)
            throw new IOException("PDF 超过 512 MB 上限或为空");
        if (options.fromInclusive < 0 || options.toExclusive <= options.fromInclusive
                || options.toExclusive - options.fromInclusive > MAX_PAGES)
            throw new IOException("页码范围超过 2000 页上限");
        if (options.title.isEmpty() || options.title.length() > 512 || options.author.length() > 512)
            throw new IOException("书名或作者无效");
        File cacheRoot = context.getCacheDir().getCanonicalFile();
        File output = privateTempEpub.getCanonicalFile();
        if (!output.getParentFile().equals(cacheRoot) && !within(cacheRoot, output))
            throw new IOException("EPUB 临时文件必须位于私有缓存");
        if (output.equals(immutableSnapshotPdf.getCanonicalFile()) || output.exists())
            throw new IOException("不能覆盖 PDF 或已有 EPUB");
        if (cancellation == null) cancellation = new OcrCancellation();
        final OcrCancellation token = cancellation;
        OcrAdapter adapter = injectedOrNull == null ? DEFAULT_OCR : injectedOrNull;
        PDFBoxResourceLoader.init(context.getApplicationContext());
        File scratch = new File(cacheRoot, "pdf-epub-pdfbox");
        if (!scratch.isDirectory() && !scratch.mkdirs()) throw new IOException("无法创建 PDF 缓存");
        String actualHash = sha256(immutableSnapshotPdf, token);
        List<String> pages = new ArrayList<>(); List<PageWarning> warnings = new ArrayList<>();
        int ocrPages = 0, blankPages = 0, lowPages = 0, totalChars = 0;
        byte[] cover = null;
        try {
            List<EpubBook.Heading> headings = loadHeadings(context, immutableSnapshotPdf,
                    options.fromInclusive, options.toExclusive);
            try (PDDocument pdf = PDDocument.load(immutableSnapshotPdf,
                    MemoryUsageSetting.setupMixed(16L * 1024 * 1024).setTempDir(scratch))) {
                token.throwIfCancelled();
                if (!pdf.getCurrentAccessPermission().canExtractContent())
                    throw new IOException("此 PDF 限制文字提取");
                if (options.toExclusive > pdf.getNumberOfPages()) throw new IOException("页码范围超出 PDF");
                int total = options.toExclusive - options.fromInclusive;
                List<String> layers = new PageTextExtractor(options.fromInclusive,
                        options.toExclusive, token, progress).extract(pdf);
                for (int page = options.fromInclusive; page < options.toExclusive; page++) {
                    token.throwIfCancelled();
                    notify(progress, page - options.fromInclusive, total, page, "读取文字层");
                    String text = layers.get(page - options.fromInclusive);
                    if (text.length() > MAX_PAGE_CHARS) throw new IOException("第 " + (page + 1) + " 页文字超过上限");
                    String sidecar = verifiedSidecar(context, options, page, actualHash);
                    if (visibleLength(sidecar) > 0) text = clean(sidecar);
                    else if (visibleLength(text) < OCR_THRESHOLD) {
                        String shortLayer = text;
                        notify(progress, page - options.fromInclusive, total, page, "正在识别扫描页（本机 OCR）");
                        OcrData recognized = cachedOrRecognize(context, immutableSnapshotPdf,
                                actualHash, page, adapter, token);
                        text = clean(recognized.text); ocrPages++;
                        if (visibleLength(text) == 0 && visibleLength(shortLayer) > 0) text = shortLayer;
                        warnings.add(new PageWarning(page, PageWarning.Kind.OCR_USED,
                                recognized.confidence, visibleLength(recognized.text) > 0
                                        ? "此页使用本地 OCR" : "OCR 未得到文字，保留已有短文字层"));
                        if (recognized.confidence < LOW_CONFIDENCE && visibleLength(recognized.text) > 0) {
                            lowPages++; warnings.add(new PageWarning(page,
                                    PageWarning.Kind.LOW_CONFIDENCE, recognized.confidence,
                                    "OCR 识别置信度较低，请核对正文"));
                        }
                    }
                    if (visibleLength(text) == 0) {
                        blankPages++; warnings.add(new PageWarning(page, PageWarning.Kind.BLANK, -1,
                                "此页没有识别出文字，可能为空白、封面或扫描质量不足"));
                    }
                    if (text.length() > MAX_PAGE_CHARS) throw new IOException("第 " + (page + 1) + " 页文字超过上限");
                    totalChars += text.length(); if (totalChars > MAX_TOTAL_CHARS)
                        throw new IOException("所选正文超过 800 万字符上限");
                    pages.add(text);
                    notify(progress, page - options.fromInclusive + 1, total, page, "提取完成");
                }
            }
            token.throwIfCancelled();
            if (options.coverFirstPage) {
                notify(progress, pages.size(), pages.size(), options.fromInclusive, "制作封面");
                Bitmap bitmap = null;
                try {
                    bitmap = OcrImageLoader.renderPdfPreview(immutableSnapshotPdf,
                            options.fromInclusive, token).bitmap;
                    ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)) throw new IOException("封面编码失败");
                    cover = out.toByteArray();
                    if (cover.length > 8_000_000) throw new IOException("封面超过 8 MB 上限");
                } finally { if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle(); }
            }
            EpubBook book;
            try { book = EpubBook.fromPages(options.title, options.author, pages,
                    options.fromInclusive, headings); }
            catch (IllegalArgumentException empty) { throw new IOException(empty.getMessage(), empty); }
            // Every source image is intentionally omitted from reflow text; the optional cover is separate.
            warnings.add(new PageWarning(options.fromInclusive, PageWarning.Kind.IMAGE_NOT_PRESERVED,
                    -1, "正文中的 PDF 图片未写入可重排 EPUB"));
            EpubWriter.write(book, output, cover, token);
            List<ChapterPreview> previews = new ArrayList<>();
            for (EpubBook.Chapter chapter : book.chapters()) {
                String excerpt = chapter.paragraphs.isEmpty() ? "" : chapter.paragraphs.get(0);
                if (excerpt.length() > 180) excerpt = excerpt.substring(0, 180);
                previews.add(new ChapterPreview(chapter.title, excerpt, chapter.sourcePage));
            }
            return new Report(pages.size(), book.characters(), ocrPages, blankPages, lowPages,
                    previews, warnings);
        } catch (InvalidPasswordException password) {
            output.delete(); throw new IOException("此 PDF 需要密码", password);
        } catch (IOException | RuntimeException failure) {
            output.delete(); throw failure;
        } catch (OutOfMemoryError exhausted) {
            output.delete(); throw new IOException("转换时设备内存不足", exhausted);
        }
    }
    private static final class PageTextExtractor extends PDFTextStripper {
        final int from, to; final OcrCancellation token; final Progress progress;
        final StringWriter writer = new StringWriter(); final List<String> pages = new ArrayList<>();
        int glyphs, extractedChars;
        PageTextExtractor(int from, int to, OcrCancellation token, Progress progress) throws IOException {
            this.from = from; this.to = to; this.token = token; this.progress = progress;
            setStartPage(from + 1); setEndPage(to);
            setSortByPosition(true); setShouldSeparateByBeads(false); setParagraphStart("\n\n");
            for (int i = from; i < to; i++) pages.add("");
        }
        List<String> extract(PDDocument pdf) throws IOException {
            writeText(pdf, writer);
            return pages;
        }
        @Override public void processPage(PDPage page) throws IOException {
            token.throwIfCancelled(); writer.getBuffer().setLength(0); glyphs = 0;
            try { super.processPage(page); }
            catch (PageTooLarge excessive) {
                token.throwIfCancelled();
                throw new IOException("第 " + getCurrentPageNo() + " 页字形超过上限", excessive);
            }
            String value = clean(writer.toString());
            if (value.length() > MAX_PAGE_CHARS)
                throw new IOException("第 " + getCurrentPageNo() + " 页文字超过上限");
            extractedChars += value.length();
            if (extractedChars > MAX_TOTAL_CHARS) throw new IOException("所选正文超过 800 万字符上限");
            int index = getCurrentPageNo() - 1 - from;
            if (index >= 0 && index < pages.size()) pages.set(index, value);
            PdfEpubExporter.notify(progress, Math.max(0, index + 1), to - from,
                    getCurrentPageNo() - 1, "解析文字层");
        }
        @Override protected void processTextPosition(TextPosition position) {
            if (++glyphs > 200_000 || (glyphs & 255) == 0 && token.isCancelled())
                throw new PageTooLarge();
            super.processTextPosition(position);
        }
    }
    private static final class PageTooLarge extends RuntimeException { }
    private static final OcrAdapter DEFAULT_OCR = (context, snapshot, page, token) -> {
        Bitmap bitmap = null;
        try {
            bitmap = OcrImageLoader.renderPdfPage(snapshot, page, token).bitmap;
            OcrEngine.Result result = OcrEngine.recognize(context, bitmap, page,
                    OcrEngine.Language.MIXED, OcrEngine.Layout.BODY, token, null);
            return new OcrData(result.text, result.confidence, result.hocr);
        } finally { if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle(); }
    };
    private static List<EpubBook.Heading> loadHeadings(Context context, File source,
            int from, int to) throws IOException {
        List<EpubBook.Heading> result = new ArrayList<>();
        PdfNavigationIndex index = PdfNavigationIndex.load(context, source);
        Set<Integer> seen = new HashSet<>();
        PdfNavigationIndex.Item preceding = null;
        for (PdfNavigationIndex.Item item : index.outline) {
            if (item.page < from && (preceding == null || item.page > preceding.page)) preceding = item;
            if (item.page >= from && item.page < to && seen.add(item.page)
                    && item.title.length() <= 100)
                result.add(new EpubBook.Heading(item.title, item.page));
        }
        if (preceding != null && !seen.contains(from) && preceding.title.length() <= 100)
            result.add(0, new EpubBook.Heading(preceding.title, from));
        return result;
    }
    private static String verifiedSidecar(Context context, Options options, int page,
            String actualHash) throws IOException {
        if (!options.documentId.matches("[0-9a-fA-F-]{36}")
                || !options.libraryHash.matches("[0-9a-fA-F]{64}")) return "";
        return OcrSidecar.loadForPdf(context, options.documentId, page,
                options.libraryHash, actualHash, false);
    }
    private static OcrData cachedOrRecognize(Context context, File snapshot, String hash,
            int page, OcrAdapter adapter, OcrCancellation token) throws IOException {
        File dir = new File(context.getCacheDir(), "pdf-epub-ocr/" + hash);
        File target = new File(dir, "page-" + page + ".txt");
        if (target.isFile() && target.length() <= MAX_PAGE_CHARS * 4L + 128L) {
            try {
                byte[] data = readBounded(target, MAX_PAGE_CHARS * 4 + 128, token);
                String value = new String(data, StandardCharsets.UTF_8);
                String prefix = CACHE_VERSION + hash + "\n" + page + "\n";
                if (value.startsWith(prefix)) {
                    int split = value.indexOf('\n', prefix.length());
                    if (split > 0) try {
                        int confidence = Integer.parseInt(value.substring(prefix.length(), split));
                        String text = value.substring(split + 1);
                        if (confidence >= 0 && confidence <= 100 && text.length() <= MAX_PAGE_CHARS)
                            return new OcrData(text, confidence);
                    } catch (NumberFormatException ignored) { }
                }
            } catch (IOException damaged) { token.throwIfCancelled(); /* Recompute damaged cache. */ }
        }
        token.throwIfCancelled();
        OcrData recognized = adapter.recognize(context, snapshot, page, token);
        token.throwIfCancelled();
        if (recognized == null || recognized.text.length() > MAX_PAGE_CHARS)
            throw new IOException("第 " + (page + 1) + " 页 OCR 结果无效或过长");
        recognized = new OcrData(EpubOcrText.reflowHints(recognized.text, recognized.hocr),
                recognized.confidence);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建 OCR 缓存");
        File temp = File.createTempFile("page-", ".tmp", dir);
        boolean moved = false;
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write((CACHE_VERSION + hash + "\n" + page + "\n" + recognized.confidence + "\n"
                        + recognized.text).getBytes(StandardCharsets.UTF_8));
                out.getFD().sync(); token.throwIfCancelled();
            }
            synchronized (PdfEpubExporter.class) {
                if (target.exists() && !target.delete()) throw new IOException("无法更新 OCR 缓存");
                if (!temp.renameTo(target)) throw new IOException("无法保存 OCR 缓存");
            }
            moved = true;
        } finally { if (!moved) temp.delete(); }
        return recognized;
    }
    private static byte[] readBounded(File file, int limit, OcrCancellation token) throws IOException {
        try (InputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] block = new byte[8192]; int n;
            while ((n = in.read(block)) != -1) {
                token.throwIfCancelled(); if (out.size() + n > limit) throw new IOException("OCR 缓存过大");
                out.write(block, 0, n);
            }
            return out.toByteArray();
        }
    }
    private static String clean(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            int cp = value.codePointAt(i); if (cp > 0xffff) i++;
            if (cp == 9 || cp == 10 || cp == 13 || (cp >= 32 && cp <= 0xd7ff)
                    || (cp >= 0xe000 && cp <= 0xfffd) || (cp >= 0x10000 && cp <= 0x10ffff)) out.appendCodePoint(cp);
        }
        return out.toString().replace("\r\n", "\n").replace('\r', '\n').trim();
    }
    private static int visibleLength(String text) {
        int count = 0; for (int i = 0; i < text.length(); i++) if (!Character.isWhitespace(text.charAt(i))) count++;
        return count;
    }
    private static String sha256(File file, OcrCancellation token) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(file)) {
                byte[] block = new byte[65536]; int n;
                while ((n = in.read(block)) != -1) { token.throwIfCancelled(); digest.update(block, 0, n); }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static boolean within(File root, File file) {
        try { return file.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator); }
        catch (IOException error) { return false; }
    }
    private static void notify(Progress progress, int completed, int total, int page, String stage) {
        if (progress != null) progress.update(completed, total, page, stage);
    }
}
