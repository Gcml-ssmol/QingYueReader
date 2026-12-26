package cn.qingyue.pdf;

/**
 * Recognises a freehand stroke that was meant as a straight line or an ellipse, for
 * "draw, then hold still" correction. Deliberately strict: anything doubtful stays handwriting.
 * Pure Java: JVM-testable.
 */
final class ShapeSnap {
    static final int HOLD_MS=600,MAX_SAMPLES=8192;
    static final int NONE = 0, LINE = 1, ELLIPSE = 2;
    static final class Result {
        final int type;
        /** LINE: x1,y1,x2,y2. ELLIPSE: left,top,right,bottom. */
        final double[] points;
        Result(int type, double[] points) { this.type = type; this.points = points; }
    }
    private ShapeSnap() { }

    /** @param p x,y pairs. @param unit length of one screen pixel in the units of {@code p}. */
    static Result recognise(double[] p, int count, double unit) {
        if (p == null || count < 8 || count > MAX_SAMPLES || count > p.length/2 || !(unit > 0)) return null;
        double length = 0, l = p[0], t = p[1], r = l, b = t;
        for (int i = 1; i < count; i++) {
            length += Math.hypot(p[i * 2] - p[i * 2 - 2], p[i * 2 + 1] - p[i * 2 - 1]);
            l = Math.min(l, p[i * 2]); r = Math.max(r, p[i * 2]); t = Math.min(t, p[i * 2 + 1]); b = Math.max(b, p[i * 2 + 1]);
        }
        if (length < 48 * unit) return null;
        double x0 = p[0], y0 = p[1], x1 = p[count * 2 - 2], y1 = p[count * 2 - 1], chord = Math.hypot(x1 - x0, y1 - y0);
        if (chord >= length * .93) {
            double worst = 0;
            for (int i = 1; i < count - 1; i++) worst = Math.max(worst, NoteDocument.segmentDistance(p[i * 2], p[i * 2 + 1], x0, y0, x1, y1));
            return worst <= Math.max(3 * unit, chord * .06) ? new Result(LINE, new double[]{x0, y0, x1, y1}) : null;
        }
        double w = r - l, h = b - t;
        if (w < 24 * unit || h < 24 * unit || chord > Math.hypot(w, h) * .28) return null;
        double cx = (l + r) / 2, cy = (t + b) / 2, rx = w / 2, ry = h / 2, squares = 0, sweep = 0;
        double previous = Math.atan2((p[1] - cy) / ry, (p[0] - cx) / rx);
        for (int i = 0; i < count; i++) {
            double nx = (p[i * 2] - cx) / rx, ny = (p[i * 2 + 1] - cy) / ry, radius = Math.hypot(nx, ny);
            if (radius < .7 || radius > 1.3) return null;
            squares += (radius - 1) * (radius - 1);
            double angle = Math.atan2(ny, nx), step = angle - previous;
            if (step > Math.PI) step -= 2 * Math.PI; else if (step < -Math.PI) step += 2 * Math.PI;
            sweep += step; previous = angle;
        }
        if (Math.sqrt(squares / count) > .13 || Math.abs(sweep) < 5.2 || Math.abs(sweep) > 7.6) return null;
        if (Math.abs(w - h) <= Math.max(w, h) * .14) { // Nearly round: make it a true circle.
            double side = (w + h) / 2; l = cx - side / 2; r = cx + side / 2; t = cy - side / 2; b = cy + side / 2;
        }
        return new Result(ELLIPSE, new double[]{l, t, r, b});
    }
}
