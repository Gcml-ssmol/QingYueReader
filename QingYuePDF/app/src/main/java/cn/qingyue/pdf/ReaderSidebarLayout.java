package cn.qingyue.pdf;

/** Width policy shared by the PDF and note rails, independent of Android pixels. */
final class ReaderSidebarLayout {
    private ReaderSidebarLayout() {}
    static boolean canDock(int widthDp) { return widthDp >= 600; }
    static int width(int widthDp) {
        if (!canDock(widthDp)) return 0;
        return Math.max(112, Math.min(168, widthDp / 6));
    }

    static int width(int widthDp, float fontScale) {
        int normal = width(widthDp);
        int enlarged = Math.round(normal * Math.max(1f, Math.min(2f, fontScale)));
        return Math.min(enlarged, Math.max(0, Math.min(216, widthDp - 480)));
    }

    static boolean canDock(int widthDp, int bodyHeightDp, float fontScale) {
        int minimumHeight = fontScale > 1.3f ? 300 : 240;
        return canDock(widthDp) && bodyHeightDp >= minimumHeight;
    }
}
