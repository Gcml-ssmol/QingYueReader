package cn.qingyue.pdf;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/** Fit whole tools between the fixed controls. Each page uses the same pixel rounding. */
final class ToolScrollView extends HorizontalScrollView {
    private int slots, pageWidth;
    private boolean touching;
    private final Runnable settle = this::snap;

    ToolScrollView(Context context) {
        super(context);
        setFillViewport(true);
        setHorizontalScrollBarEnabled(true);
        setScrollbarFadingEnabled(true);
        setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);
        setScrollBarSize(Math.max(1,UiMetrics.dp(context,1.5f)));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        if (width > 0 && MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY
                && getChildCount() == 1 && getChildAt(0) instanceof LinearLayout) {
            LinearLayout row = (LinearLayout)getChildAt(0);
            int minimum = UiMetrics.touch(getContext());
            for (int i=0; i<row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                if (child instanceof IconButton) minimum = Math.max(minimum, ((IconButton)child).toolWidth());
            }
            slots = Math.max(1, width / minimum);
            pageWidth = width;
            // On large tablets, keep a short row together instead of stretching the buttons.
            int cells = row.getChildCount();
            boolean fits = cells > 0 && slots >= cells;
            row.setGravity(Gravity.CENTER);
            for (int i=0; i<cells; i++) {
                View child = row.getChildAt(i);
                int target = fits ? Math.min(width/cells,Math.max(minimum,UiMetrics.dp(getContext(),64)))
                        : boundary(i+1) - boundary(i);
                if (child.getLayoutParams().width != target) {
                    child.getLayoutParams().width = target;
                    child.forceLayout();
                    row.forceLayout();
                }
            }
        }
        super.onMeasure(widthSpec,heightSpec);
    }
    private int boundary(int index) { return Math.round(index * (float)pageWidth / slots); }
    private void snap() {
        if (touching || pageWidth<=0 || slots<=0) return;
        int target = boundary(Math.round(getScrollX() * (float)slots / pageWidth));
        if (target != getScrollX()) {
            if (NoteMotion.enabled(getContext())) smoothScrollTo(target,0);
            else scrollTo(target,0);
        }
    }
    private void scheduleSnap() {
        removeCallbacks(settle);
        if (!touching) postDelayed(settle,110);
    }
    @Override protected void onScrollChanged(int x,int y,int oldX,int oldY) {
        super.onScrollChanged(x,y,oldX,oldY);
        scheduleSnap();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action=e.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) { touching=true; removeCallbacks(settle); }
        if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
            touching=false;
            scheduleSnap();
        }
        return super.dispatchTouchEvent(e);
    }
    @Override protected void onDetachedFromWindow() {
        removeCallbacks(settle);
        super.onDetachedFromWindow();
    }
}
