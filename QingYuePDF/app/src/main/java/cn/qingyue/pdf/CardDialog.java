package cn.qingyue.pdf;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import static cn.qingyue.pdf.NoteDialogs.*;

/** Keyboard-aware, bounded, single-completion dialog shared by all three editors. */
final class CardDialog extends Dialog {
    final Activity owner;
    final LinearLayout body;
    private ViewTreeObserver.OnGlobalLayoutListener listener;
    private int width, height;
    private boolean completed;

    private final int preferredWidth, margin;
    private final LinearLayout top, bottom;
    boolean holdSize;
    CardDialog(Activity owner) {this(owner,390,32);}
    CardDialog(Activity owner,int preferredWidth,int margin) {
        this(owner,preferredWidth,margin,null,null,null);
    }

    /** Tool palettes use fixed controls, leaving only the icon grids scrollable. */
    CardDialog(Activity owner,int preferredWidth,int margin,ScrollView scroller,LinearLayout top,LinearLayout bottom) {
        super(owner, resolveTheme(owner));
        this.top=top;
        this.bottom=bottom;
        this.owner = owner;this.preferredWidth=preferredWidth;this.margin=margin;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        body = column(owner);
        body.setPadding(dp(owner, 20), dp(owner, preferredWidth==420?20:21), dp(owner, 20), dp(owner, 22));
        body.setFocusableInTouchMode(true);
        ScrollView scroll = scroller==null?new ScrollView(owner):scroller;
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        View surface=scroll;
        if (top!=null) {
            LinearLayout frame=column(owner);
            frame.addView(top,new LinearLayout.LayoutParams(-1,-2));
            frame.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
            frame.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
            surface=frame;
        }
        surface.setBackground(shape(owner, AppColors.SURFACE, 22));
        surface.setClipToOutline(true);
        setContentView(surface, new ViewGroup.LayoutParams(-1, -1));
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);
            window.setDimAmount(0.25f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
    }

    @Override public void show() {
        super.show();
        body.requestFocus();
        if (getWindow() != null && listener == null) {
            listener = this::fitWindow;
            getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(listener);
        }
        fitWindow();
    }

    void complete(Runnable action) {
        if(completed||!isShowing())return;
        completed=true;
        dismiss();
        if (!owner.isFinishing() && !owner.isDestroyed() && action != null) action.run();
    }

    private void fitWindow() {
        if (holdSize || getWindow() == null) return;
        Rect visible = UiMetrics.visibleFrame(owner.getWindow().getDecorView(), getWindow().getDecorView());
        if (visible.width() <= 0 || visible.height() <= 0) return;
        int nextWidth = top==null ? UiMetrics.dialogWidth(owner,visible.width(),preferredWidth,margin)
                : Math.max(1,Math.min(dp(owner,preferredWidth),visible.width()-dp(owner,margin)));
        int exact=View.MeasureSpec.makeMeasureSpec(nextWidth,View.MeasureSpec.EXACTLY);
        int natural=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
        body.measure(exact,natural);
        int extent=body.getMeasuredHeight();
        if (top!=null) {
            top.measure(exact,natural);
            bottom.measure(exact,natural);
            extent+=top.getMeasuredHeight()+bottom.getMeasuredHeight();
        }
        int nextHeight = Math.max(1,Math.min(extent,visible.height()-dp(owner,margin)));
        if (nextWidth != width || nextHeight != height) {
            width = nextWidth;
            height = nextHeight;
            getWindow().setLayout(width, height);
        }
    }

    private void release() {
        if (getWindow() != null && listener != null) {
            ViewTreeObserver observer = getWindow().getDecorView().getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnGlobalLayoutListener(listener);
            listener = null;
        }
        View focused = getCurrentFocus();
        if (focused instanceof EditText) {
            InputMethodManager keyboard = (InputMethodManager) owner.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
    }

    @Override public void dismiss() { release(); super.dismiss(); }
    @Override protected void onStop() { release(); super.onStop(); }

    private static int resolveTheme(Context context) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.alertDialogTheme, value, true);
        return value.resourceId;
    }
}
