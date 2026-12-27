package cn.qingyue.pdf;

/**
 * Geometry of freehand note ink, shared by the live stroke, the canvas cache, previews and export.
 * A stroke is a chain of pieces: a straight start, one quadratic curve per interior vertex
 * (through the midpoints of its neighbouring segments) and a straight end. Without per-point
 * width factors the pieces form one centre line to be stroked; with them they form a filled
 * outline of discs joined by quads, all wound the same way so a non-zero fill has no holes.
 * Pure Java: JVM-testable.
 */
final class NoteInk {
    /** Stored per stroke. PLAIN is every stroke written before pressure support. */
    static final int PLAIN = 0, PEN = 1, BALLPOINT = 2, PENCIL = 3, MARKER = 4;
    static final float MIN_FACTOR = .05f, MAX_FACTOR = 1.6f;
    private static final float CIRCLE = .55228475f;

    interface Sink {
        void moveTo(float x, float y);
        void lineTo(float x, float y);
        void quadTo(float cx, float cy, float x, float y);
        void cubicTo(float ax, float ay, float bx, float by, float x, float y);
        void close();
    }

    private NoteInk() { }

    static boolean validStyle(int style) { return style >= PLAIN && style <= MARKER; }
    static boolean marker(int style, int color) { return style == MARKER || style == PLAIN && (color >>> 24) == 0x55; }
    static float factor(float[] factors, int index) {
        if (factors == null) return 1;
        float value = factors[index];
        return value != value ? 1 : Math.max(MIN_FACTOR, Math.min(MAX_FACTOR, value));
    }
    /** Largest half width of the stroke, for bounds and culling. */
    static float reach(float width, float[] factors) {
        if (factors == null) return width / 2;
        float most = MIN_FACTOR;
        for (int i = 0; i < factors.length; i++) most = Math.max(most, factor(factors, i));
        return width * most / 2;
    }

    /** Whole stroke relative to (ox, oy). A single point is a dot and emits nothing here. */
    static void build(Sink sink, double[] p, float[] factors, float width, double ox, double oy) {
        int n = p.length / 2;
        for (int k = 1; k < n; k++) piece(sink, p, factors, width, ox, oy, k, k == 1);
        if (n >= 2) tail(sink, p, factors, width, ox, oy, n, false);
    }

    /**
     * Emits the piece that becomes final once vertex {@code k} (k &gt;= 1) exists.
     * {@code start} begins a new contour for centre lines, as a new path chunk must.
     */
    static void piece(Sink sink, double[] p, float[] factors, float width, double ox, double oy, int k, boolean start) {
        float bx = (float) ((p[k * 2 - 2] + p[k * 2]) / 2 - ox), by = (float) ((p[k * 2 - 1] + p[k * 2 + 1]) / 2 - oy);
        float cx = (float) (p[k * 2 - 2] - ox), cy = (float) (p[k * 2 - 1] - oy);
        if (factors == null) {
            if (k == 1) { if (start) sink.moveTo(cx, cy); sink.lineTo(bx, by); return; }
            if (start) sink.moveTo((float) ((p[k * 2 - 4] + p[k * 2 - 2]) / 2 - ox), (float) ((p[k * 2 - 3] + p[k * 2 - 1]) / 2 - oy));
            sink.quadTo(cx, cy, bx, by);
            return;
        }
        float cr = width * factor(factors, k - 1) / 2, br = (cr + width * factor(factors, k) / 2) / 2;
        if (k == 1) { disc(sink, cx, cy, cr); quad(sink, cx, cy, cr, bx, by, br); disc(sink, bx, by, br); return; }
        float ax = (float) ((p[k * 2 - 4] + p[k * 2 - 2]) / 2 - ox), ay = (float) ((p[k * 2 - 3] + p[k * 2 - 1]) / 2 - oy);
        float ar = (width * factor(factors, k - 2) / 2 + cr) / 2;
        float length = (float) (Math.hypot(cx - ax, cy - ay) + Math.hypot(bx - cx, by - cy));
        int steps = Math.max(1, Math.min(12, (int) Math.ceil(length / Math.max(.5f, width * .4f))));
        float px = ax, py = ay, pr = ar;
        for (int s = 1; s <= steps; s++) {
            float t = s / (float) steps, u = 1 - t;
            float x = u * u * ax + 2 * u * t * cx + t * t * bx, y = u * u * ay + 2 * u * t * cy + t * t * by;
            // The radius is pulled toward the vertex's own radius, like the position toward the vertex.
            float r = u * u * ar + 2 * u * t * cr + t * t * br;
            quad(sink, px, py, pr, x, y, r); disc(sink, x, y, r);
            px = x; py = y; pr = r;
        }
    }

    /** Straight end from the last midpoint to the last vertex; {@code start} as in {@link #piece}. */
    static void tail(Sink sink, double[] p, float[] factors, float width, double ox, double oy, int n, boolean start) {
        if (n < 2) return;
        float ax = (float) ((p[n * 2 - 4] + p[n * 2 - 2]) / 2 - ox), ay = (float) ((p[n * 2 - 3] + p[n * 2 - 1]) / 2 - oy);
        float bx = (float) (p[n * 2 - 2] - ox), by = (float) (p[n * 2 - 1] - oy);
        if (factors == null) { if (start) sink.moveTo(ax, ay); sink.lineTo(bx, by); return; }
        float br = width * factor(factors, n - 1) / 2, ar = (width * factor(factors, n - 2) / 2 + br) / 2;
        if (start) disc(sink, ax, ay, ar);
        quad(sink, ax, ay, ar, bx, by, br); disc(sink, bx, by, br);
    }

    static void disc(Sink sink, float x, float y, float r) {
        float k = r * CIRCLE;
        sink.moveTo(x + r, y);
        sink.cubicTo(x + r, y + k, x + k, y + r, x, y + r);
        sink.cubicTo(x - k, y + r, x - r, y + k, x - r, y);
        sink.cubicTo(x - r, y - k, x - k, y - r, x, y - r);
        sink.cubicTo(x + k, y - r, x + r, y - k, x + r, y);
        sink.close();
    }

    /** Same winding as {@link #disc} for every direction of travel. */
    static void quad(Sink sink, float ax, float ay, float ar, float bx, float by, float br) {
        float dx = bx - ax, dy = by - ay, length = (float) Math.hypot(dx, dy);
        if (!(length > 0)) return;
        float nx = -dy / length, ny = dx / length;
        sink.moveTo(ax - nx * ar, ay - ny * ar); sink.lineTo(bx - nx * br, by - ny * br);
        sink.lineTo(bx + nx * br, by + ny * br); sink.lineTo(ax + nx * ar, ay + ny * ar);
        sink.close();
    }
}
