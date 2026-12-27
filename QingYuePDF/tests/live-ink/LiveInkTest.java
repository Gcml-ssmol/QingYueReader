package cn.qingyue.pdf;

/** JVM regression for ink geometry, smoothing, pen characters, shape recognition, the v4 note format and the fallback predictor. */
public final class LiveInkTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        inkGeometry();
        smoothing();
        penCharacters();
        shapes();
        fileFormat();
        straightLinePredictsAhead();
        cornerAndStopPredictNothing();
        slowingShortensPrediction();
        staleAndSparseSamplesPredictNothing();
        System.out.println("LiveInkTest PASS (" + checks + " checks)");
    }

    /** Records geometry calls so incremental and whole-stroke construction can be compared. */
    static final class Log implements NoteInk.Sink {
        final StringBuilder text = new StringBuilder(); int contours; float lastX, lastY;
        public void moveTo(float x, float y) { text.append('M').append(x).append(',').append(y); contours++; lastX = x; lastY = y; }
        public void lineTo(float x, float y) { text.append('L').append(x).append(',').append(y); lastX = x; lastY = y; }
        public void quadTo(float a, float b, float x, float y) { text.append('Q').append(a).append(',').append(b).append(',').append(x).append(',').append(y); lastX = x; lastY = y; }
        public void cubicTo(float a, float b, float c, float d, float x, float y) { text.append('C').append(x).append(',').append(y); }
        public void close() { text.append('Z'); }
    }

    private static void inkGeometry() {
        check(NoteInk.PLAIN == NoteDocument.STYLE_PLAIN && NoteInk.PEN == NoteDocument.STYLE_PEN && NoteInk.BALLPOINT == NoteDocument.STYLE_BALLPOINT
                && NoteInk.PENCIL == NoteDocument.STYLE_PENCIL && NoteInk.MARKER == NoteDocument.STYLE_MARKER, "style values match the stored format");
        check(NoteInk.MIN_FACTOR == NoteDocument.MIN_FACTOR && NoteInk.MAX_FACTOR == NoteDocument.MAX_FACTOR, "factor limits match the stored format");
        double[] p = {10, 10, 20, 12, 30, 30, 44, 31, 50, 50};
        for (float[] factors : new float[][]{null, {.5f, .8f, 1.2f, .9f, .3f}}) {
            Log whole = new Log(), stepwise = new Log();
            NoteInk.build(whole, p, factors, 4, 10, 10);
            for (int k = 1; k < 5; k++) NoteInk.piece(stepwise, p, factors, 4, 10, 10, k, k == 1);
            NoteInk.tail(stepwise, p, factors, 4, 10, 10, 5, false);
            check(whole.text.toString().equals(stepwise.text.toString()), "sample-by-sample pieces equal the whole stroke");
            if (factors == null) {
                check(whole.contours == 1 && whole.text.indexOf("Q") > 0, "constant-width ink is one curved centre line");
                check(whole.lastX == 40 && whole.lastY == 40, "the centre line ends on the last vertex");
            } else check(whole.contours > 10 && whole.text.indexOf("Z") > 0, "pressure ink is a filled outline of closed contours");
        }
        // Every outline contour must wind the same way, or a non-zero fill would punch holes.
        final double[] area = new double[1]; final int[] signs = new int[2];
        NoteInk.Sink winding = new NoteInk.Sink() {
            float sx, sy, x, y; double sum;
            public void moveTo(float nx, float ny) { sx = x = nx; sy = y = ny; sum = 0; }
            public void lineTo(float nx, float ny) { sum += (double) x * ny - (double) nx * y; x = nx; y = ny; }
            public void quadTo(float a, float b, float nx, float ny) { lineTo(a, b); lineTo(nx, ny); }
            public void cubicTo(float a, float b, float c, float d, float nx, float ny) { lineTo(a, b); lineTo(c, d); lineTo(nx, ny); }
            public void close() { lineTo(sx, sy); if (Math.abs(sum) > 1e-6) signs[sum > 0 ? 0 : 1]++; area[0] += sum; }
        };
        double[] loop = new double[80];
        for (int i = 0; i < 40; i++) { loop[i * 2] = 100 + 60 * Math.cos(i * .33); loop[i * 2 + 1] = 100 + 40 * Math.sin(i * .5); }
        float[] loopFactors = new float[40];
        for (int i = 0; i < 40; i++) loopFactors[i] = .3f + (i % 7) * .15f;
        NoteInk.build(winding, loop, loopFactors, 6, 0, 0);
        check(signs[0] > 50 && signs[1] == 0 || signs[1] > 50 && signs[0] == 0, "all contours share one winding: " + signs[0] + "/" + signs[1]);
        check(NoteInk.reach(4, new float[]{.5f, 1.5f, Float.NaN}) == 3f && NoteInk.reach(4, null) == 2f, "reach uses the widest point");
        check(NoteInk.marker(NoteInk.MARKER, 0xff000000) && NoteInk.marker(NoteInk.PLAIN, 0x55ffcc00) && !NoteInk.marker(NoteInk.PENCIL, 0x55ffcc00), "marker detection covers old and new ink");
    }

    private static void smoothing() {
        OneEuroFilter still = new OneEuroFilter(2.0, .05, 1.0);
        double spread = 0;
        for (int i = 0; i < 240; i++) { // one second of ±1 px tremor around a resting pen
            still.filter(1000 + i * 4, 100 + (i % 2 == 0 ? 1 : -1), 200 + (i % 3 == 0 ? 1 : -1));
            if (i > 60) spread = Math.max(spread, Math.hypot(still.x() - 100, still.y() - 200));
        }
        check(spread < .45, "slow jitter is damped, residual " + spread);
        OneEuroFilter fast = new OneEuroFilter(2.0, .05, 1.0);
        double lag = 0;
        for (int i = 0; i < 120; i++) { fast.filter(1000 + i * 4, i * 8, 0); if (i > 30) lag = Math.max(lag, i * 8 - fast.x()); } // 2000 px/s
        check(lag < 6, "fast strokes do not trail, lag " + lag);
        fast.filter(5000, 900, 900);
        check(fast.x() == 900 && fast.y() == 900, "a pause restarts from the new position");
        fast.reset(); fast.filter(6000, 5, 6);
        check(fast.x() == 5 && fast.y() == 6, "the first sample passes through");
        fast.filter(6000, 7, 6);
        check(fast.x() > 5 && fast.x() <= 7, "equal timestamps are tolerated");
    }

    private static void penCharacters() {
        float tiltUpright = 0, flat = (float) (Math.PI / 2);
        PenDynamics pen = new PenDynamics(NoteInk.PEN);
        float light = 0, heavy = 0, quick = 0;
        for (int i = 0; i < 30; i++) light = pen.next(.15f, true, tiltUpright, .3f);
        for (int i = 0; i < 30; i++) heavy = pen.next(.95f, true, tiltUpright, .3f);
        for (int i = 0; i < 30; i++) quick = pen.next(.95f, true, tiltUpright, 3f);
        check(heavy > light * 1.8f, "fountain pen responds strongly to pressure: " + light + " -> " + heavy);
        check(quick < heavy * .7f, "fountain pen thins when fast: " + heavy + " -> " + quick);
        PenDynamics entry = new PenDynamics(NoteInk.PEN);
        float first = entry.next(.6f, true, 0, .5f); float later = 0;
        for (int i = 0; i < 10; i++) later = entry.next(.6f, true, 0, .5f);
        check(first < later, "fountain pen lands lightly");
        float[] stroke = new float[20]; java.util.Arrays.fill(stroke, 1f);
        entry.finish(stroke, 20);
        check(stroke[19] < .4f && stroke[19] < stroke[16] && stroke[16] < stroke[13] && stroke[5] == 1f, "fountain pen tapers only its last points");

        PenDynamics ball = new PenDynamics(NoteInk.BALLPOINT);
        float low = 0, high = 0;
        for (int i = 0; i < 20; i++) low = ball.next(.05f, true, flat, 3f);
        for (int i = 0; i < 20; i++) high = ball.next(1f, true, 0, 0f);
        check(high > low && high - low < .16f && low > .9f && high < 1.1f, "ballpoint is nearly constant: " + low + ".." + high);
        float[] same = {1, 1, 1, 1, 1}; ball.finish(same, 5);
        check(same[4] == 1f, "ballpoint has no taper");

        PenDynamics pencil = new PenDynamics(NoteInk.PENCIL);
        float upright = 0, leaning = 0;
        for (int i = 0; i < 20; i++) upright = pencil.next(.5f, true, 0, 1f);
        for (int i = 0; i < 20; i++) leaning = pencil.next(.5f, true, flat, 1f);
        check(leaning > upright * 1.8f && leaning <= NoteInk.MAX_FACTOR, "pencil widens with tilt: " + upright + " -> " + leaning);
        check(PenDynamics.pencilAlpha(.9f, true, 0) > PenDynamics.pencilAlpha(.2f, true, 0), "pencil darkens with pressure");
        check(PenDynamics.pencilAlpha(.5f, true, 0) > PenDynamics.pencilAlpha(.5f, true, flat), "pencil lightens when laid flat");
        int alpha = PenDynamics.pencilAlpha(Float.NaN, true, Float.NaN);
        check(alpha >= 80 && alpha <= 235, "pencil alpha stays in range for bad input");
        check(new PenDynamics(NoteInk.MARKER).next(.2f, true, 1f, 5f) == 1f && !PenDynamics.variable(NoteInk.MARKER) && PenDynamics.variable(NoteInk.PEN), "marker has one width");
        float finger = new PenDynamics(NoteInk.PEN).next(1f, false, 0, 0);
        check(finger > .5f && finger < 1f, "finger input does not pretend to have pressure");
    }

    private static void shapes() {
        double[] line = new double[60];
        for (int i = 0; i < 30; i++) { line[i * 2] = 100 + i * 8; line[i * 2 + 1] = 200 + i * 3 + (i % 2 == 0 ? 1.5 : -1.5); }
        ShapeSnap.Result result = ShapeSnap.recognise(line, 30, 1);
        check(result != null && result.type == ShapeSnap.LINE && result.points[0] == 100 && result.points[2] == 332, "a wobbly straight stroke becomes a line");
        double[] circle = new double[100];
        for (int i = 0; i < 50; i++) { double a = i * 2 * Math.PI / 48, r = 80 + (i % 3) * 3; circle[i * 2] = 300 + r * Math.cos(a); circle[i * 2 + 1] = 300 + r * Math.sin(a); }
        result = ShapeSnap.recognise(circle, 50, 1);
        check(result != null && result.type == ShapeSnap.ELLIPSE, "a closed round stroke becomes an ellipse");
        check(Math.abs((result.points[2] - result.points[0]) - (result.points[3] - result.points[1])) < 1e-9, "a nearly round one becomes a true circle");
        double[] oval = new double[100];
        for (int i = 0; i < 50; i++) { double a = i * 2 * Math.PI / 49; oval[i * 2] = 300 + 120 * Math.cos(a); oval[i * 2 + 1] = 300 + 50 * Math.sin(a); }
        result = ShapeSnap.recognise(oval, 50, 1);
        check(result != null && result.type == ShapeSnap.ELLIPSE && result.points[2] - result.points[0] > 2 * (result.points[3] - result.points[1]), "an oval stays an oval");
        double[] arc = new double[60];
        for (int i = 0; i < 30; i++) { double a = i * Math.PI / 29; arc[i * 2] = 300 + 80 * Math.cos(a); arc[i * 2 + 1] = 300 + 80 * Math.sin(a); }
        check(ShapeSnap.recognise(arc, 30, 1) == null, "a half circle stays handwriting");
        double[] letter = {0, 0, 10, 30, 20, 60, 30, 30, 40, 0, 50, 30, 60, 60, 70, 30, 80, 0, 90, 30};
        check(ShapeSnap.recognise(letter, 10, 1) == null, "a zigzag stays handwriting");
        double[] spiral = new double[200];
        for (int i = 0; i < 100; i++) { double a = i * 4 * Math.PI / 99; spiral[i * 2] = 300 + 80 * Math.cos(a); spiral[i * 2 + 1] = 300 + 80 * Math.sin(a); }
        check(ShapeSnap.recognise(spiral, 100, 1) == null, "going round twice is not snapped");
        check(ShapeSnap.recognise(line, 5, 1) == null && ShapeSnap.recognise(line, 30, 20) == null, "too short or too small is left alone");
    }

    private static void fileFormat() throws Exception {
        NoteDocument plain = NoteDocument.create("blank", "A4");
        plain.add(new NoteDocument.Item(plain.newId(), NoteDocument.STROKE, 0xff000000, 2, new double[]{10, 10, 40, 40}, ""));
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        NoteDocument.write(bytes, plain);
        check(java.nio.ByteBuffer.wrap(bytes.toByteArray()).getInt(4) == 3, "notes without pressure ink are still written as v3");

        NoteDocument doc = NoteDocument.create("blank", "A4");
        float[] pressures = {.4f, .9f, 1.3f, .6f};
        double[] points = {10, 10, 30, 10, 50, 10, 70, 10};
        doc.add(new NoteDocument.Item(doc.newId(), NoteDocument.STROKE, 0xff112233, 3, points, "", "", pressures, NoteDocument.STYLE_PEN));
        doc.add(new NoteDocument.Item(doc.newId(), NoteDocument.STROKE, 0x55ffcc00, 18, new double[]{10, 50, 90, 50}, "", "", null, NoteDocument.STYLE_MARKER));
        doc.add(new NoteDocument.Item(doc.newId(), NoteDocument.LINE, 0xff000000, 2, new double[]{0, 0, 5, 5}, ""));
        bytes = new java.io.ByteArrayOutputStream();
        NoteDocument.write(bytes, doc);
        check(java.nio.ByteBuffer.wrap(bytes.toByteArray()).getInt(4) == 3, "every primary remains readable by the released v3 app");
        NoteDocument back = NoteDocument.read(new java.io.ByteArrayInputStream(bytes.toByteArray()));
        check(back.items().get(0).pressures == null && back.items().get(0).points.length == points.length, "v3 carries the full stroke without the sidecar");
        java.io.ByteArrayOutputStream ink = new java.io.ByteArrayOutputStream();
        NoteInkFile.write(ink,doc,NoteInkFile.count(doc));
        byte[] damaged = ink.toByteArray(); damaged[damaged.length-1] ^= 1;
        boolean invalid = false;
        try { NoteInkFile.read(new java.io.ByteArrayInputStream(damaged),back); } catch (java.io.IOException expected) { invalid=true; }
        check(invalid && back.items().get(0).pressures == null,"invalid sidecar cannot partially change the primary note");
        NoteInkFile.read(new java.io.ByteArrayInputStream(ink.toByteArray()),back);
        NoteDocument.Item pen = back.items().get(0), marker = back.items().get(1), shape = back.items().get(2);
        check(java.util.Arrays.equals(pen.pressures, pressures) && pen.style == NoteDocument.STYLE_PEN && java.util.Arrays.equals(pen.points, points), "pressure and style survive a round trip");
        check(marker.pressures == null && marker.style == NoteDocument.STYLE_MARKER && shape.style == NoteDocument.STYLE_PLAIN && shape.pressures == null, "items without pressure stay without");

        // Erasing through the middle keeps pressure on both halves and interpolates at the cut.
        java.util.List<NoteDocument.Item> pieces = NoteDocument.eraseSweep(back.items(), 40, 0, 40, 20, 2);
        NoteDocument.Item left = null, right = null;
        for (NoteDocument.Item item : pieces) if (item.id == pen.id) { if (left == null) left = item; else right = item; }
        check(left != null && right != null && left.pressures != null && right.pressures != null, "both erased halves keep pressure");
        check(left.pressures.length == left.points.length / 2 && right.pressures.length == right.points.length / 2, "pressure count follows the cut points");
        float cut = left.pressures[left.pressures.length - 1];
        check(cut > .9f && cut < 1.3f && left.style == NoteDocument.STYLE_PEN, "pressure is interpolated where the eraser cut: " + cut);

        NoteDocument.Item moved = NoteEditorOps.translated(pen, 5, 5), bigger = NoteEditorOps.scaled(pen, 0, 0, 2), tinted = NoteEditorOps.recolored(pen, 0x00ff0000);
        check(java.util.Arrays.equals(moved.pressures, pressures) && java.util.Arrays.equals(bigger.pressures, pressures) && java.util.Arrays.equals(tinted.pressures, pressures), "move, scale and recolour keep pressure");
        check(moved.style == NoteDocument.STYLE_PEN && bigger.width == 6f && tinted.color == 0xffff0000, "transforms keep style and apply their change");
        check(pen.withId(99).id == 99 && java.util.Arrays.equals(pen.withId(99).pressures, pressures), "copies keep pressure");
        check(pen.near(50, 11.9, 0) && !pen.near(50, 12.2, 0), "hit testing reaches as far as the widest pressure point");

        boolean rejected = false;
        try { new NoteDocument.Item(1, NoteDocument.STROKE, 0, 2, points, "", "", new float[]{1, 1}, 0); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "a pressure array of the wrong length is rejected");
        rejected = false;
        try { new NoteDocument.Item(1, NoteDocument.LINE, 0, 2, new double[]{0, 0, 1, 1}, "", "", null, NoteDocument.STYLE_PEN); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "shapes cannot carry a pen style");
        byte[] broken = bytes.toByteArray(); broken[7] = 5;
        rejected = false;
        try { NoteDocument.read(new java.io.ByteArrayInputStream(broken)); } catch (java.io.IOException expected) { rejected = true; }
        check(rejected, "a newer file version is refused, not misread");
    }

    private static void straightLinePredictsAhead() {
        StrokePredictor predictor = new StrokePredictor();
        float[] out = new float[2];
        for (int i = 0; i <= 10; i++) predictor.add(1000 + i * 4, 100 + i * 4, 200); // 1 px/ms to the right
        check(predictor.predict(1041, 12, 60, out), "steady motion is predicted");
        check(out[0] > 140 && out[0] <= 152.01f, "prediction lies ahead within the horizon, got " + out[0]);
        check(Math.abs(out[1] - 200) < .01f, "prediction stays on the line");
        check(predictor.predict(1041, 12, 5, out) && out[0] <= 145.01f, "prediction respects the distance cap");
        predictor.add(900,-100,600);
        predictor.add(1042,Float.NaN,Float.POSITIVE_INFINITY);
        check(predictor.predict(1043,12,5,out)&&out[0]>140&&out[0]<=145.01f,"invalid and stale points are ignored");
    }

    private static void cornerAndStopPredictNothing() {
        StrokePredictor predictor = new StrokePredictor();
        float[] out = new float[2];
        for (int i = 0; i <= 6; i++) predictor.add(1000 + i * 4, 100 + i * 4, 200);
        for (int i = 1; i <= 2; i++) predictor.add(1024 + i * 4, 124, 200 + i * 6); // sharp 90° turn
        check(!predictor.predict(1033, 12, 60, out), "a fresh corner is not extrapolated");
        predictor.reset();
        for (int i = 0; i <= 6; i++) predictor.add(1000 + i * 4, 100 + i * 4, 200);
        for (int i = 1; i <= 4; i++) predictor.add(1024 + i * 4, 124, 200); // pen stops
        check(!predictor.predict(1041, 12, 60, out), "a stopped pen has no tail");
    }

    private static void slowingShortensPrediction() {
        StrokePredictor steady = new StrokePredictor(), slowing = new StrokePredictor();
        float[] a = new float[2], b = new float[2];
        float x = 0;
        for (int i = 0; i <= 10; i++) { steady.add(1000 + i * 4, i * 4, 0); }
        for (int i = 0; i <= 10; i++) { x += i < 7 ? 4 : 1.2f; slowing.add(1000 + i * 4, x, 0); }
        check(steady.predict(1041, 12, 60, a) && slowing.predict(1041, 12, 60, b), "both streams predict");
        check(b[0] - x < (a[0] - 40) * .5f, "deceleration shortens the tail");
    }

    private static void staleAndSparseSamplesPredictNothing() {
        StrokePredictor predictor = new StrokePredictor();
        float[] out = new float[2];
        predictor.add(1000, 0, 0); predictor.add(1004, 4, 0);
        check(!predictor.predict(1005, 12, 60, out), "two samples are not enough");
        for (int i = 2; i <= 10; i++) predictor.add(1000 + i * 4, i * 4, 0);
        check(!predictor.predict(1200, 12, 60, out), "old samples are not extrapolated");
        check(!predictor.predict(1041, 0, 60, out) && !predictor.predict(1041, 12, 0, out), "degenerate limits predict nothing");
        predictor.add(1040, 55, 0); // duplicate timestamp replaces the newest position
        check(predictor.predict(1041, 12, 60, out) && out[0] > 55, "duplicate timestamps do not divide by zero");
    }
}
