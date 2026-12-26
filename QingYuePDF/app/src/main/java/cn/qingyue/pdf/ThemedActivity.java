package cn.qingyue.pdf;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Gravity;
import android.widget.FrameLayout;

/** Recreates only the resumed screen when display preferences have changed. */
public class ThemedActivity extends Activity {
    private int paletteRevision;
    /** Keep labels beside their controls on wide windows as the available width changes. */
    protected void setFormContent(View content) {
        final int maxWidth = UiMetrics.dp(this, 720);
        FrameLayout frame = new FrameLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int available = MeasureSpec.getSize(widthSpec);
                content.getLayoutParams().width = Math.min(available, maxWidth);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        frame.setBackgroundColor(AppColors.BACKGROUND);
        frame.addView(content, new FrameLayout.LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(frame);
    }
    @Override protected void onCreate(Bundle state) {
        AppColors.apply(this);
        paletteRevision = AppColors.revision();
        String theme = AppColors.isClassic() ? (AppColors.isDark() ? "DarkAppTheme" : "AppTheme")
                : (AppColors.isDark() ? "CreamDarkAppTheme" : "CreamAppTheme");
        int style = getResources().getIdentifier(theme, "style", getPackageName());
        if (style != 0) setTheme(style);
        super.onCreate(state);
    }
    @Override protected void onPostCreate(Bundle state) {
        super.onPostCreate(state); applyChrome();
        NoteMotion.applyActivityTransition(this, true);
    }
    protected final boolean paletteIsCurrent() { return paletteRevision == AppColors.revision(); }

    @Override protected void onResume() {
        super.onResume();
        AppColors.apply(this);
        if (paletteRevision != AppColors.revision()) {
            // Paint the window in the new palette first, so the rebuild does not flash the old one.
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(AppColors.BACKGROUND));
            applyChrome();
            recreate(); return;
        }
        applyChrome();
    }
    @Override protected void onPostResume() { super.onPostResume(); applyChrome(); }
    @Override public void finish() {
        super.finish();
        NoteMotion.applyActivityTransition(this, false);
    }
    private void applyChrome() {
        getWindow().setStatusBarColor(AppColors.BACKGROUND);
        getWindow().setNavigationBarColor(Build.VERSION.SDK_INT >= 27 ? AppColors.BACKGROUND
                : AppColors.isClassic() ? 0xff36291f : 0xff2d241e);
        View decor = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int bars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(AppColors.isDark() ? 0 : bars, bars);
                return;
            }
        }
        int flags = decor.getSystemUiVisibility();
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 27) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (!AppColors.isDark()) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }
}
