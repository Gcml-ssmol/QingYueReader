package cn.qingyue.pdf;

/**
 * Conservative short-horizon pen predictor for devices without a system motion predictor.
 * It extrapolates the latest velocity only while the recent direction agrees with the slightly
 * older one, so corners and stops produce no tail instead of an overshoot. Pure Java: JVM-testable.
 */
final class StrokePredictor {
    private static final int CAPACITY = 12;
    private static final long WINDOW_MS = 48, RECENT_MS = 6, STALE_MS = 24;
    private static final float MIN_SPEED = .05f; // px per ms
    private final long[] times = new long[CAPACITY];
    private final float[] xs = new float[CAPACITY], ys = new float[CAPACITY];
    private int count, next;

    void reset() { count = 0; next = 0; }

    void add(long timeMs, float x, float y) {
        if (Float.isNaN(x)||Float.isNaN(y)||Float.isInfinite(x)||Float.isInfinite(y))return;
        if (count > 0 && timeMs < time(0)) return;
        if (count > 0 && timeMs == time(0)) { // Same timestamp: keep only the newest position.
            int last = (next + CAPACITY - 1) % CAPACITY;
            xs[last] = x; ys[last] = y;
            return;
        }
        times[next] = timeMs; xs[next] = x; ys[next] = y;
        next = (next + 1) % CAPACITY;
        if (count < CAPACITY) count++;
    }

    /** @param out receives the predicted x,y. Returns false when no trustworthy prediction exists. */
    boolean predict(long nowMs, float horizonMs, float maxDistance, float[] out) {
        if (count < 3 || !(horizonMs > 0) || !(maxDistance > 0)) return false;
        long newest = time(0);
        if (nowMs - newest > STALE_MS) return false;
        int recent = -1, oldest = -1;
        for (int back = 1; back < count; back++) {
            long age = newest - time(back);
            if (age > WINDOW_MS) break;
            if (recent < 0 && age >= RECENT_MS) recent = back;
            oldest = back;
        }
        if (recent < 0 || oldest <= recent) return false;
        float x = xs[index(0)], y = ys[index(0)];
        float recentDt = newest - time(recent), windowDt = newest - time(oldest);
        float rx = (x - xs[index(recent)]) / recentDt, ry = (y - ys[index(recent)]) / recentDt;
        float wx = (x - xs[index(oldest)]) / windowDt, wy = (y - ys[index(oldest)]) / windowDt;
        float recentSpeed = (float) Math.hypot(rx, ry), windowSpeed = (float) Math.hypot(wx, wy);
        if (recentSpeed < MIN_SPEED || windowSpeed < MIN_SPEED) return false;
        float agreement = (rx * wx + ry * wy) / (recentSpeed * windowSpeed);
        if (agreement <= .6f) return false;
        float confidence = Math.min(1f, (agreement - .6f) / .35f);
        if (recentSpeed < windowSpeed) confidence *= recentSpeed / windowSpeed; // Slowing down: shorten.
        float dx = rx * horizonMs * confidence, dy = ry * horizonMs * confidence;
        float distance = (float) Math.hypot(dx, dy);
        if (distance < .5f) return false;
        if (distance > maxDistance) { dx *= maxDistance / distance; dy *= maxDistance / distance; }
        out[0] = x + dx; out[1] = y + dy;
        return true;
    }

    private int index(int back) { return (next + CAPACITY * 2 - 1 - back) % CAPACITY; }
    private long time(int back) { return times[index(back)]; }
}
