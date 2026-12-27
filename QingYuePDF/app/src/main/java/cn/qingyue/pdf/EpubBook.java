package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Bounded, conservative novel reflow independent of Android and PDFBox. */
public final class EpubBook {
    public static final class Heading {
        public final String title; public final int sourcePage;
        public Heading(String title, int sourcePage) { this.title = title; this.sourcePage = sourcePage; }
    }
    public static final class Chapter {
        public final String title;
        public final int sourcePage;
        public final List<String> paragraphs;
        Chapter(String title, int sourcePage, List<String> paragraphs) {
            this.title = title; this.sourcePage = sourcePage;
            this.paragraphs = Collections.unmodifiableList(new ArrayList<>(paragraphs));
        }
    }
    private static final Pattern CHAPTER = Pattern.compile("^(?:第[零〇一二三四五六七八九十百千万两0-9０-９]+[章节回卷部篇集]|(?:序章|楔子|尾声|后记|番外))(?:[ 　:：·.、\\-—].{0,35}|.{0,20})?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_NUMBER = Pattern.compile("^[\\-—·• ]*[0-9０-９一二三四五六七八九十百千万]+[\\-—·• ]*$");
    private static final int MAX_CHARS = 8_000_000;
    private final String title;
    private final String author;
    private final List<Chapter> chapters;
    private final int characters;

    private EpubBook(String title, String author, List<Chapter> chapters, int characters) {
        this.title = title; this.author = author;
        this.chapters = Collections.unmodifiableList(chapters); this.characters = characters;
    }
    public String title() { return title; }
    public String author() { return author; }
    public List<Chapter> chapters() { return chapters; }
    public int characters() { return characters; }

    /** Page order is the supplied order; empty pages are retained in the caller's report. */
    public static EpubBook fromPages(String title, String author, List<String> pageTexts,
            int firstSourcePage) {
        return fromPages(title, author, pageTexts, firstSourcePage, Collections.<Heading>emptyList());
    }
    public static EpubBook fromPages(String title, String author, List<String> pageTexts,
            int firstSourcePage, List<Heading> headings) {
        if (pageTexts == null || pageTexts.isEmpty()) throw new IllegalArgumentException("没有页面");
        Map<String, Integer> edgeFrequency = new HashMap<>();
        for (String page : pageTexts) {
            List<String> lines = lines(page);
            if (!lines.isEmpty()) {
                count(edgeFrequency, lines.get(0));
                if (lines.size() > 1) count(edgeFrequency, lines.get(lines.size() - 1));
            }
        }
        List<Chapter> result = new ArrayList<>();
        List<String> paragraphs = new ArrayList<>();
        String chapterTitle = safe(title);
        int chapterPage = firstSourcePage, total = 0;
        StringBuilder pending = new StringBuilder();
        Map<Integer, String> outline = new HashMap<>();
        if (headings != null) for (Heading heading : headings)
            if (heading != null && heading.title != null && !heading.title.trim().isEmpty()
                    && heading.sourcePage >= firstSourcePage && heading.sourcePage < firstSourcePage + pageTexts.size())
                outline.put(heading.sourcePage, heading.title.trim());
        for (int p = 0; p < pageTexts.size(); p++) {
            int sourcePage = firstSourcePage + p;
            String bookmark = outline.get(sourcePage);
            if (bookmark != null) {
                flush(pending, paragraphs);
                if (!paragraphs.isEmpty()) result.add(new Chapter(chapterTitle, chapterPage, paragraphs));
                paragraphs = new ArrayList<>(); chapterTitle = bookmark; chapterPage = sourcePage;
            }
            List<String> lines = lines(pageTexts.get(p));
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                boolean indented = line.startsWith("  "); line = line.trim();
                if ((i == 0 || i == lines.size() - 1) && isFurniture(line,
                        i == lines.size() - 1 && lines.size() > 1,
                        edgeFrequency, pageTexts.size())) continue;
                if (line.isEmpty()) { flush(pending, paragraphs); continue; }
                if (bookmark != null && sameTitle(line, bookmark)) continue;
                if (outline.isEmpty() && isChapter(line)) {
                    flush(pending, paragraphs);
                    if (!paragraphs.isEmpty()) result.add(new Chapter(chapterTitle, chapterPage, paragraphs));
                    paragraphs = new ArrayList<>(); chapterTitle = line; chapterPage = firstSourcePage + p;
                    continue;
                }
                if (pending.length() > 0 && startsParagraph(line, indented)) flush(pending, paragraphs);
                if (pending.length() > 0 && needsSpace(pending.charAt(pending.length() - 1), line.charAt(0))) pending.append(' ');
                pending.append(line);
                total += line.length();
                if (total > MAX_CHARS) throw new IllegalArgumentException("正文超过 800 万字符上限");
                if (endsSentence(line.charAt(line.length() - 1))) flush(pending, paragraphs);
                if (pending.length() > 10000) flush(pending, paragraphs);
            }
            // A terminal sentence remains separate; an unfinished line may continue on next page.
            if (pending.length() > 0 && endsSentence(pending.charAt(pending.length() - 1))) flush(pending, paragraphs);
        }
        flush(pending, paragraphs);
        if (!paragraphs.isEmpty()) result.add(new Chapter(chapterTitle, chapterPage, paragraphs));
        if (result.isEmpty()) throw new IllegalArgumentException("所选页面没有可重排的文字");
        return new EpubBook(safe(title), author == null ? "" : author.trim(), result, total);
    }
    private static List<String> lines(String source) {
        String value = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        String[] raw = value.split("\n", -1); List<String> lines = new ArrayList<>();
        for (String line : raw) {
            String normalized = line.replace('\u3000', ' ');
            boolean indented = normalized.startsWith("  ");
            lines.add((indented ? "  " : "") + normalized.trim());
        }
        return lines;
    }
    private static void count(Map<String,Integer> frequencies, String line) {
        if (!line.isEmpty() && line.length() < 80) frequencies.put(line, frequencies.containsKey(line) ? frequencies.get(line) + 1 : 1);
    }
    private static boolean isFurniture(String line, boolean bottom, Map<String,Integer> frequencies, int pages) {
        if (line.isEmpty()) return false;
        if (PAGE_NUMBER.matcher(line).matches()) return bottom;
        Integer n = frequencies.get(line);
        return pages >= 3 && n != null && n >= Math.max(3, pages / 3)
                && !isChapter(line) && !endsSentence(line.charAt(line.length() - 1));
    }
    private static boolean isChapter(String line) {
        return line.length() <= 42 && (CHAPTER.matcher(line).matches()
                || line.matches("^[一二三四五六七八九十百千万]+[、.．].{1,35}$")
                || line.matches("^.{1,12}之章(?:[ 　:：].{0,24})?$"));
    }
    private static boolean sameTitle(String line, String title) {
        String a = line.replaceAll("\\s+", ""), b = title.replaceAll("\\s+", "");
        return a.length() >= 3 && (a.equals(b) || (a.length() >= 4 && b.contains(a)));
    }
    private static boolean startsParagraph(String line, boolean indented) {
        return indented || line.startsWith("“") || line.startsWith("\"") || line.startsWith("「");
    }
    private static boolean endsSentence(char c) { return "。！？.!?…”」』\"".indexOf(c) >= 0; }
    private static boolean needsSpace(char a, char b) {
        return Character.isLetterOrDigit(a) && Character.isLetterOrDigit(b)
                && a < 128 && b < 128;
    }
    private static void flush(StringBuilder pending, List<String> paragraphs) {
        if (pending.length() > 0) { paragraphs.add(pending.toString()); pending.setLength(0); }
    }
    private static String safe(String value) { return value == null || value.trim().isEmpty() ? "未命名" : value.trim(); }
}
