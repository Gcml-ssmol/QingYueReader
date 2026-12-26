package cn.qingyue.palmcheck;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import cn.qingyue.pdf.PdfReaderView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Runs on an installed preview using the Android PDF renderer, touch dispatcher and undo stack. */
public final class PalmDeviceTest extends Instrumentation {
    private static final String TARGET = "cn.qingyue.pdf.preview";
    private static final int FINGER = MotionEvent.TOOL_TYPE_FINGER;
    private static final int PEN = MotionEvent.TOOL_TYPE_STYLUS;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final StringBuilder observed = new StringBuilder();
    private PdfReaderView reader;
    private Dialog dialog;
    private View staleRedo;
    private long clock;
    private long down;
    private File directory;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private <T> T ui(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        runOnMainSync(task);
        return task.get();
    }

    private void require(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        observed.append(name).append('\n');
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            if (!TARGET.equals(getTargetContext().getPackageName())) throw new IllegalStateException("Preview installation required");
            directory = new File(getTargetContext().getCacheDir(), "palm-qa-" + UUID.randomUUID());
            if (!directory.mkdir()) throw new IllegalStateException("Could not create fixture directory");
            File pdf = new File(directory, "sample.pdf");
            PdfDocument doc = new PdfDocument();
            try (FileOutputStream out = new FileOutputStream(pdf)) {
                for (int n = 1; n <= 3; n++) {
                    PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(500, 740, n).create());
                    page.getCanvas().drawColor(0xfffafafa);
                    doc.finishPage(page);
                }
                doc.writeTo(out);
            } finally {
                doc.close();
            }
            Activity host = startActivitySync(new Intent().setClassName(TARGET, "cn.qingyue.pdf.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            ui(() -> {
                reader = new PdfReaderView(host, pdf, directory, UUID.randomUUID().toString(), 3, 1, io, new PdfReaderView.Host() {
                    public void changed(int page) {}
                    public void error(String message) { android.util.Log.w("PalmDeviceTest", message); }
                    public void colorPicked(int color) {}
                    public void readingScrolled() {}
                });
                reader.restoreViewport(new PdfReaderView.ViewportSnapshot(0, 1, .5f, .5f, false));
                reader.jumpTo(1);
                require(reader.captureViewport().page == 1, "Explicit jump supersedes a not-yet-laid-out restored page");
                dialog = new Dialog(host);
                dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                dialog.setContentView(reader);
                dialog.show();
                dialog.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
                return null;
            });
            awaitPage(1);
            ui(() -> { gestures(); return null; });
            awaitPage(0);
            ui(() -> { verifyOldRedo(); return null; });
            ui(() -> { startHorizontalSwipe(); return null; });
            awaitPage(2);
            ui(() -> { finishHorizontalChecks(); return null; });
            awaitPage(0);
            cn.qingyue.pdf.PdfPhotoChecks edits=new cn.qingyue.pdf.PdfPhotoChecks(reader,this::require,
                    (action,tool,x,y,elapsed,palm)->event(action,tool,new float[]{x},new float[]{y},elapsed,palm));
            ui(()->{edits.run();return null;});
            for(int i=0;i<5;i++){
                final int scenario=i;
                ui(()->{edits.beginHold(scenario);return null;});
                SystemClock.sleep(735);
                ui(()->{edits.endHold(scenario);return null;});
            }
            code = Activity.RESULT_OK;
        } catch (Throwable problem) {
            java.io.StringWriter trace = new java.io.StringWriter();
            problem.printStackTrace(new java.io.PrintWriter(trace));
            result.putString("failure", trace.toString());
        } finally {
            try {
                ui(() -> { if (reader != null) reader.dispose(); if (dialog != null) dialog.dismiss(); return null; });
                io.shutdown();
                if (io.awaitTermination(6, TimeUnit.SECONDS) && directory != null) {
                    File[] files = directory.listFiles();
                    if (files != null) for (File file : files) if (file.isFile()) file.delete();
                    directory.delete();
                }
            } catch (Exception cleanup) { result.putString("cleanup", cleanup.toString()); }
        }
        result.putString("checks", observed.toString());
        finish(code, result);
    }

    private void awaitPage(int page) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 12000;
        Callable<Boolean> ready = () -> reader.ready() && reader.captureViewport().page == page;
        while (!ui(ready) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(80);
        require(ui(ready), "Real PDF page " + (page + 1) + " rendered");
    }

    private View redoButton() {
        ArrayList<View> matches = new ArrayList<>();
        reader.getRootView().findViewsWithText(matches, "重做刚才撤销的操作", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        require(matches.size() == 1, "One accessible redo button is attached to the reader window");
        return matches.get(0);
    }

    private void gestures() {
        clock = SystemClock.uptimeMillis();
        clock = new PdfPenHandoffChecks(reader,this::require,clock).run();
        float w = reader.getWidth(), h = reader.getHeight();
        reader.setTool(PdfReaderView.TOOL_PEN, 0xff222222, .006f, .025f, true);
        reader.jumpTo(1, .5f);
        reader.setZoomPercent(150);
        reader.setTwoFingerUndoEnabled(true);
        float x = .54f * w, y = .35f * h;
        reader.setTool(PdfReaderView.TOOL_LASSO, 0xff222222, .006f, .025f, true);
        one(MotionEvent.ACTION_DOWN, PEN, x, y, 16);
        one(MotionEvent.ACTION_UP, PEN, x, y, 16);
        require(!reader.canUndo(), "Tapping with the lasso leaves the empty PDF page clean");
        reader.setTool(PdfReaderView.TOOL_PEN, 0xff222222, .006f, .025f, true);
        one(MotionEvent.ACTION_DOWN, PEN, x - 18, y, 16);
        one(MotionEvent.ACTION_MOVE, PEN, x - 8, y + 4, 16);
        one(MotionEvent.ACTION_UP, PEN, x, y, 16);
        require(reader.canUndo() && !reader.canRedo(), "Stylus created undoable ink on page two");
        reader.setTool(PdfReaderView.TOOL_LASSO, 0xff222222, .006f, .025f, true);
        one(MotionEvent.ACTION_DOWN, PEN, x - 32, y - 14, 16);
        one(MotionEvent.ACTION_MOVE, PEN, x + 14, y - 14, 16);
        one(MotionEvent.ACTION_MOVE, PEN, x + 14, y + 20, 16);
        one(MotionEvent.ACTION_MOVE, PEN, x - 32, y + 20, 16);
        one(MotionEvent.ACTION_UP, PEN, x - 32, y - 14, 16);
        require(reader.hasInkSelection(), "The lasso selects the written stroke");
        one(MotionEvent.ACTION_DOWN, PEN, x - 8, y + 4, 16);
        one(MotionEvent.ACTION_UP, PEN, x - 8, y + 4, 16);
        reader.undo();
        require(!reader.canUndo() && !reader.hasInkSelection() && !reader.deleteInkSelection(),
                "An unmoved selection adds no undo step and cannot delete ink after undo");
        reader.redo();
        reader.setTool(PdfReaderView.TOOL_PEN, 0xff222222, .006f, .025f, true);
        PdfReaderView.ViewportSnapshot initial = reader.captureViewport();

        // New fingertips land above the writing hand, 80 ms after the nib lifted.
        float tx = .25f * w, ty = .15f * h;
        float spread = Math.min(w * .3f, 112 * reader.getResources().getDisplayMetrics().density);
        tap(tx, ty, tx + spread, ty, 80);
        require(!reader.canUndo() && reader.canRedo(), "Fresh two-finger tap immediately after pen-up undoes");
        redoButton().performClick();
        hover(x, y);
        tap(x, y + 10, x + spread, y + 10, 100);
        require(!reader.canUndo() && reader.canRedo(), "New fingertips near a departed nib can undo");
        require(same(initial, reader.captureViewport()), "Near-nib undo leaves the PDF still");
        redoButton().performClick();

        hover(x, y);
        one(MotionEvent.ACTION_DOWN, FINGER, x, y + 35, 650);
        one(MotionEvent.ACTION_MOVE, FINGER, x - 25, y + 72, 30);
        one(MotionEvent.ACTION_MOVE, FINGER, x - 96, y + 155, 30);
        one(MotionEvent.ACTION_UP, FINGER, x - 96, y + 155, 25);
        require(!same(initial, reader.captureViewport()), "An ordinary single finger can pan after hover exit");
        reader.restoreViewport(initial);
        hover(x, y);
        pinch(x, y + 60, 650);
        require(reader.zoomPercent()>155, "Deliberate pinch after hover exit zooms near the old nib");
        reader.restoreViewport(initial);
        one(MotionEvent.ACTION_HOVER_ENTER, PEN, x, y, 20);
        one(MotionEvent.ACTION_HOVER_MOVE, PEN, x, y, 20);
        tap(x, y + 60, x + spread, y + 60, 75);
        require(reader.canUndo() && !reader.canRedo(), "Near-nib contacts during active hover preserve ink");
        one(MotionEvent.ACTION_HOVER_EXIT, PEN, x, y, 20);
        broadTap(x, y + 55, x + spread, y + 55);
        require(reader.canUndo() && !reader.canRedo(), "Broad palm contact after hover exit preserves ink");

        // The same pinch is deliberate after the pen has left. Starting at mid-page avoids clamping at an edge.
        pinch(x, y + 60, 3500);
        require(reader.zoomPercent() > 155, "Deliberate pinch after the pen timeout zooms the PDF");
        reader.jumpTo(1, .5f);
        reader.setZoomPercent(150);
        reader.setTwoFingerUndoTwice(true);
        hover(x, y);
        tap(x, y + 10, x + spread, y + 10, 90);
        require(reader.canUndo() && !reader.canRedo(), "First deliberate two-finger tap only arms undo");
        staggeredTap(x, y + 10, x + spread, y + 10, 120);
        require(!reader.canUndo() && reader.canRedo(), "Second deliberate two-finger tap undoes exactly one stroke");
        redoButton().performClick();
        require(reader.canUndo() && !reader.canRedo(), "Tapping the notice restores the original page's stroke");
        float penX = .78f * w, penY = .72f * h;
        PdfReaderView.ViewportSnapshot beforeHover = reader.captureViewport();
        one(MotionEvent.ACTION_HOVER_ENTER, PEN, penX, penY, 20);
        tapWithDistantHover(tx, ty, tx + spread, penX, penY);
        require(reader.canUndo() && !reader.canRedo(), "First strict tap arms while the pen keeps hovering on the other side");
        one(MotionEvent.ACTION_HOVER_MOVE, PEN, penX + 1, penY + 1, 48);
        tapWithDistantHover(tx, ty, tx + spread, penX, penY);
        require(!reader.canUndo() && reader.canRedo(), "Second strict tap undoes while the other hand keeps holding the pen");
        require(same(beforeHover, reader.captureViewport()), "Distant pen hover during strict PDF undo preserves the viewport");
        one(MotionEvent.ACTION_HOVER_EXIT, PEN, penX, penY, 20);
        redoButton().performClick();
        reader.setTwoFingerUndoEnabled(false);
        tap(tx, ty, tx + spread, ty, 80);
        tap(tx, ty, tx + spread, ty, 100);
        require(reader.canUndo() && !reader.canRedo(), "Disabled gesture leaves the action available on the toolbar");
        reader.setTwoFingerUndoEnabled(true);
        reader.fitWidth();
        pinchIn(.50f * w, .45f * h, Math.min(.25f * w, 160 * reader.getResources().getDisplayMetrics().density));
        require(reader.zoomPercent() >= 50 && reader.zoomPercent() < 100, "A genuine inward pinch reduces PDF zoom below fit");
        reader.setZoomPercent(30);
        require(reader.zoomPercent() == 50, "PDF zoom stops at the 50% minimum");
        reader.fitWidth();
        require(reader.zoomPercent() == 100, "Fit restores PDF zoom to 100%");
        reader.setZoomPercent(230);
        require(reader.zoomPercent() == 230, "PDF still accepts a larger zoom after fitting");
        tap(tx, ty, tx + spread, ty, 150);
        tap(tx, ty, tx + spread, ty, 150);
        staleRedo = redoButton();
        reader.jumpTo(0, .5f);
    }

    private void verifyOldRedo() {
        float x = reader.getWidth() * .5f, y = reader.getHeight() * .4f;
        one(MotionEvent.ACTION_DOWN, PEN, x - 20, y, 30);
        one(MotionEvent.ACTION_MOVE, PEN, x - 10, y + 3, 20);
        one(MotionEvent.ACTION_UP, PEN, x, y, 20);
        require(reader.canUndo(), "The other page has its own stroke");
        reader.undo();
        require(reader.canRedo() && !reader.canUndo(), "The other page has a separate pending redo");
        staleRedo.performClick();
        require(reader.canRedo() && !reader.canUndo(), "Old notice cannot redo a different page's stroke");
        reader.redo();
        one(MotionEvent.ACTION_DOWN, PEN, x - 30, y + 20, 35);
        one(MotionEvent.ACTION_MOVE, PEN, x - 15, y + 24, 20);
        one(MotionEvent.ACTION_UP, PEN, x, y + 28, 20);
        reader.setTwoFingerUndoTwice(false);
        float spread = Math.min(reader.getWidth() * .3f, 112 * reader.getResources().getDisplayMetrics().density);
        tap(x, y + 35, x + spread, y + 35, 80);
        require(reader.canUndo() && reader.canRedo(), "First one-tap undo removes only the latest PDF stroke");
        staggeredTap(x, y + 35, x + spread, y + 35, 95);
        require(!reader.canUndo() && reader.canRedo(), "Consecutive one-tap gesture undoes the preceding PDF stroke");
    }

    private static boolean same(PdfReaderView.ViewportSnapshot a, PdfReaderView.ViewportSnapshot b) {
        return a.page == b.page && Math.abs(a.zoom - b.zoom) < .0001f
                && Math.abs(a.anchorX - b.anchorX) < .0001f && Math.abs(a.anchorY - b.anchorY) < .0001f;
    }

    private void startHorizontalSwipe() {
        reader.setTool(PdfReaderView.TOOL_BROWSE, 0xff222222, .006f, .025f, true);
        reader.setHorizontalPaging(true);
        reader.setZoomPercent(75);
        reader.jumpTo(1);
        require(reader.page() == 1 && reader.zoomPercent() == 75,
                "Selecting a horizontal PDF thumbnail keeps the 75% overview");
        reader.setZoomPercent(50);
        int background = 0xff164b27;
        reader.setBackgroundColor(background);
        float w = reader.getWidth(), y = reader.getHeight() * .5f;
        one(MotionEvent.ACTION_DOWN, FINGER, w * .8f, y, 3500);
        one(MotionEvent.ACTION_MOVE, FINGER, w * .62f, y, 32);
        one(MotionEvent.ACTION_MOVE, FINGER, w * .18f, y, 32);
        // The input moved left by 62% of the screen. The incoming page is centered 38% farther right.
        verifyIncomingPaper(w * .88f, background);
        one(MotionEvent.ACTION_UP, FINGER, w * .18f, y, 32);
    }

    private void verifyIncomingPaper(float centerX, int background) {
        int width = reader.getWidth(), height = reader.getHeight();
        float ratio = reader.pageHeight(2);
        int inset = Math.round(10 * reader.getResources().getDisplayMetrics().density);
        float fitted = Math.min(width - 2 * inset, (height - 2 * inset) / ratio);
        int row = Math.round(height * .5f + fitted * ratio * .10f);
        Bitmap pixels = Bitmap.createBitmap(width, 1, Bitmap.Config.ARGB_8888);
        try {
            Canvas frame = new Canvas(pixels);
            frame.translate(0, -row);
            reader.draw(frame);
            // -15% is inside a page at 50% zoom. -35% would turn to paper if the preview reset to 100%.
            int onPaper = pixels.getPixel(Math.round(centerX - fitted * .15f), 0);
            int besidePaper = pixels.getPixel(Math.round(centerX - fitted * .35f), 0);
            require(onPaper != background && besidePaper == background,
                    "The incoming horizontal page is already drawn at 50% before the finger lifts");
        } finally {
            pixels.recycle();
        }
    }

    private void finishHorizontalChecks() {
        require(reader.page() == 2 && reader.zoomPercent() == 50,
                "Horizontal swipe actually turns to the next page and keeps 50%");
        reader.setHorizontalPaging(false);
        require(!reader.captureViewport().horizontalPaging && reader.zoomPercent() == 50,
                "Changing to vertical scrolling preserves 50%");
        reader.setHorizontalPaging(true);
        require(reader.captureViewport().horizontalPaging && reader.zoomPercent() == 50,
                "Changing back to horizontal paging preserves 50%");
        reader.setZoomPercent(200);
        reader.jumpTo(0);
        require(reader.page() == 0 && reader.zoomPercent() == 100,
                "A thumbnail jump from a magnified horizontal page still opens its destination at fit");
        reader.setZoomPercent(200);
        reader.fitWidth();
        require(reader.zoomPercent() == 100, "Explicit fit from 200% still opens at 100%");
    }

    private void hover(float x, float y) {
        one(MotionEvent.ACTION_HOVER_ENTER, PEN, x, y, 15);
        one(MotionEvent.ACTION_HOVER_EXIT, PEN, x, y, 15);
    }

    private void pinch(float x, float y, long gap) {
        one(MotionEvent.ACTION_DOWN, FINGER, x - 45, y, gap);
        pair(MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x - 45, y, x + 45, y, 24);
        pair(MotionEvent.ACTION_MOVE, x - 75, y, x + 75, y, 32);
        pair(MotionEvent.ACTION_MOVE, x - 104, y, x + 104, y, 32);
        pair(MotionEvent.ACTION_MOVE, x - 132, y, x + 132, y, 32);
        pair(MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x - 132, y, x + 132, y, 20);
        one(MotionEvent.ACTION_UP, FINGER, x - 132, y, 20);
    }

    private void pinchIn(float x, float y, float radius) {
        one(MotionEvent.ACTION_DOWN, FINGER, x - radius, y, 3500);
        pair(MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x - radius, y, x + radius, y, 24);
        for (float ratio : new float[]{.8f, .55f, .3f}) {
            pair(MotionEvent.ACTION_MOVE, x - radius * ratio, y, x + radius * ratio, y, 32);
        }
        pair(MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                x - radius * .3f, y, x + radius * .3f, y, 20);
        one(MotionEvent.ACTION_UP, FINGER, x - radius * .3f, y, 20);
    }

    private void tap(float x1, float y1, float x2, float y2, long gap) {
        one(MotionEvent.ACTION_DOWN, FINGER, x1, y1, gap);
        pair(MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x1, y1, x2, y2, 35);
        pair(MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x1, y1, x2, y2, 35);
        one(MotionEvent.ACTION_UP, FINGER, x1, y1, 25);
    }

    private void staggeredTap(float x1, float y1, float x2, float y2, long gap) {
        one(MotionEvent.ACTION_DOWN, FINGER, x1, y1, gap);
        pair(MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x1, y1, x2, y2, 145);
        pair(MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x1, y1, x2, y2, 50);
        one(MotionEvent.ACTION_UP, FINGER, x1, y1, 130);
    }

    private void tapWithDistantHover(float x1, float y, float x2, float penX, float penY) {
        one(MotionEvent.ACTION_DOWN, FINGER, x1, y, 36);
        one(MotionEvent.ACTION_HOVER_MOVE, PEN, penX, penY, 15);
        pair(MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x1, y, x2, y, 25);
        one(MotionEvent.ACTION_HOVER_MOVE, PEN, penX + 2, penY, 15);
        pair(MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x1, y, x2, y, 24);
        one(MotionEvent.ACTION_UP, FINGER, x1, y, 20);
    }

    private void broadTap(float x1, float y1, float x2, float y2) {
        event(MotionEvent.ACTION_DOWN, FINGER, new float[]{x1}, new float[]{y1}, 100, true);
        event(MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                FINGER, new float[]{x1,x2}, new float[]{y1,y2}, 35, true);
        event(MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                FINGER, new float[]{x1,x2}, new float[]{y1,y2}, 35, true);
        event(MotionEvent.ACTION_UP, FINGER, new float[]{x1}, new float[]{y1}, 25, true);
    }

    private void one(int action, int tool, float x, float y, long delta) {
        event(action, tool, new float[]{x}, new float[]{y}, delta);
    }

    private void pair(int action, float x1, float y1, float x2, float y2, long delta) {
        event(action, FINGER, new float[]{x1, x2}, new float[]{y1, y2}, delta);
    }

    private void event(int action, int tool, float[] xs, float[] ys, long delta) {
        event(action, tool, xs, ys, delta, false);
    }

    private void event(int action, int tool, float[] xs, float[] ys, long delta, boolean broadFirst) {
        clock += delta;
        if (action == MotionEvent.ACTION_DOWN) down = clock;
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[xs.length];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[xs.length];
        for (int i = 0; i < xs.length; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = i;
            props[i].toolType = tool;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = xs[i];
            coords[i].y = ys[i];
            coords[i].pressure = .55f;
            coords[i].size = broadFirst && i == 0 ? .65f : .08f;
            coords[i].touchMajor = broadFirst && i == 0 ? reader.getResources().getDisplayMetrics().density * 64 : 8;
        }
        MotionEvent e = MotionEvent.obtain(down, clock, action, xs.length, props, coords, 0, 0, 1, 1, 0, 0,
                tool == PEN ? InputDevice.SOURCE_STYLUS : InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_EXIT) reader.dispatchGenericMotionEvent(e);
            else reader.dispatchTouchEvent(e);
        } finally { e.recycle(); }
    }
}
