package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.util.List;

/** Android drawing of note strokes on top of the pure-Java {@link NoteInk} geometry. */
final class NoteStrokes {
    private NoteStrokes() { }

    interface ItemPainter<E extends Exception> {
        void draw(NoteDocument.Item item) throws E;
    }

    /**
     * Images keep their position in the user's stacking order. Between consecutive images,
     * markers go below writing, preserving insertion order within each group. A marker being
     * written belongs to the last group, at the same depth it will have after lift-off.
     */
    static <E extends Exception> void paintPage(List<NoteDocument.Item> items,
            ItemPainter<E> painter, Runnable liveMarker) throws E {
        int groupStart = 0;
        int size = items.size();
        for (int i = 0; i <= size; i++) {
            NoteDocument.Item item = i < size ? items.get(i) : null;
            if (item != null && item.type != NoteDocument.IMAGE) {
                if (isMarker(item)) painter.draw(item);
                continue;
            }
            if (i == size && liveMarker != null) liveMarker.run();
            for (int j = groupStart; j < i; j++) {
                NoteDocument.Item foreground = items.get(j);
                if (!isMarker(foreground)) painter.draw(foreground);
            }
            if (item != null) painter.draw(item);
            groupStart = i + 1;
        }
    }

    private static boolean isMarker(NoteDocument.Item item) {
        return item.type == NoteDocument.STROKE && NoteInk.marker(item.style, item.color);
    }

    /** Adapts an Android path to the ink geometry. */
    static final class PathSink implements NoteInk.Sink {
        private final Path path;
        PathSink(Path path) { this.path = path; }
        @Override public void moveTo(float x, float y) { path.moveTo(x, y); }
        @Override public void lineTo(float x, float y) { path.lineTo(x, y); }
        @Override public void quadTo(float cx, float cy, float x, float y) { path.quadTo(cx, cy, x, y); }
        @Override public void cubicTo(float ax, float ay, float bx, float by, float x, float y) { path.cubicTo(ax, ay, bx, by, x, y); }
        @Override public void close() { path.close(); }
    }

    /** Standalone path of a multi-point stroke in its own coordinates, for previews and export. */
    static Path path(double[] points, float[] factors, float width) {
        Path path = new Path();
        NoteInk.build(new PathSink(path), points, factors, width, 0, 0);
        return path;
    }

    /**
     * Cached drawing of a multi-point stroke. The caller has translated to the first point and
     * scaled to world units; {@code owner} null means "do not cache" (previews).
     */
    static void draw(InkStrokeRenderer.Cache cache, Canvas canvas, Paint paint, Object owner,
            final double[] points, final float[] factors, int color, final float width) {
        if (factors == null) { cache.drawNote(canvas, paint, owner, points, color, width); return; }
        cache.drawBuilt(canvas, paint, owner, points.length / 2, true,
                path -> NoteInk.build(new PathSink(path), points, factors, width, points[0], points[1]), color, width);
    }
}
