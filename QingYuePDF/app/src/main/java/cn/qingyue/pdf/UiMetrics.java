package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Rect;
import android.util.TypedValue;
import android.view.View;

/** Small shared scale for new screen chrome; document and PDF coordinates stay separate. */
public final class UiMetrics {
    private UiMetrics() { }

    public static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    public static float sp(Context context, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value,
                context.getResources().getDisplayMetrics());
    }

    public static int touch(Context context) { return dp(context, 48); }
    static int dialogWidth(Context context, int visibleWidth, int compactDp, int marginDp) {
        int preferred = visibleWidth >= dp(context, 600) ? 520 : compactDp;
        return Math.max(1, Math.min(dp(context, preferred), visibleWidth - dp(context, marginDp)));
    }

    static Rect visibleFrame(View host, View window) {
        Rect visible = new Rect();
        window.getWindowVisibleDisplayFrame(visible);
        if (visible.isEmpty()) host.getWindowVisibleDisplayFrame(visible);
        if (host.getWidth() > 0 && host.getHeight() > 0) {
            int[] origin = new int[2];
            host.getLocationOnScreen(origin);
            Rect bounds = new Rect(origin[0], origin[1], origin[0] + host.getWidth(), origin[1] + host.getHeight());
            if (!visible.intersect(bounds)) visible.set(bounds);
        }
        return visible;
    }

    static int measuredHeightDp(View body) {
        return body.getHeight() > 0
                ? Math.round(body.getHeight() / body.getResources().getDisplayMetrics().density)
                : body.getResources().getConfiguration().screenHeightDp;
    }
    public static int cardRadius(Context context) { return dp(context, AppColors.isClassic() ? 18 : 14); }
}
