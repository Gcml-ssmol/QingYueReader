package cn.qingyue.pdf;

/**
 * One Euro filter for a 2D pointer: heavy smoothing while the pen moves slowly (hand tremor),
 * almost none while it moves fast (no trailing). Casiez, Roussel and Vogel, CHI 2012.
 */
final class OneEuroFilter {
    private final double minCutoff, beta, derivativeCutoff;
    private boolean started;
    private double x, y, dx, dy;
    private long time;

    /** @param minCutoff Hz at rest. @param beta cutoff gained per unit of speed (units per second). */
    OneEuroFilter(double minCutoff, double beta, double derivativeCutoff) {
        this.minCutoff = minCutoff; this.beta = beta; this.derivativeCutoff = derivativeCutoff;
    }

    static OneEuroFilter forStrength(int setting){
        switch(setting){
            case 0:return new OneEuroFilter(0,0,1);
            case 1:return new OneEuroFilter(6,.095,1);
            case 3:return new OneEuroFilter(1.35,.024,1);
            default:return new OneEuroFilter(2,.05,1);
        }
    }
    void reset() { started = false; }
    double x() { return x; }
    double y() { return y; }

    /** Feeds one raw sample; read the result from {@link #x()} and {@link #y()}. */
    void filter(long timeMs, double rawX, double rawY) {
        if (!started || minCutoff == 0) { started = true; x = rawX; y = rawY; dx = dy = 0; time = timeMs; return; }
        double dt = (timeMs - time) / 1000.0;
        if (!(dt > 0)) dt = 1 / 240.0; // Batched samples can share a timestamp.
        if (dt > .1) { x = rawX; y = rawY; dx = dy = 0; time = timeMs; return; } // A pause: do not drag the old position along.
        time = timeMs;
        double da = alpha(derivativeCutoff, dt);
        dx += da * ((rawX - x) / dt - dx);
        dy += da * ((rawY - y) / dt - dy);
        double a = alpha(minCutoff + beta * Math.hypot(dx, dy), dt);
        x += a * (rawX - x);
        y += a * (rawY - y);
    }

    private static double alpha(double cutoff, double dt) {
        double tau = 1 / (2 * Math.PI * cutoff);
        return 1 / (1 + tau / dt);
    }
}
