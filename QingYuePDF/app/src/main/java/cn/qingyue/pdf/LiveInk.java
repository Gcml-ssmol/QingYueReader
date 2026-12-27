package cn.qingyue.pdf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * The stroke currently under the pen. Each new sample finalises exactly one piece of
 * {@link NoteInk} geometry and appends it to the open path chunk; full chunks are sealed and
 * never touched again, so the renderer re-tessellates at most {@link #CHUNK} pieces per frame
 * however long the stroke grows. Coordinates are world units relative to the first sample,
 * matching {@link InkStrokeRenderer.Cache#drawNote}, and the committed stroke is built from the
 * same pieces, so lifting the pen does not change what was drawn.
 */
final class LiveInk {
    static final int CHUNK = 160;
    private double[] points = new double[1024];
    private float[] factors = new float[512];
    private int count;
    private final ArrayList<Path> sealed = new ArrayList<>();
    private final Path tail = new Path();
    private final NoteStrokes.PathSink tailSink = new NoteStrokes.PathSink(tail);
    private Path open;
    private NoteStrokes.PathSink openSink;
    private int openPieces, color, style;
    private float width, minX, minY, maxX, maxY;
    private double originX, originY;
    private boolean active, variable;

    boolean active() { return active; }
    int size() { return count; }
    int color() { return color; }
    int style() { return style; }
    float width() { return width; }
    double originX() { return originX; }
    double originY() { return originY; }
    double lastX() { return points[count * 2 - 2]; }
    double lastY() { return points[count * 2 - 1]; }
    double tailStartX() { return points[Math.max(0,count-2)*2]; }
    double tailStartY() { return points[Math.max(0,count-2)*2+1]; }
    float lastFactor() { return variable ? factors[count - 1] : 1; }
    /** Shading may deepen or lighten while a pencil stroke is written. */
    void setColor(int value) { color = value; }
    double[] points() { return Arrays.copyOf(points, count * 2); }
    /** Width factor per sample, or null for constant-width ink. */
    float[] factors() { return variable ? Arrays.copyOf(factors, count) : null; }

    void begin(double x, double y, float factor, int color, float width, int style, boolean variable) {
        clear();
        active = true; this.color = color; this.width = width; this.style = style; this.variable = variable;
        originX = x; originY = y;
        points[0] = x; points[1] = y; factors[0] = factor; count = 1;
        newChunk();
        minX = minY = maxX = maxY = 0;
    }

    void add(double x, double y, float factor) {
        if (!active) return;
        if (count * 2 == points.length) points = Arrays.copyOf(points, points.length * 2);
        if (count == factors.length) factors = Arrays.copyOf(factors, factors.length * 2);
        points[count * 2] = x; points[count * 2 + 1] = y; factors[count] = factor;
        int k = count++;
        float rx = (float) (x - originX), ry = (float) (y - originY);
        minX = Math.min(minX, rx); minY = Math.min(minY, ry); maxX = Math.max(maxX, rx); maxY = Math.max(maxY, ry);
        NoteInk.piece(openSink, points, variable ? factors : null, width, originX, originY, k, openPieces == 0);
        if (++openPieces >= CHUNK) { sealed.add(open); newChunk(); }
    }

    private void newChunk() { open = new Path(); openSink = new NoteStrokes.PathSink(open); openPieces = 0; }

    void clear() { active = false; count = 0; sealed.clear(); open = null; openSink = null; openPieces = 0; tail.rewind(); }

    /**
     * Caller has translated to the first sample and scaled to world units.
     * {@code predicted} holds x,y pairs relative to the first sample; it is drawn but never stored.
     */
    void draw(Canvas canvas, Paint paint, int displayColor, float[] predicted, int predictedCount) {
        if (!active) return;
        int alpha = displayColor >>> 24;
        boolean ahead = predicted != null && predictedCount > 0;
        float[] f = variable ? factors : null;
        float radius = Math.max(.15f, width * lastFactor() / 2);
        if (count == 1 && !ahead) {
            paint.setColor(displayColor); paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(0, 0, variable ? radius : Math.max(.3f, width / 2), paint);
            return;
        }
        // The end of the stroke is rebuilt every frame: last midpoint to the pen, then the prediction.
        float l = minX, t = minY, r = maxX, b = maxY;
        tail.rewind();
        float x = (float) (lastX() - originX), y = (float) (lastY() - originY);
        if (count >= 2) NoteInk.tail(tailSink, points, f, width, originX, originY, count, true);
        else if (variable) NoteInk.disc(tailSink, x, y, radius);
        else tail.moveTo(x, y);
        for (int i = 0; ahead && i < predictedCount; i++) {
            float px = predicted[i * 2], py = predicted[i * 2 + 1];
            if (variable) { NoteInk.quad(tailSink, x, y, radius, px, py, radius); NoteInk.disc(tailSink, px, py, radius); }
            else tail.lineTo(px, py);
            x = px; y = py;
            l = Math.min(l, px); t = Math.min(t, py); r = Math.max(r, px); b = Math.max(b, py);
        }
        // Chunks and the tail overlap where they meet. Translucent ink is therefore composited
        // once through a layer, exactly as the committed single path will be.
        boolean layered = alpha < 255;
        int saved = 0;
        if (layered) {
            float pad = width * NoteInk.MAX_FACTOR + 2;
            saved = canvas.saveLayerAlpha(l - pad, t - pad, r + pad, b + pad, alpha);
        }
        paint.setColor(layered ? displayColor | 0xff000000 : displayColor);
        paint.setStyle(variable ? Paint.Style.FILL : Paint.Style.STROKE); paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        for (int i = 0; i < sealed.size(); i++) canvas.drawPath(sealed.get(i), paint);
        if (openPieces > 0) canvas.drawPath(open, paint);
        canvas.drawPath(tail, paint);
        if (layered) canvas.restoreToCount(saved);
    }
}
