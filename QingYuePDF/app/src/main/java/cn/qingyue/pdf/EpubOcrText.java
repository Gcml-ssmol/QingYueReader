package cn.qingyue.pdf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Restores line indentation from Tesseract word boxes; falls back to its plain text. */
public final class EpubOcrText {
    private EpubOcrText() { }
    public static String reflowHints(String plain, String hocr) {
        if (plain == null) plain = "";
        if (hocr == null || hocr.isEmpty()) return plain;
        OcrHocr.Page page;
        try { page = OcrHocr.parse(hocr); }
        catch (RuntimeException invalid) { return plain; }
        if (page.words.isEmpty()) return plain;
        List<Line> lines = new ArrayList<>(); Line current = null;
        for (OcrHocr.Word word : page.words) {
            if (current == null || word.top > current.bottom - Math.max(2, (current.bottom - current.top) / 3)) {
                current = new Line(word); lines.add(current);
            } else current.add(word);
        }
        if (lines.isEmpty()) return plain;
        List<Integer> lefts = new ArrayList<>(), heights = new ArrayList<>();
        for (Line line : lines) if (line.text.length() >= 5) {
            lefts.add(line.left); heights.add(line.bottom - line.top);
        }
        if (lefts.isEmpty()) return plain;
        Collections.sort(lefts); Collections.sort(heights);
        int normalLeft = lefts.get(Math.max(0, lefts.size() / 4));
        int lineHeight = heights.get(heights.size() / 2);
        StringBuilder output = new StringBuilder();
        for (Line line : lines) {
            if (line.text.length() == 0) continue;
            if (output.length() > 0) output.append('\n');
            if (line.text.length() >= 5 && line.left - normalLeft >= Math.max(8, lineHeight))
                output.append("  ");
            output.append(line.text);
        }
        if (!compact(output.toString()).equals(compact(plain))) return plain;
        return output.toString();
    }
    private static String compact(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) if (!Character.isWhitespace(text.charAt(i)))
            result.append(text.charAt(i));
        return result.toString();
    }
    private static final class Line {
        int left, right, top, bottom; final StringBuilder text = new StringBuilder();
        Line(OcrHocr.Word word) { left=word.left; right=word.right; top=word.top; bottom=word.bottom; text.append(word.text); }
        void add(OcrHocr.Word word) {
            if (text.length() > 0 && space(text.charAt(text.length()-1),word.text.charAt(0))) text.append(' ');
            text.append(word.text); left=Math.min(left,word.left); right=Math.max(right,word.right);
            top=Math.min(top,word.top); bottom=Math.max(bottom,word.bottom);
        }
        private static boolean space(char a, char b) { return a < 128 && b < 128
                && Character.isLetterOrDigit(a) && Character.isLetterOrDigit(b); }
    }
}
