package cn.qingyue.pdf;

/** User zoom is relative to the fitted viewport, independent of screen pixel density. */
final class ZoomLimits {
    static final int MIN_PERCENT = 50, MAX_PERCENT = 300, INFINITE_MAX_PERCENT = 1000;
    static final double MIN = MIN_PERCENT / 100.0, MAX = MAX_PERCENT / 100.0;
    private ZoomLimits() { }
    static double clamp(double ratio) {
        return Double.isNaN(ratio) ? 1 : Math.max(MIN, Math.min(MAX, ratio));
    }
    static int percent(double ratio) { return (int)Math.round(clamp(ratio) * 100); }
    /** PDF pinch has a firm lower bound and offers resistance above the maximum. */
    static float pdfPinchScale(float raw) {
        if (Float.isNaN(raw)) return 1;
        if (raw < MIN) return (float)MIN;
        if (raw <= MAX) return raw;
        return (float)(MAX * (1 + .22 * (1 - MAX / raw)));
    }
    // Keep the existing note format's absolute scale valid (.025..32).
    static double noteBase(double fittedScale) {
        if (Double.isNaN(fittedScale) || Double.isInfinite(fittedScale)) return 1;
        return Math.max(.05, Math.min(32.0 / MAX, fittedScale));
    }
    static double noteScale(double absoluteScale, double base) {
        return base * clamp(absoluteScale / base);
    }
    /** Infinite notes may zoom farther, while the persisted v3 absolute scale stays <=32. */
    static double noteInfiniteScale(double absoluteScale, double base) {
        if (Double.isNaN(absoluteScale) || Double.isInfinite(absoluteScale)) return base;
        return Math.max(base * MIN, Math.min(Math.min(32, base * INFINITE_MAX_PERCENT / 100.0), absoluteScale));
    }
}
