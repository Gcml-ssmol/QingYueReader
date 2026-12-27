package cn.qingyue.pdf;

/**
 * Classifies finger contacts near a recently used pen before they can move the viewport. A contact
 * starting away from the writing hand can still navigate. Finger separation is relevant only to a tap
 * requesting undo, since a deliberate pinch can legitimately have any span.
 *
 * <p>Times are event times in milliseconds; positions are pixels in one stable coordinate space shared
 * by pen and finger events.
 */
public final class PalmGuard {
    /** A pen with unknown coordinates can still suppress accidental contacts immediately after use. */
    public static final long PEN_QUIET_MS = 1000;
    /** The last nib position still marks where the hand rests for this long after the pen leaves. */
    public static final long PEN_NEAR_MS = 3000;
    /** Hover with no fresh event for this long counts as out of range (a lost HOVER_EXIT). */
    public static final long HOVER_STALE_MS = 2000;
    /** The side of the hand and the little finger rest within this distance of the nib. */
    public static final float NEAR_PEN_MM = 80;
    /** A contact this far above the nib is not the writing hand (it rests beside and below the line). */
    public static final float ABOVE_PEN_MM = 15;
    /** Undo-tap separation while the hand may still be resting on the screen. */
    public static final float MIN_SPREAD_MM = 8, MAX_SPREAD_MM = 60;

    public static final int OK = 0, PEN_NEARBY = 1, PEN_UNKNOWN = 2, SPREAD = 3;

    private final float pxPerMm;
    private boolean inRange, penSeen;
    private long lastPen = Long.MIN_VALUE / 4;
    private float penX = Float.NaN, penY = Float.NaN;

    public PalmGuard(float pxPerMm) {
        if (!(pxPerMm > 0) || Float.isInfinite(pxPerMm)) throw new IllegalArgumentException("pxPerMm");
        this.pxPerMm = pxPerMm;
    }

    /**
     * Records a pen or eraser event. {@code action} is the MotionEvent action as it applies to the pen
     * pointer: DOWN, MOVE, HOVER_ENTER and HOVER_MOVE keep it in range; UP, CANCEL and HOVER_EXIT end that.
     */
    public void pen(int action, long time, float x, float y) {
        penSeen = true;
        if (time < lastPen) return;
        lastPen = time;
        penX = x;
        penY = y;
        inRange = action != 1 && action != 3 && action != 6 && action != 10;
    }

    /** True while the pen touches or hovers, or was seen within {@link #PEN_QUIET_MS}. */
    public boolean penActive(long time) {
        long since = time - lastPen;
        return penSeen && (inRange && since < HOVER_STALE_MS || since < PEN_QUIET_MS);
    }

    /** Evaluated when a finger first lands. A valid gesture may move past the old pen position later. */
    public boolean rejectsContact(long time, float x, float y) {
        return contact(time, x, y) != OK;
    }

    /** A fresh two-finger tap may be made where the pen just lifted. Keep the longer exclusion for navigation. */
    boolean rejectsTapContact(long time, float x, float y) {
        return tapContact(time, x, y) != OK;
    }

    private int tapContact(long time, float x, float y) {
        return inRange && time - lastPen < HOVER_STALE_MS ? contact(time, x, y) : OK;
    }

    private int contact(long time, float x, float y) {
        if (!penSeen || time - lastPen >= PEN_NEAR_MS) return OK;
        if (!finite(penX) || !finite(penY)) return penActive(time) ? PEN_UNKNOWN : OK;
        return restsNearPen(x, y) ? PEN_NEARBY : OK;
    }

    /**
     * Verdict for a two-finger tap that started at {@code startTime} with its contacts first down at
     * (ax, ay) and (bx, by).
     */
    public int tap(long startTime, float ax, float ay, float bx, float by) {
        if (!penSeen || startTime - lastPen >= PEN_NEAR_MS) return OK;
        float spread = dist(ax, ay, bx, by) / pxPerMm;
        if (!(spread >= MIN_SPREAD_MM && spread <= MAX_SPREAD_MM)) return SPREAD;
        int first = tapContact(startTime, ax, ay);
        return first == OK ? tapContact(startTime, bx, by) : first;
    }

    private boolean restsNearPen(float x, float y) {
        return dist(x, y, penX, penY) < NEAR_PEN_MM * pxPerMm && y - penY > -ABOVE_PEN_MM * pxPerMm;
    }

    /** Forgets the pen, e.g. when the view is reset; the next tap is judged as finger-only use. */
    public void reset() {
        inRange = penSeen = false; lastPen = Long.MIN_VALUE / 4; penX = penY = Float.NaN;
    }

    static float pxPerMm(float xdpi, float ydpi, int densityDpi) {
        // Some panels report placeholder dpi values; fall back to the density bucket when they disagree.
        float dpi = (xdpi + ydpi) / 2f;
        if (!(dpi > 60 && dpi < densityDpi * 2f && dpi > densityDpi * .5f)) dpi = densityDpi > 0 ? densityDpi : 160;
        return dpi / 25.4f;
    }

    private static boolean finite(float v) { return !Float.isNaN(v) && !Float.isInfinite(v); }
    private static float dist(float ax, float ay, float bx, float by) { return (float) Math.hypot(ax - bx, ay - by); }

    /** Optional stricter gesture: two two-finger taps in quick succession at about the same place. */
    public static final class Repeat {
        public static final long GAP_MS = 450;
        public static final float SAME_PLACE_MM = 30;
        private final float pxPerMm;
        private boolean armed;
        private long lastEnd;
        private float lastX, lastY;

        public Repeat(float pxPerMm) { this.pxPerMm = pxPerMm; }

        /** Returns true on the second tap of a pair; the first one only arms it. */
        public boolean tap(long startTime, long endTime, float x, float y) {
            if (armed && startTime >= lastEnd && startTime - lastEnd <= GAP_MS
                    && dist(x, y, lastX, lastY) <= SAME_PLACE_MM * pxPerMm) {
                armed = false;
                return true;
            }
            armed = true; lastEnd = endTime; lastX = x; lastY = y;
            return false;
        }

        public void reset() { armed = false; }
    }
}
