package cn.qingyue.pdf;

import android.os.Build;
import android.view.MotionEvent;
import static android.view.MotionEvent.*;
import static cn.qingyue.pdf.NoteViewQaTest.*;

/** Dispatches finger and pen streams to the production view and observes its document and viewport. */
final class PalmInputDispatchTest {
    private static final int[] IDS = {3, 7};
    private static final int[] FINGERS = {TOOL_TYPE_FINGER, TOOL_TYPE_FINGER};

    static void run() throws Exception {
        for (String paper : new String[]{"A4", "infinite"}) {
            undoSoonAfterWriting(paper, false, false);
            undoSoonAfterWriting(paper, true, false);
            undoSoonAfterWriting(paper, true, true);
            freshDragAfterWriting(paper);
            dragBesideRestingPalm(paper, true);
            dragBesideRestingPalm(paper, false);
        }
        movedWindowRespectsScreenCoordinates();
        cancellationHasPointerOwnership();
        oldOrCanceledContactsCannotUndo();
        doubleTapMustBeConsecutive();
        strictUndoWhileOtherHandHovers();
        batchedPinchIsNotATap();
    }

    private static MotionEvent pair(int action, int index, int[] tools, float x1, float y1, float x2, float y2) {
        return new MotionEvent(action, index, time += 30, IDS, tools,
                new float[]{x1, x2}, new float[]{y1, y2});
    }

    private static void finishFinger(Fixture f, int id, float x, float y) {
        f.view.onTouchEvent(new MotionEvent(ACTION_UP, 0, time += 30, new int[]{id},
                new int[]{TOOL_TYPE_FINGER}, new float[]{x}, new float[]{y}));
    }

    private static double[] viewport(Fixture f) throws Exception {
        return new double[]{field(f.view, "cx"), field(f.view, "cy"), field(f.view, "zoom")};
    }

    private static void stationary(Fixture f, double[] initial, String label) throws Exception {
        double[] actual = viewport(f);
        for (int i = 0; i < actual.length; i++) close(actual[i], initial[i], .000001, label + " component " + i);
    }

