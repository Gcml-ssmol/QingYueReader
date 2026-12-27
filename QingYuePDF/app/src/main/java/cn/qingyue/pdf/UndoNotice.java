package cn.qingyue.pdf;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A short, window-local redo action for the exact edit that a finger gesture undid. */
final class UndoNotice implements View.OnAttachStateChangeListener {
    interface Available { boolean now(); }

    private View anchor;
    private LinearLayout bar;
    private Available available;
    private final Runnable hide = this::dismiss;

    static String buttonDescription(String label, boolean enabled, boolean twice) {
        if (!enabled) return label;
        return label + (twice ? "，也可用双指连续轻点两次" : "，也可用双指轻点一次");
    }

    void show(View target, Available valid, Runnable redo) {
        dismiss();
        if (!target.isAttachedToWindow() || !valid.now()) return;
        View root = target.getRootView().findViewById(android.R.id.content);
        if (!(root instanceof FrameLayout) || target.getWidth() <= 0 || target.getHeight() <= 0) return;
        FrameLayout content = (FrameLayout) root;
        Context context = target.getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiMetrics.dp(context, 16), 0, UiMetrics.dp(context, 4), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppColors.INK);
        background.setCornerRadius(UiMetrics.dp(context, 20));
        row.setBackground(background);
        row.setElevation(UiMetrics.dp(context, 6));
        row.setClickable(true);  // Cover only the notice itself. Touch elsewhere still reaches the canvas.
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        TextView text = new TextView(context);
        text.setText("已撤销");
        text.setTextColor(AppColors.SURFACE);
        text.setTextSize(15);
        row.addView(text);
        Button button = new Button(context);
        button.setText("重做");
        button.setContentDescription("重做刚才撤销的操作");
        button.setTextColor(AppColors.SURFACE);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setMinWidth(UiMetrics.dp(context, 64));
        button.setMinHeight(UiMetrics.dp(context, 48));
        button.setPadding(UiMetrics.dp(context, 12), 0, UiMetrics.dp(context, 12), 0);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xffffffff);
        mask.setCornerRadius(UiMetrics.dp(context, 18));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888), null, mask));
        button.setOnClickListener(v -> {
            if (bar != row) return;
            boolean canRedo = valid.now();
            dismiss();
            if (canRedo) redo.run();
        });
        LinearLayout.LayoutParams buttonSize = new LinearLayout.LayoutParams(-2, -2);
        buttonSize.leftMargin = UiMetrics.dp(context, 8);
        row.addView(button, buttonSize);

        int[] origin = new int[2], canvas = new int[2];
        content.getLocationInWindow(origin);
        target.getLocationInWindow(canvas);
        int width = Math.min(content.getWidth(), target.getWidth());
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        int left = canvas[0] - origin[0] + (target.getWidth() - row.getMeasuredWidth()) / 2;
        placement.leftMargin = Math.max(0, Math.min(left, content.getWidth() - row.getMeasuredWidth()));
        placement.bottomMargin = Math.max(0, content.getHeight() - target.getHeight() - (canvas[1] - origin[1]))
                + UiMetrics.dp(context, 16);
        content.addView(row, placement);
        anchor = target;
        bar = row;
        available = valid;
        target.addOnAttachStateChangeListener(this);
        NoteMotion.enter(row);
        AccessibilityManager manager = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        int duration = 3000;
        if (manager != null && Build.VERSION.SDK_INT >= 29) {
            duration = manager.getRecommendedTimeoutMillis(duration,
                    AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
        } else if (manager != null && manager.isTouchExplorationEnabled()) {
            duration = 10000;
        }
        target.postDelayed(hide, duration);
        target.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        target.announceForAccessibility("已撤销，可点重做恢复");
    }

    void refresh() {
        if (available != null && !available.now()) dismiss();
    }

    void dismiss() {
        if (anchor == null) return;
        anchor.removeCallbacks(hide);
        anchor.removeOnAttachStateChangeListener(this);
        anchor = null;
        if (bar.getParent() instanceof FrameLayout) ((FrameLayout) bar.getParent()).removeView(bar);
        bar = null;
        available = null;
    }

    @Override public void onViewAttachedToWindow(View v) { }
    @Override public void onViewDetachedFromWindow(View v) { dismiss(); }
}
