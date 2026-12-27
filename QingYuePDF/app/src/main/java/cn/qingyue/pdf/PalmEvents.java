package cn.qingyue.pdf;

import android.os.Build;
import android.util.DisplayMetrics;
import android.view.MotionEvent;

/** One input policy per view. All pen and finger positions used by the policy are screen coordinates. */
final class PalmEvents {
    enum Owner { FINGERS, PEN, PAN, IGNORED, BLOCKED }

    private final TouchNavigation.Guard sequence = new TouchNavigation.Guard();
    private final PalmGuard palm;
    private final PalmGuard.Repeat repeat;
    private final float density;
    private final TapPointers one = new TapPointers(1);
    private final TapPointers two = new TapPointers(2);
    private final float[] liveX = new float[2], liveY = new float[2];
    private int liveFingers;
    // In a pen-owned stream, every finger already present when the pen lifts is quarantined.
    // Only a subsequent finger DOWN can claim a pan. Its ID survives pointer-index reordering.
    private int panId = -1, panIndex = -1, panAction;
    private boolean nearHover;
    // Set only by a fresh DOWN. A pen, an oversized/canceled contact or a third pointer poisons the entire stream.
    private boolean cleanTap;

    PalmEvents(DisplayMetrics metrics) {
        density = metrics.density;
        float pixelsPerMm = PalmGuard.pxPerMm(metrics.xdpi, metrics.ydpi, metrics.densityDpi);
        palm = new PalmGuard(pixelsPerMm);
        repeat = new PalmGuard.Repeat(pixelsPerMm);
    }