    static void undoSoonAfterWriting(String paper, boolean hoverExited, boolean twice) throws Exception {
        Fixture f = new Fixture(paper, 1);
        f.view.setTwoFingerUndoEnabled(true);
        f.view.setTwoFingerUndoTwice(twice);
        stroke(f, 295, 245, 335, 275);
        stroke(f, 300, 255, 340, 280);
        check(f.doc.items().size() == 2, "two pen edits precede the undo gesture");
        double[] original = viewport(f);

        if (hoverExited) {
            hover(f, ACTION_HOVER_ENTER, 340, 280);
            hover(f, ACTION_HOVER_MOVE, 341, 281);
            hover(f, ACTION_HOVER_EXIT, 341, 281);
        }
        float firstX = hoverExited ? 385 : 510;
        float y = hoverExited ? 290 : 140;
        String label = paper + (hoverExited ? " near the departed nib" : " above a freshly lifted pen");
        twoFingerTap(f, 80, firstX, y, firstX + 104, y);
        if (twice) {
            check(f.doc.items().size() == 2 && f.host.gestureUndos == 0, label + ": first strict tap arms");
            twoFingerTap(f, 120, firstX, y, firstX + 104, y);
        }
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 1, label + ": deliberate gesture undoes one edit");
        stationary(f, original, label + ": undo keeps the viewport still");
        if (twice) twoFingerTap(f, 120, firstX, y, firstX + 104, y);
        slowTwoFingerTap(f, firstX, y);
        check(f.doc.items().isEmpty() && f.host.gestureUndos == 2,
                label + ": a second undo works with slightly staggered fingers");
        f.view.redo();
        f.view.redo();
        f.view.setTwoFingerUndoEnabled(false);
        twoFingerTap(f, 90, firstX, y, firstX + 104, y);
        twoFingerTap(f, 120, firstX, y, firstX + 104, y);
        check(f.doc.items().size() == 2 && f.host.gestureUndos == 2, label + ": disabled gesture leaves both edits");
    }

    private static void slowTwoFingerTap(Fixture f, float x, float y) {
        // The second fingertip lands 145 ms after the first. They lift 130 ms apart.
        // Android may reorder pointer indexes between events; IDs 3 and 7 stay attached to the fingers.
        time += 90;
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, x, y));
        f.view.onTouchEvent(new MotionEvent(ACTION_POINTER_DOWN, 1, time += 145, IDS, FINGERS,
                new float[]{x, x + 104}, new float[]{y, y}));
        f.view.onTouchEvent(new MotionEvent(ACTION_POINTER_UP, 1, time += 50, new int[]{7, 3}, FINGERS,
                new float[]{x + 104, x}, new float[]{y, y}));
        f.view.onTouchEvent(new MotionEvent(ACTION_UP, 0, time += 130, new int[]{7}, new int[]{TOOL_TYPE_FINGER},
                new float[]{x + 104}, new float[]{y}));
    }

    private static void oldOrCanceledContactsCannotUndo() {
        Fixture f = new Fixture("infinite", 1);
        f.view.setTwoFingerUndoEnabled(true);
        stroke(f, 300, 250, 340, 280);
        hover(f, ACTION_HOVER_ENTER, 340, 280);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 370, 345));
        // Lifting the pen must not turn a palm already resting on the screen into a new tap.
        hover(f, ACTION_HOVER_EXIT, 340, 280);
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 370, 345, 475, 345));
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 370, 345, 475, 345));
        finishFinger(f, 3, 370, 345);
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 0,
                "palm resting during pen hover remains rejected after hover exit");

        MotionEvent broad = single(ACTION_DOWN, TOOL_TYPE_FINGER, 370, 345);
        broad.major = 70;
        broad.size = .7f;
        f.view.onTouchEvent(broad);
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 370, 345, 475, 345));
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 370, 345, 475, 345));
        finishFinger(f, 3, 370, 345);
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 0,
                "a broad first contact contaminates the pair even when the device later reports small contacts");

        int sdk = Build.VERSION.SDK_INT;
        try {
            Build.VERSION.SDK_INT = 33;
            f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 375, 345));
            f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 375, 345, 480, 345));
            MotionEvent rejected = pair(ACTION_POINTER_UP, 1, FINGERS, 375, 345, 480, 345);
            rejected.flags = FLAG_CANCELED;
            f.view.onTouchEvent(rejected);
            finishFinger(f, 3, 375, 345);
            check(f.doc.items().size() == 1 && f.host.gestureUndos == 0,
                    "a canceled second fingertip cannot complete a quick near-nib undo");
        } finally {
            Build.VERSION.SDK_INT = sdk;
        }
    }

    private static void pinchWithPenHovering(Fixture f, float y) {
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 170, y));
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 170, y, 610, y));
        hover(f, ACTION_HOVER_MOVE, 350, 390);
        f.view.onTouchEvent(pair(ACTION_MOVE, 0, FINGERS, 140, y, 640, y));
        hover(f, ACTION_HOVER_MOVE, 352, 391);
        f.view.onTouchEvent(pair(ACTION_MOVE, 0, FINGERS, 95, y, 685, y));
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 95, y, 685, y));
        finishFinger(f, 3, 95, y);
    }

    private static void freshDragAfterWriting(String paper) throws Exception {
        Fixture f = new Fixture(paper, "A4".equals(paper) ? 2 : 1);
        f.view.setZoomPercent(160);
        f.view.setTwoFingerUndoEnabled(true);
        stroke(f, 320, 275, 350, 310);
        double[] original = viewport(f);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 350, 320)); // 40ms after pen UP.
        f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_FINGER, 351, 321));
        stationary(f, original, paper + " quiet fingertip does not jitter");
        f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_FINGER, 350, 285));
        double firstDrag = field(f.view, "cy");
        check(firstDrag > original[1], paper + " first deliberate motion near the lifted nib pans immediately");
        hover(f, ACTION_HOVER_MOVE, 350, 287);
        f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_FINGER, 350, 250));
        check(field(f.view, "cy") > firstDrag, paper + " nearby pen hover cannot interrupt an active drag");
        // A second finger arriving during that drag cannot turn the movement into an undo tap.
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 350, 250, 430, 260));
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 350, 250, 430, 260));
        finishFinger(f, 3, 350, 250);
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 0, paper + " drag with a second finger retains ink");

        // The finger can also start a new drag while the pen remains in hover range.
        hover(f, ACTION_HOVER_MOVE, 350, 310);
        original = viewport(f);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 355, 330));
        hover(f, ACTION_HOVER_MOVE, 350, 310);
        f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_FINGER, 355, 300));
        finishFinger(f, 3, 355, 290);
        check(field(f.view, "cy") > original[1], paper + " fresh single finger may pan under hover");

        // First finger is well above the nib. The second lands in the writing hand's zone.
        hover(f, ACTION_HOVER_MOVE, 350, 310);
        original = viewport(f);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 170, 80));
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 170, 80, 400, 390));
        f.view.onTouchEvent(pair(ACTION_MOVE, 0, FINGERS, 150, 70, 460, 425));
        f.view.onTouchEvent(pair(ACTION_MOVE, 0, FINGERS, 120, 50, 565, 480));
        stationary(f, original, paper + " rejected second pointer cannot start a pinch");
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 120, 50, 565, 480));
        f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_FINGER, 75, 40));
        finishFinger(f, 3, 75, 40);
        stationary(f, original, paper + " surviving finger cannot take over");
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 0, paper + " retains the pen stroke");

        hover(f, ACTION_HOVER_MOVE, 350, 390);
        time += 650;
        pinchWithPenHovering(f, 75);  // Other hand above the pen, spread greater than 60 mm.
        check(field(f.view, "zoom") > original[2], paper + " deliberate wide pinch while using the pen");
        double beforeDrag = field(f.view, "cy");
        time += PalmGuard.PEN_NEAR_MS + 1;
        drag(f, 400, 425, 400, 240);
        check(field(f.view, "cy") > beforeDrag, paper + " local finger drag works after the pen expires");
    }

    private static void dragBesideRestingPalm(String paper, boolean palmLiftsFirst) throws Exception {
        Fixture f = new Fixture(paper, "A4".equals(paper) ? 2 : 1);
        f.view.setZoomPercent(160);
        // A new contact in a pen/palm stream must navigate, even when a clean finger can normally draw.
        f.view.setTool("pen", 0xff000000, 3, !palmLiftsFirst);
        f.view.setTwoFingerUndoEnabled(true);
        int[] penPalm = {TOOL_TYPE_STYLUS, TOOL_TYPE_FINGER};
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_STYLUS, 320, 270));
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, penPalm, 320, 270, 420, 360));
        f.view.onTouchEvent(pair(ACTION_MOVE, 0, penPalm, 345, 305, 390, 400));
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 0, penPalm, 345, 305, 390, 400));
        check(f.doc.items().size() == 1, paper + " stroke commits despite resting palm");
        double[] original = viewport(f);
        f.view.onTouchEvent(new MotionEvent(ACTION_MOVE, 0, time += 8, new int[]{7}, new int[]{TOOL_TYPE_FINGER},
                new float[]{600}, new float[]{430}));
        stationary(f, original, paper + " leftover palm alone never moves the viewport");
        // Old palm ID 7 is still down. Android reuses the pen's former ID 3 for the *new* finger.
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 0, FINGERS, 350, 310, 600, 430));
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 0, FINGERS, 350, 310, 600, 430));
        stationary(f, original, paper + " old palm plus a new tap has no effect");
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 0, FINGERS, 350, 310, 600, 430));
        // Reorder the indexes so that the palm is now the first pointer.
        int[] palmFinger = {7, 3};
        f.view.onTouchEvent(new MotionEvent(ACTION_MOVE, 0, time += 15, palmFinger, FINGERS,
                new float[]{470,350}, new float[]{540,265}));
        double[] moved = viewport(f);
        check(moved[1] > original[1], paper + " new finger pans without waiting for the resting palm");
        close(moved[0], original[0], .000001, paper + " resting palm movement never steers the drag");
        close(moved[2], original[2], .000001, paper + " resting palm plus finger cannot pinch");
        if (palmLiftsFirst) {
            f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 350, 265, 650, 540));
            f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_FINGER, 350, 225));
            check(field(f.view, "cy") > moved[1], paper + " original drag continues after the palm lifts");
            finishFinger(f, 3, 350, 225);
        } else {
            f.view.onTouchEvent(pair(ACTION_POINTER_UP, 0, FINGERS, 350, 265, 650, 540));
            finishFinger(f, 7, 750, 340);
            stationary(f, moved, paper + " palm released last does not move the canvas");
        }
        check(f.doc.items().size() == 1 && !f.view.canRedo() && f.host.gestureUndos == 0,
                paper + " mixed stream neither draws a new stroke nor undoes the real stroke");
    }

    private static void movedWindowRespectsScreenCoordinates() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        MotionEvent nib = single(ACTION_HOVER_MOVE, TOOL_TYPE_STYLUS, 400, 45);
        nib.rawOffsetY = 260;
        f.view.onHoverEvent(nib);
        double before = field(f.view, "cy");
        time += 650;
        // Once the window moves, y=65 is high above the old screen-space nib at 305.
        drag(f, 400, 65, 400, 280);
        check(field(f.view, "cy") < before, "window movement does not move the remembered writing hand");
    }

    private static void cancellationHasPointerOwnership() {
        int sdk = Build.VERSION.SDK_INT;
        try {
            for (int version : new int[]{32, 33}) {
                Build.VERSION.SDK_INT = version;
                Fixture f = new Fixture("infinite", 1);
                f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_STYLUS, 320, 310));
                f.view.onTouchEvent(single(ACTION_MOVE, TOOL_TYPE_STYLUS, 370, 315));
                f.view.onTouchEvent(single(ACTION_CANCEL, TOOL_TYPE_STYLUS, 370, 315));
                check(f.doc.items().isEmpty() && !f.view.canUndo(), "ACTION_CANCEL discards draft on API " + version);
            }
            Build.VERSION.SDK_INT = 33;
            for (int tool : new int[]{TOOL_TYPE_STYLUS, TOOL_TYPE_ERASER}) {
                for (int canceled : new int[]{0, 1}) {
                    Fixture f = new Fixture("infinite", 1);
                    if (tool == TOOL_TYPE_ERASER) {
                        stroke(f, 320, 310, 370, 315);
                        f.view.setWholeStrokeEraser(true);
                    }
                    int[] tools = {tool, TOOL_TYPE_FINGER};
                    f.view.onTouchEvent(single(ACTION_DOWN, tool, 320, 310));
                    f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, tools, 320, 310, 460, 395));
                    f.view.onTouchEvent(pair(ACTION_MOVE, 0, tools, 365, 315, 535, 445));
                    MotionEvent lifted = pair(ACTION_POINTER_UP, canceled, tools, 370, 315, 535, 445);
                    lifted.flags = FLAG_CANCELED;
                    f.view.onTouchEvent(lifted);
                    if (canceled == 0) finishFinger(f, IDS[1], 535, 445);
                    else f.view.onTouchEvent(single(ACTION_UP, tool, 370, 315));
                    boolean wrote = canceled == 1;
                    int expected = tool == TOOL_TYPE_STYLUS ? (wrote ? 1 : 0) : (wrote ? 0 : 1);
                    check(f.doc.items().size() == expected, "canceled pointer " + canceled + " with tool " + tool);
                }
            }
        } finally {
            Build.VERSION.SDK_INT = sdk;
        }
    }

    private static void doubleTapMustBeConsecutive() {
        Fixture f = new Fixture("infinite", 1);
        stroke(f, 210, 190, 280, 205);
        f.view.setTwoFingerUndoEnabled(true);
        f.view.setTwoFingerUndoTwice(true);
        twoFingerTap(f, PalmGuard.PEN_NEAR_MS + 100, 400, 355, 490, 355);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 550, 420));
        f.view.onTouchEvent(single(ACTION_UP, TOOL_TYPE_FINGER, 550, 420));
        twoFingerTap(f, 35, 400, 355, 490, 355);
        check(f.doc.items().size() == 1, "a single-finger tap interrupts the strict undo pair");
        twoFingerTap(f, 90, 400, 355, 490, 355);
        check(f.doc.items().isEmpty() && f.host.gestureUndos == 1, "the next consecutive pair undoes once");
        f.view.redo();
        check(f.doc.items().size() == 1 && !f.view.canRedo(), "redo restores exactly one gesture undo");
        twoFingerTap(f, 90, 400, 355, 490, 355);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 400, 350));
        f.view.onTouchEvent(single(ACTION_CANCEL, TOOL_TYPE_FINGER, 400, 350));
        twoFingerTap(f, 90, 400, 355, 490, 355);
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 1,
                "a canceled contact breaks an armed double-undo gesture");
    }

    private static void strictUndoWhileOtherHandHovers() throws Exception {
        Fixture f = new Fixture("infinite", 1);
        stroke(f, 615, 440, 680, 460);
        stroke(f, 620, 405, 672, 452);
        f.view.setTwoFingerUndoEnabled(true);
        f.view.setTwoFingerUndoTwice(true);
        hover(f, ACTION_HOVER_ENTER, 680, 460);
        double[] initial = viewport(f);
        for (int completed = 0; completed < 2; completed++) {
            tapWithDistantHover(f);
            check(f.doc.items().size() == 2 - completed && f.host.gestureUndos == completed,
                    "first tap arms strict undo while the other hand keeps the pen hovering");
            hover(f, ACTION_HOVER_MOVE, 678, 458);
            tapWithDistantHover(f);
            check(f.doc.items().size() == 1 - completed && f.host.gestureUndos == completed + 1,
                    "second tap undoes once despite an uninterrupted distant pen hover");
        }
        stationary(f, initial, "two strict undos under a hovering pen preserve the viewport");
        hover(f, ACTION_HOVER_EXIT, 678, 458);
    }

    private static void tapWithDistantHover(Fixture f) {
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 80, 170));
        hover(f, ACTION_HOVER_MOVE, 680, 460);
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 80, 170, 184, 170));
        hover(f, ACTION_HOVER_MOVE, 682, 462);
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 80, 170, 184, 170));
        finishFinger(f, 3, 80, 170);
    }

    private static void batchedPinchIsNotATap() {
        Fixture f = new Fixture("infinite", 1);
        stroke(f, 210, 190, 280, 205);
        time += PalmGuard.PEN_NEAR_MS + 100;
        f.view.setTwoFingerUndoEnabled(true);
        f.view.onTouchEvent(single(ACTION_DOWN, TOOL_TYPE_FINGER, 330, 350));
        f.view.onTouchEvent(pair(ACTION_POINTER_DOWN, 1, FINGERS, 330, 350, 440, 350));
        f.view.onTouchEvent(new MotionEvent(ACTION_MOVE, 0, time += 40, IDS, FINGERS,
                new float[]{330,440}, new float[]{350,350}) {
            @Override public int getHistorySize() { return 1; }
            @Override public float getHistoricalX(int i, int h) { return i == 0 ? 295 : 475; }
            @Override public long getHistoricalEventTime(int h) { return getEventTime() - 12; }
        });
        f.view.onTouchEvent(pair(ACTION_POINTER_UP, 1, FINGERS, 330, 350, 440, 350));
        finishFinger(f, 3, 330, 350);
        check(f.doc.items().size() == 1 && f.host.gestureUndos == 0,
                "pinch that expands and returns between frames cannot undo the stroke");
    }
}
