package cn.qingyue.pdf;

/** Palm policy for the two-finger undo tap. Coordinates use 10 px per millimetre. */
public final class PalmGuardTest {
    private static final float MM = 10;
    private static void check(boolean b, String s) { if (!b) throw new AssertionError(s); }
    private static PalmGuard guard() { return new PalmGuard(MM); }
    /** A typical deliberate tap: two fingertips 20 mm apart, centred at (cx, cy) in millimetres. */
    private static int tap(PalmGuard g, long t, float cx, float cy) {
        return g.tap(t, (cx - 10) * MM, cy * MM, (cx + 10) * MM, cy * MM);
    }

    public static void main(String[] args) {
        PalmGuard g = guard();
        check(tap(g, 5000, 100, 100) == PalmGuard.OK, "finger-only use is unchanged");
        check(g.tap(5000, 0, 0, 100 * MM, 0) == PalmGuard.OK, "finger-only use keeps wide taps");

        // Pen hovering at (100, 100) mm.
        g = guard(); g.pen(9, 1000, 100 * MM, 100 * MM); g.pen(7, 1010, 100 * MM, 100 * MM);
        check(tap(g, 1100, 115, 120) == PalmGuard.PEN_NEARBY, "little finger and palm below the hovering nib");
        check(tap(g, 1100, 140, 100) == PalmGuard.PEN_NEARBY, "side of the hand beside the nib");
        check(tap(g, 1100, -60, 110) == PalmGuard.OK, "other hand far from the nib still undoes");
        check(tap(g, 1100, 100, 60) == PalmGuard.OK, "a tap clearly above the writing line still undoes");
        check(tap(g, 1100, 100, 92) == PalmGuard.PEN_NEARBY, "a tap only just above the nib is the writing hand");

        // Pen leaves hover range at 1000 ms; its last position keeps marking the hand for a while.
        g = guard(); g.pen(10, 1000, 100 * MM, 100 * MM);
        check(!g.nearHover(1001, 110 * MM, 125 * MM), "a departed pen does not act as a hovering pen");
        check(tap(g, 2500, 110, 125) == PalmGuard.OK, "two new fingertips can request undo after the pen left");
        check(tap(g, 2500, -60, 100) == PalmGuard.OK, "1.5 s after the pen left, other hand");
        check(tap(g, 1000 + PalmGuard.PEN_NEAR_MS, 110, 125) == PalmGuard.OK, "after the near window the gesture is back");

        // Devices without hover: DOWN, MOVE, UP only.
        g = guard(); g.pen(0, 1000, 100 * MM, 100 * MM); g.pen(2, 1200, 102 * MM, 101 * MM); g.pen(1, 1300, 102 * MM, 101 * MM);
        check(!g.nearHover(1301, 112 * MM, 125 * MM), "a lifted nib does not block a new contact");
        check(tap(g, 1700, 112, 125) == PalmGuard.OK, "a stationary fingertip pair after a lift can request undo");

        // A lost HOVER_EXIT does not block the gesture forever.
        g = guard(); g.pen(7, 1000, 100 * MM, 100 * MM);
        check(tap(g, 1000 + PalmGuard.PEN_NEAR_MS + 1, 110, 125) == PalmGuard.OK, "stale hover expires");

        // Pen activity during the tap (event times out of order across streams) counts as now.
        g = guard(); g.pen(2, 2000, 100 * MM, 100 * MM);
        check(tap(g, 1950, 110, 125) == PalmGuard.PEN_NEARBY, "pen moving while fingers land");

        // While the nib is fresh, rule out unlikely pairs even far from the writing hand.
        g = guard(); g.pen(10, 0, 100 * MM, 100 * MM);
        check(g.tap(500, 0, 0, 70 * MM, 0) == PalmGuard.SPREAD, "palm heel plus little finger, 70 mm apart");
        check(g.tap(500, 0, 0, 5 * MM, 0) == PalmGuard.SPREAD, "one palm split into two blobs");
        check(g.tap(500, 0, 0, 20 * MM, 0) == PalmGuard.OK, "two fingertips 20 mm apart");
        check(g.tap(9000, 0, 0, 70 * MM, 0) == PalmGuard.OK, "wide tap works again after stylus use");
        check(g.tap(9000, 0, 0, 5 * MM, 0) == PalmGuard.OK, "close tap works again after stylus use");

        // Hover with no known position (a pen that reports NaN coordinates).
        g = guard(); g.pen(9, 1000, Float.NaN, Float.NaN);
        check(tap(g, 1100, 0, 0) == PalmGuard.PEN_UNKNOWN, "unknown nib while the pen is in range");

        g.reset();
        check(g.tap(9000, 0, 0, 100 * MM, 0) == PalmGuard.OK, "reset returns to finger-only behaviour");

        // Optional second-tap rule.
        PalmGuard.Repeat r = new PalmGuard.Repeat(MM);
        check(!r.tap(1000, 1150, 50 * MM, 50 * MM), "first tap only arms");
        check(r.tap(1400, 1550, 55 * MM, 52 * MM), "second tap nearby within the gap undoes");
        check(!r.tap(1700, 1850, 55 * MM, 52 * MM), "a third tap starts a new pair");
        r.reset();
        check(!r.tap(1000, 1150, 50 * MM, 50 * MM) && !r.tap(1400, 1550, 120 * MM, 50 * MM), "second tap far away does not pair");
        r.reset();
        check(!r.tap(1000, 1150, 50 * MM, 50 * MM) && !r.tap(1000 + 150 + PalmGuard.Repeat.GAP_MS + 1, 1700, 50 * MM, 50 * MM), "late second tap does not pair");

        check(Math.abs(PalmGuard.pxPerMm(264, 264, 320) - 264 / 25.4f) < 1e-3, "real panel dpi is used");
        check(Math.abs(PalmGuard.pxPerMm(0, 0, 320) - 320 / 25.4f) < 1e-3, "placeholder dpi falls back to density");
        System.out.println("PASS: palm near nib (hover, after lift, no-hover devices), other-hand undo, above-line taps, stale hover, out-of-order times, fingertip spread, unknown nib, reset, second-tap rule, dpi fallback");
    }
}