    Owner route(MotionEvent event) {
        int action = event.getActionMasked();
        long time = event.getEventTime();
        int changed = event.getActionIndex();
        float dx = event.getRawX() - event.getX(), dy = event.getRawY() - event.getY();
        boolean hasPen = false;
        if (action == MotionEvent.ACTION_DOWN) {
            cleanTap = true;
            nearHover = false;
            panId = -1;
        }
        boolean safe = event.getPointerCount() <= 2 && action != MotionEvent.ACTION_CANCEL && !palmCanceled(event);
        if (!safe) cleanTap = false;
        for (int i = 0; i < event.getPointerCount(); i++) {
            int tool = event.getToolType(i);
            float x = event.getX(i) + dx, y = event.getY(i) + dy;
            if (tool != MotionEvent.TOOL_TYPE_FINGER) cleanTap = false;
            if (InkInput.isPen(tool)) {
                hasPen = true;
                palm.pen(penAction(event, i), time, x, y);
            } else if (!TouchNavigation.safeContact(tool, event.getTouchMajor(i), event.getSize(i), density)) {
                safe = false;
                cleanTap = false;
            } else if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
                    && i == changed && tool == MotionEvent.TOOL_TYPE_FINGER
                    && palm.nearHover(time, x, y)) {
                nearHover = true;
                cleanTap = false;
            }
        }
        liveFingers = 0;
        if (!cleanTap) repeat.reset();
        boolean canNavigate = sequence.allow(action, hasPen, safe && !(nearHover && event.getPointerCount() > 1));
        if (hasPen) {
            panId = -1;
            if (action == MotionEvent.ACTION_CANCEL) sequence.reset();
            return Owner.PEN;
        }
        if (sequence.afterPen()) {
            Owner owner = routeAfterPen(event);
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) sequence.reset();
            return owner;
        }
        if (!canNavigate) return Owner.BLOCKED;
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (event.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER || action == MotionEvent.ACTION_UP
                    || (action == MotionEvent.ACTION_POINTER_UP && i == changed)) continue;
            liveX[liveFingers] = event.getX(i) + dx;
            liveY[liveFingers++] = event.getY(i) + dy;
        }
        return Owner.FINGERS;
    }

    private Owner routeAfterPen(MotionEvent event) {
        int action = event.getActionMasked();
        int changed = event.getActionIndex();
        if (panId < 0) {
            if (action != MotionEvent.ACTION_POINTER_DOWN || !fingerTip(event, changed)) return Owner.IGNORED;
            panId = event.getPointerId(changed);
            panIndex = changed;
            panAction = MotionEvent.ACTION_DOWN;
        } else {
            panIndex = event.findPointerIndex(panId);
            if (action == MotionEvent.ACTION_CANCEL || panIndex < 0 || !fingerTip(event, panIndex)
                    || (panIndex == changed && palmCanceled(event))) {
                panAction = MotionEvent.ACTION_CANCEL;
                panId = -1;
            } else if ((action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP) && panIndex == changed) {
                panAction = MotionEvent.ACTION_UP;
                panId = -1;
            } else {
                // Other fingers, including the old palm lifting, do not interrupt this drag.
                panAction = MotionEvent.ACTION_MOVE;
            }
        }
        return Owner.PAN;
    }

    private boolean fingerTip(MotionEvent event, int index) {
        int tool = event.getToolType(index);
        return tool == MotionEvent.TOOL_TYPE_FINGER &&
                TouchNavigation.safeContact(tool, event.getTouchMajor(index), event.getSize(index), density);
    }

    int panIndex() { return panIndex; }
    int panAction() { return panAction; }

    /** Hover can disqualify a suspicious multi-touch gesture, but cannot interrupt a single-finger drag. */
    boolean hover(MotionEvent event) {
        palm.pen(event.getActionMasked(), event.getEventTime(), event.getRawX(), event.getRawY());
        for (int i = 0; i < liveFingers; i++) {
            if (palm.nearHover(event.getEventTime(), liveX[i], liveY[i])) {
                cleanTap = false;
                nearHover = true;
                repeat.reset();
                if (liveFingers < 2) return false;
                sequence.block();
                return true;
            }
        }
        // No active touch needs cancellation. In particular, let a just-released swipe settle.
        return false;
    }

    void reset() {
        palm.reset();
        sequence.reset();
        repeat.reset();
        liveFingers = 0;
        panId = -1;
        nearHover = false;
        cleanTap = false;
    }

    void resetRepeat() { repeat.reset(); }
    boolean canTrackTap() { return cleanTap; }

    /** Replay batched movement too: briefly spreading the fingers and returning is still a pinch. */
    boolean trackTap(MotionEvent event, TwoFingerTap gesture) {
        int n = event.getPointerCount();
        TapPointers pointers = n == 1 ? one : two; // route() admits one or two fingers.
        int action = event.getActionMasked();
        int changed = event.getPointerId(event.getActionIndex());
        float dx = event.getRawX() - event.getX(), dy = event.getRawY() - event.getY();
        for (int i = 0; i < n; i++) {
            pointers.ids[i] = event.getPointerId(i);
            pointers.tools[i] = event.getToolType(i);
        }
        if (action == MotionEvent.ACTION_MOVE) {
            for (int h = 0; h < event.getHistorySize(); h++) {
                for (int i = 0; i < n; i++) {
                    pointers.x[i] = event.getHistoricalX(i, h) + dx;
                    pointers.y[i] = event.getHistoricalY(i, h) + dy;
                }
                gesture.event(action, changed, event.getHistoricalEventTime(h), pointers.ids, pointers.tools, pointers.x, pointers.y);
            }
        }
        for (int i = 0; i < n; i++) {
            pointers.x[i] = event.getX(i) + dx;
            pointers.y[i] = event.getY(i) + dy;
        }
        boolean tapped = gesture.event(action, changed, event.getEventTime(), pointers.ids, pointers.tools, pointers.x, pointers.y);
        if (!tapped && !gesture.firstPending() && !gesture.pairPending()) repeat.reset();
        return tapped;
    }

    boolean acceptsUndo(TwoFingerTap gesture, long endTime, boolean twice) {
        float ax = gesture.firstX(), ay = gesture.firstY(), bx = gesture.secondX(), by = gesture.secondY();
        if (palm.tap(gesture.startedAt(), ax, ay, bx, by) != PalmGuard.OK) {
            repeat.reset();
            return false;
        }
        return !twice || repeat.tap(gesture.startedAt(), endTime, (ax + bx) / 2f, (ay + by) / 2f);
    }

    private static final class TapPointers {
        final int[] ids, tools;
        final float[] x, y;
        TapPointers(int count) {
            ids = new int[count];
            tools = new int[count];
            x = new float[count];
            y = new float[count];
        }
    }

    /** The pen pointer's own action within a multi-pointer event: lifting it ends its contact. */
    static int penAction(MotionEvent e, int index) {
        int a = e.getActionMasked();
        if ((a == MotionEvent.ACTION_POINTER_UP || a == MotionEvent.ACTION_POINTER_DOWN) && e.getActionIndex() != index)
            return MotionEvent.ACTION_MOVE;
        if (a == MotionEvent.ACTION_POINTER_UP) return MotionEvent.ACTION_UP;
        if (a == MotionEvent.ACTION_POINTER_DOWN) return MotionEvent.ACTION_DOWN;
        return a;
    }

    /**
     * Android 13+ sets FLAG_CANCELED on ACTION_POINTER_UP / ACTION_CANCEL when it decided the contact was
     * an accidental touch such as a palm (Android's own palm-rejection guidance asks apps to drop it).
     */
    static boolean palmCanceled(MotionEvent e) {
        int a = e.getActionMasked();
        return Build.VERSION.SDK_INT >= 33 && (a == MotionEvent.ACTION_POINTER_UP || a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                && (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0;
    }
}
