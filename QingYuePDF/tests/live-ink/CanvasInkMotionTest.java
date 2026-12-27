package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Drives the production NoteCanvasView through the note-view-qa Android shims. */
public final class CanvasInkMotionTest {
    private static int checks;
    private static long time = 50000;
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }

    static final class Host implements NoteCanvasView.Host {
        int settles;
        public void changed() { }
        public void error(String message) { throw new AssertionError(message); }
        public void viewportSettled() { settles++; }
    }
    static final class Fixture {
        final NoteDocument doc; final Host host = new Host(); final NoteCanvasView view;
        Fixture(String size, int pages) {
            doc = NoteDocument.create("blank", size);
            while (doc.pageCount() < pages) doc.addPage();
            doc.selectPage(0);
            view = new NoteCanvasView(new Context(), doc, "qa", host);
            view.layout(0, 0, 800, 600);
            view.setTwoFingerUndoEnabled(false);
        }
        double number(String name) throws Exception { Field f = NoteCanvasView.class.getDeclaredField(name); f.setAccessible(true); return f.getDouble(view); }
        Object object(String name) throws Exception { Field f = NoteCanvasView.class.getDeclaredField(name); f.setAccessible(true); return f.get(view); }
    }
    private static MotionEvent event(int action, int tool, float x, float y, long step) {
        time += step; SystemClock.now = time;
        return new MotionEvent(action, 0, time, new int[]{3}, new int[]{tool}, new float[]{x}, new float[]{y});
    }
    private static int paths(Canvas canvas) { int n = 0; for (Canvas.Command c : canvas.commands) if (c.kind.equals("path")) n++; return n; }

    public static void main(String[] args) throws Exception {
        longStrokeAppends();
        slowStrokeKeepsItsSamples();
        translucentInkCompositesOnce();
        shapesStillPreview();
        pressureAndCharacters();
        markerLiesUnderInk();
        markerOnScannedPage();
        sideButtonErases();
        holdSnapsToShapes();
        flingCoastsAndStops();
        pagedSlide();
        System.out.println("CanvasInkMotionTest PASS (" + checks + " checks)");
    }

    private static void longStrokeAppends() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        f.view.setTool("pen", 0xff112233, 2, true);
        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 2, 100, 300, 4));
        int samples = 4000;
        for (int i = 1; i <= samples; i++) f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 2, 100 + (i % 600), 300 + (i / 600) * 3 + (i % 2), 4));
        check(f.view.unbufferedRequests == 1, "unbuffered dispatch is requested exactly once per stroke, got " + f.view.unbufferedRequests);
        check(f.doc.items().isEmpty(), "nothing is committed while the pen is down");
        Canvas during = new Canvas();
        f.view.draw(during);
        int chunks = paths(during);
        check(chunks >= 2 && chunks <= samples / LiveInk.CHUNK + 3, "live stroke is drawn as bounded chunks, got " + chunks);
        check(during.layers == 0, "opaque ink needs no layer");
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 2, 100 + (samples % 600), 300 + (samples / 600) * 3, 4));
        List<NoteDocument.Item> items = f.doc.items();
        check(items.size() == 1 && items.get(0).type == NoteDocument.STROKE, "one stroke is committed on lift");
        NoteDocument.Item stroke = items.get(0);
        check(stroke.points.length / 2 > samples * 9 / 10 && stroke.points.length / 2 <= samples + 2, "samples are retained, got " + stroke.points.length / 2);
        check(stroke.color == 0xff112233 && stroke.width == 2f, "ink colour and width are stored");
        Canvas after = new Canvas();
        f.view.draw(after);
        check(paths(after) == 1, "the committed stroke is one cached path again");
    }

    private static void slowStrokeKeepsItsSamples() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        f.view.setTool("pen", 0xff000000, 2, true);
        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 2, 200, 200, 4));
        // 0.3 px per sample: slower than the 0.7 px spacing filter between consecutive samples.
        for (int i = 1; i <= 400; i++) f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 2, 200 + i * .3f, 200, 4));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 2, 320, 200, 4));
        NoteDocument.Item stroke = f.doc.items().get(0);
        double zoom = f.number("zoom");
        double length = (stroke.points[stroke.points.length - 2] - stroke.points[0]) * zoom;
        check(stroke.points.length / 2 > 100, "a slow stroke keeps its path, got " + stroke.points.length / 2 + " points");
        check(Math.abs(length - 120) < 1.5, "a slow stroke spans what was drawn, got " + length);
    }

    private static void translucentInkCompositesOnce() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        f.view.setTool("pencil", 0xff334455, 2, true);
        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 2, 100, 100, 4));
        for (int i = 1; i <= LiveInk.CHUNK * 2 + 10; i++) f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 2, 100 + i, 100, 4));
        Canvas during = new Canvas();
        f.view.draw(during);
        check(during.layers == 1, "translucent multi-chunk ink is blended through one layer");
        for (Canvas.Command c : during.commands) if (c.kind.equals("path")) check((c.color >>> 24) == 0xff, "chunks inside the layer are opaque");
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 2, 100 + LiveInk.CHUNK * 2 + 10, 100, 4));
        NoteDocument.Item pencil = f.doc.items().get(0);
        int alpha = pencil.color >>> 24;
        check(alpha >= 80 && alpha <= 235 && (pencil.color & 0xffffff) == 0x334455, "pencil stores translucent ink in its colour, alpha " + alpha);
        check(pencil.style == NoteDocument.STYLE_PENCIL && pencil.pressures != null, "pencil strokes carry style and width factors");
        check(PencilGrain.applied > 0, "pencil ink is drawn with grain");
    }

    private static void shapesStillPreview() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        f.view.setTool("line", 0xff000000, 2, true);
        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 2, 100, 100, 4));
        f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 2, 300, 250, 4));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 2, 300, 250, 4));
        NoteDocument.Item line = f.doc.items().get(0);
        check(line.type == NoteDocument.LINE && line.points.length == 4, "shape tools still commit two points");
    }

    private static MotionEvent pen(int action, float x, float y, float pressure, float tilt) {
        MotionEvent e = event(action, 2, x, y, 4); e.pressure = pressure; e.tilt = tilt; return e;
    }
    private static NoteDocument.Item write(Fixture f, String tool, float pressure, float tilt, float step) {
        f.view.setTool(tool, 0xff203040, 4, true);
        time += 400;
        f.view.onTouchEvent(pen(MotionEvent.ACTION_DOWN, 100, 100, pressure, tilt));
        for (int i = 1; i <= 60; i++) f.view.onTouchEvent(pen(MotionEvent.ACTION_MOVE, 100 + i * step, 100 + i, pressure, tilt));
        f.view.onTouchEvent(pen(MotionEvent.ACTION_UP, 100 + 60 * step, 160, 0, tilt));
        List<NoteDocument.Item> items = f.doc.items();
        return items.get(items.size() - 1);
    }
    private static float middle(NoteDocument.Item item) { return item.pressures[item.pressures.length / 2]; }

    private static void pressureAndCharacters() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        NoteDocument.Item soft = write(f, "pen", .15f, 0, 3), hard = write(f, "pen", .95f, 0, 3);
        check(soft.style == NoteDocument.STYLE_PEN && soft.pressures != null && soft.pressures.length == soft.points.length / 2, "pen strokes store one width factor per point");
        check(middle(hard) > middle(soft) * 1.7f, "pen width follows pressure: " + middle(soft) + " -> " + middle(hard));
        check(hard.pressures[hard.pressures.length - 1] < middle(hard) * .6f, "pen stroke tapers at lift-off");
        NoteDocument.Item slow = write(f, "pen", .7f, 0, .8f), fast = write(f, "pen", .7f, 0, 9);
        check(middle(fast) < middle(slow) * .85f, "pen thins with speed: " + middle(slow) + " -> " + middle(fast));
        NoteDocument.Item ballLight = write(f, "ballpoint", .1f, 0, 3), ballHeavy = write(f, "ballpoint", 1f, 0, 3);
        check(ballLight.style == NoteDocument.STYLE_BALLPOINT && Math.abs(middle(ballHeavy) - middle(ballLight)) < .16f && middle(ballLight) > .9f, "ballpoint stays nearly constant");
        check(ballHeavy.pressures[ballHeavy.pressures.length - 1] > .9f, "ballpoint does not taper");
        NoteDocument.Item upright = write(f, "pencil", .5f, 0, 3), leaning = write(f, "pencil", .5f, 1.4f, 3);
        check(middle(leaning) > middle(upright) * 1.6f, "pencil widens when tilted");
        check((leaning.color >>> 24) < (upright.color >>> 24), "pencil is lighter when tilted");
        NoteDocument.Item marker = write(f, "marker", .5f, 0, 3);
        check(marker.style == NoteDocument.STYLE_MARKER && marker.pressures == null && (marker.color >>> 24) == 0x55, "marker keeps one width and its stored alpha");
        // Finger input has no pressure channel worth trusting.
        f.view.setTool("pen", 0xff000000, 4, false);
        time += PalmGuard.PEN_NEAR_MS + 1;
        int beforeFinger = f.doc.items().size();
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 1, 300, 300, 8));
        for (int i = 1; i <= 30; i++) f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 1, 300 + i * 3, 300, 8));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 1, 390, 300, 8));
        check(f.doc.items().size() == beforeFinger + 1, "the intended finger stroke was recorded");
        NoteDocument.Item finger = f.doc.items().get(beforeFinger);
        check(finger.pressures != null && middle(finger) > .5f && middle(finger) < 1.1f, "finger strokes get a sensible width");
        Canvas canvas = new Canvas();
        f.view.draw(canvas);
        check(paths(canvas) == f.doc.items().size(), "every committed stroke draws as one cached path");
    }

    private static void markerLiesUnderInk() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        NoteDocument.Item ink = write(f, "ballpoint", .5f, 0, 3);
        NoteDocument.Item marker = write(f, "marker", .5f, 0, 3);
        check(f.doc.items().indexOf(marker) > f.doc.items().indexOf(ink), "the marker was written last");
        Canvas canvas = new Canvas();
        f.view.draw(canvas);
        int first = -1, second = -1;
        for (Canvas.Command c : canvas.commands) if (c.kind.equals("path")) { if (first == -1) first = c.color; else if (second == -1) second = c.color; }
        check(first == marker.color && second == ink.color, "the highlighter is painted before the ink it covers");
    }

    private static void markerOnScannedPage() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        double[] line = {-12, -12, 12, 12};
        int blue = 0xff224488, black = 0xff001122, oldMarker = 0x55cc0033, yellow = 0x55ffcc00;
        f.doc.add(new NoteDocument.Item(f.doc.newId(), NoteDocument.STROKE, blue, 3, line, ""));
        f.doc.add(new NoteDocument.Item(f.doc.newId(), NoteDocument.STROKE, oldMarker, 6, line, ""));
        double[] bounds = {-100, -100, 100, 100};
        f.doc.add(new NoteDocument.Item(f.doc.newId(), NoteDocument.IMAGE, -1, 1, bounds, "scan.png"));
        NoteImageCache cache = (NoteImageCache) f.object("images");
        cache.remember("scan.png",new Bitmap(),256);
        f.doc.add(new NoteDocument.Item(f.doc.newId(), NoteDocument.STROKE, black, 3, line, ""));
        List<Integer> expected = Arrays.asList(oldMarker, blue, 0, yellow, black);

        f.view.setTool("marker", yellow, 8, true);
        time += 400;
        f.view.onTouchEvent(pen(MotionEvent.ACTION_DOWN, 400, 300, .6f, 0));
        check(visibleInkAndImages(f).equals(expected), "a live highlight overlays its scan and stays below handwriting");
        f.view.onTouchEvent(pen(MotionEvent.ACTION_UP, 400, 300, 0, 0));
        check(visibleInkAndImages(f).equals(expected), "lifting the pen preserves opacity and stacking");

        f.doc.add(new NoteDocument.Item(f.doc.newId(), NoteDocument.IMAGE, -1, 1, bounds, "cover.png"));
        cache.remember("cover.png",new Bitmap(),256);
        List<Integer> withCover = new ArrayList<>(expected);
        withCover.add(0);
        check(visibleInkAndImages(f).equals(withCover), "a later opaque image still covers older marks");
    }

    private static List<Integer> visibleInkAndImages(Fixture fixture) {
        Canvas canvas = new Canvas();
        fixture.view.draw(canvas);
        List<Integer> result = new ArrayList<>();
        for (Canvas.Command command : canvas.commands) {
            if (command.kind.equals("bitmap")) result.add(0);
            if (command.kind.equals("circle") || command.kind.equals("path")) result.add(command.color);
        }
        return result;
    }

    private static void sideButtonErases() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        NoteDocument.Item ink = write(f, "pen", .6f, 0, 3);
        f.view.setEraserSize(24);
        time += 400;
        MotionEvent hover = pen(MotionEvent.ACTION_HOVER_MOVE, 190, 130, 0, 0); hover.buttons = MotionEvent.BUTTON_STYLUS_PRIMARY;
        f.view.onHoverEvent(hover);
        Canvas hovering = new Canvas();
        f.view.draw(hovering);
        boolean ring = false;
        for (Canvas.Command c : hovering.commands) if (c.kind.equals("circle") && Math.abs(c.x - 190) < .01 && Math.abs(c.y - 130) < .01) ring = true;
        check(ring, "the eraser shows its reach while hovering with the side button held");
        MotionEvent down = pen(MotionEvent.ACTION_DOWN, 190, 100, .5f, 0); down.buttons = MotionEvent.BUTTON_STYLUS_PRIMARY;
        f.view.onTouchEvent(down);
        MotionEvent across = pen(MotionEvent.ACTION_MOVE, 190, 170, .5f, 0); across.buttons = MotionEvent.BUTTON_STYLUS_PRIMARY;
        f.view.onTouchEvent(across);
        f.view.onTouchEvent(pen(MotionEvent.ACTION_UP, 190, 170, 0, 0));
        check(f.doc.items().size() == 2, "holding the side button erases through the stroke instead of writing, items=" + f.doc.items().size());
        for (NoteDocument.Item piece : f.doc.items()) check(piece.style == NoteDocument.STYLE_PEN && piece.pressures != null, "erased pieces remain pressure ink");
        NoteDocument.Item again = write(f, "pen", .6f, 0, 3);
        check(again.type == NoteDocument.STROKE && f.doc.items().size() == 3, "without the button the pen writes again");
    }

    private static void holdSnapsToShapes() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        f.view.setTool("pen", 0xff000000, 3, true);
        time += 400;
        f.view.onTouchEvent(pen(MotionEvent.ACTION_DOWN, 100, 200, .6f, 0));
        for (int i = 1; i <= 50; i++) f.view.onTouchEvent(pen(MotionEvent.ACTION_MOVE, 100 + i * 6, 200 + (i % 2 == 0 ? 1 : -1), .6f, 0));
        check(!f.view.delayedCallbacks.isEmpty(), "writing arms the hold timer");
        f.view.runDelayed();
        check(f.view.haptics == 1, "snapping gives a haptic tick");
        f.view.onTouchEvent(pen(MotionEvent.ACTION_MOVE, 400, 260, .6f, 0));
        f.view.onTouchEvent(pen(MotionEvent.ACTION_UP, 400, 260, 0, 0));
        NoteDocument.Item line = f.doc.items().get(0);
        check(f.doc.items().size() == 1 && line.type == NoteDocument.LINE && line.pressures == null, "a held straight stroke is committed as a line");
        double zoom = f.number("zoom");
        check(Math.abs((line.points[2] - line.points[0]) * zoom - 300) < 2 && Math.abs((line.points[3] - line.points[1]) * zoom - 60) < 2, "after snapping, the line's end follows the pen");

        time += 400;
        f.view.onTouchEvent(pen(MotionEvent.ACTION_DOWN, 500, 300, .6f, 0));
        for (int i = 1; i <= 64; i++) { double a = i * 2 * Math.PI / 62; f.view.onTouchEvent(pen(MotionEvent.ACTION_MOVE, (float) (400 + 100 * Math.cos(a)), (float) (300 + 100 * Math.sin(a)), .6f, 0)); }
        f.view.runDelayed();
        f.view.onTouchEvent(pen(MotionEvent.ACTION_UP, 500, 310, 0, 0));
        NoteDocument.Item circle = f.doc.items().get(1);
        check(circle.type == NoteDocument.CIRCLE, "a held closed round stroke is committed as a circle");

        time += 400;
        f.view.onTouchEvent(pen(MotionEvent.ACTION_DOWN, 100, 400, .6f, 0));
        for (int i = 1; i <= 40; i++) f.view.onTouchEvent(pen(MotionEvent.ACTION_MOVE, 100 + i * 5, 400 + (float) (30 * Math.sin(i * .5)), .6f, 0));
        f.view.runDelayed();
        f.view.onTouchEvent(pen(MotionEvent.ACTION_UP, 300, 400, 0, 0));
        check(f.doc.items().get(2).type == NoteDocument.STROKE && f.view.haptics == 2, "handwriting that is neither stays handwriting");
        check(f.view.delayedCallbacks.isEmpty(), "no hold timer survives the stroke");
    }

    private static void flingCoastsAndStops() throws Exception {
        Fixture f = new Fixture("A4", 6);
        f.view.setTool("hand", 0xff000000, 2, true);
        double start = f.number("cy");
        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 1, 400, 500, 8));
        for (int i = 1; i <= 8; i++) f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 1, 400, 500 - i * 30, 8));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 1, 400, 260, 8));
        double released = f.number("cy");
        check(released > start, "dragging up scrolls down");
        check(!f.view.animationCallbacks.isEmpty(), "a fast release schedules inertia");
        int frames = 0;
        while (f.view.runAnimationFrame() && frames < 500) frames++;
        double coasted = f.number("cy");
        check(frames > 3 && frames < 500, "inertia runs for several frames and ends, frames=" + frames);
        check(coasted > released + 50, "inertia continues in the drag direction: " + released + " -> " + coasted);
        check(f.view.animationCallbacks.isEmpty(), "no callback is left after the fling");

        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 1, 400, 500, 8));
        for (int i = 1; i <= 8; i++) f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 1, 400, 500 - i * 30, 8));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 1, 400, 260, 8));
        f.view.runAnimationFrame();
        double moving = f.number("cy");
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 1, 400, 300, 8));
        check(f.view.animationCallbacks.isEmpty(), "touching the canvas stops the fling");
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 1, 400, 300, 200));
        check(f.number("cy") == moving, "a tap after stopping does not move the page");
        check(f.view.animationCallbacks.isEmpty(), "a still release does not fling");

        // A slow drag must not coast.
        time += 400;
        double before = f.number("cy");
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 1, 400, 300, 8));
        f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 1, 400, 280, 300));
        f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 1, 400, 279, 300));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 1, 400, 279, 300));
        check(f.view.animationCallbacks.isEmpty(), "a slow release does not fling");
        check(Math.abs(f.number("cy") - before) < 40, "a slow drag only moves by the drag");
    }

    private static void pagedSlide() throws Exception {
        Fixture f = new Fixture("A4", 3);
        f.view.setHorizontalPages(true);
        time += 400;
        f.view.onTouchEvent(event(MotionEvent.ACTION_DOWN, 2, 400, 300, 4));
        f.view.onTouchEvent(event(MotionEvent.ACTION_MOVE, 2, 420, 320, 4));
        f.view.onTouchEvent(event(MotionEvent.ACTION_UP, 2, 420, 320, 4));
        check(f.doc.items().size() == 1, "page 1 has one stroke");
        Canvas still = new Canvas();
        f.view.draw(still);
        int single = paths(still);
        f.view.selectPage(1);
        check(f.doc.currentPage() == 1, "page switches immediately");
        check(f.object("slideItems") != null, "a slide starts in paged mode");
        Canvas sliding = new Canvas();
        f.view.draw(sliding);
        check(paths(sliding) == single, "the outgoing page is still drawn during the slide");
        check(f.view.animationInvalidations > 0, "the slide requests further frames");
        SystemClock.now += 400;
        Canvas done = new Canvas();
        f.view.draw(done);
        check(f.object("slideItems") == null, "the slide ends after its duration");
        Canvas rest = new Canvas();
        f.view.draw(rest);
        check(paths(rest) == 0, "only the new, empty page remains");

        f.view.setMotionEnabled(false);
        f.view.selectPage(0);
        check(f.object("slideItems") == null, "no slide when animations are disabled");
        f.view.setMotionEnabled(true);
        f.view.setHorizontalPages(false);
        f.view.selectPage(2);
        check(f.object("slideItems") == null, "continuous mode never slides");
    }
}
