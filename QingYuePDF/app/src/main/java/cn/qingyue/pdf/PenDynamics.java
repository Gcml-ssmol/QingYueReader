package cn.qingyue.pdf;

/**
 * Turns raw stylus input into the per-point width factor stored with a note stroke, giving each
 * writing tool its own character:
 * fountain pen – strong pressure response, thinner when fast, tapered entry and exit;
 * ballpoint – practically constant, pressure only nudges it;
 * pencil – width follows the tilt of the barrel, pressure adds a little.
 * Pure Java: JVM-testable.
 */
final class PenDynamics {
    private static final int TAPER_POINTS = 7;
    private final int style;
    private float smoothed;
    private int count;

    PenDynamics(int style) { this.style = style; }

    /** Styles that store a width factor per point; the others keep one constant width. */
    static boolean variable(int style) { return style == NoteInk.PEN || style == NoteInk.BALLPOINT || style == NoteInk.PENCIL; }

    /**
     * @param pressure 0..1 from the stylus; ignored unless {@code hasPressure}
     * @param tilt radians from upright (0) to lying flat (π/2)
     * @param speed density-independent pixels per millisecond on screen
     */
    float next(float pressure, boolean hasPressure, float tilt, float speed) {
        float p = hasPressure ? clamp(pressure, 0, 1) : .5f;
        if (!(speed >= 0)) speed = 0;
        float target;
        switch (style) {
            case NoteInk.PEN: {
                float body = hasPressure ? .3f + 1.05f * (float) Math.pow(p, .75) : .95f;
                float fast = clamp(speed / 2.6f, 0, 1);
                target = body * (1 - .42f * fast);
                break;
            }
            case NoteInk.BALLPOINT:
                target = hasPressure ? .93f + .14f * p : 1f;
                break;
            case NoteInk.PENCIL: {
                float lean = clamp((float) (tilt / (Math.PI / 2)), 0, 1);
                target = .7f + .85f * (float) Math.pow(lean, 1.4) + (hasPressure ? .2f * (p - .5f) : 0);
                break;
            }
            default:
                return 1;
        }
        target = clamp(target, .2f, NoteInk.MAX_FACTOR);
        // Width follows input gradually so a single noisy sample cannot notch the stroke.
        smoothed = count == 0 ? target : smoothed + (style == NoteInk.PEN ? .3f : .45f) * (target - smoothed);
        count++;
        // A pen lands lightly: the first points grow into the stroke.
        float entry = style == NoteInk.PEN && count <= 3 ? .55f + .15f * count : 1;
        return clamp(smoothed * entry, NoteInk.MIN_FACTOR, NoteInk.MAX_FACTOR);
    }

    /** Lift-off: a fountain pen thins into a point over its last few samples. Edits in place. */
    void finish(float[] factors, int length) {
        if (style != NoteInk.PEN || length < 3) return;
        int taper = Math.min(TAPER_POINTS, length - 1);
        for (int i = 0; i < taper; i++) {
            float keep = .28f + .72f * (i + 1) / (float) (taper + 1); // i = 0 is the last point
            int index = length - 1 - i;
            factors[index] = Math.max(NoteInk.MIN_FACTOR, factors[index] * keep);
        }
    }

    /** Pencil shading for a whole stroke: harder and more upright is darker. Returns alpha 0..255. */
    static int pencilAlpha(float meanPressure, boolean hasPressure, float meanTilt) {
        float p = hasPressure ? clamp(meanPressure, 0, 1) : .55f;
        float lean = clamp((float) (meanTilt / (Math.PI / 2)), 0, 1);
        return Math.round(clamp(.5f + .42f * p - .2f * lean, .34f, .9f) * 255);
    }

    private static float clamp(float value, float low, float high) { return value != value ? low : Math.max(low, Math.min(high, value)); }
}
