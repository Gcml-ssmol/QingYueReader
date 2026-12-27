package cn.qingyue.pdf;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static cn.qingyue.pdf.AppColors.*;

/** Small layout primitives shared by settings and its temporary writing surface. */
final class SettingsViews {
    final Context context;
    SettingsViews(Context context) { this.context = context; }

    int dp(float value) { return UiMetrics.dp(context, value); }
    int sp(float value) { return (int)Math.ceil(UiMetrics.sp(context, value)); }
    int highlight() { return isDark() ? 0xff493326 : isClassic() ? SOFT : 0xfff9ebdf; }

    LinearLayout box(boolean vertical) {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        result.setBaselineAligned(false);
        if (!vertical) result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }
    LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }
    void gap(LinearLayout row, int size) {
        boolean vertical = row.getOrientation() == LinearLayout.VERTICAL;
        row.addView(new View(context), new LinearLayout.LayoutParams(vertical ? 1 : dp(size), vertical ? dp(size) : 1));
    }
    void rule(LinearLayout column) {
        View line = new View(context);
        line.setBackgroundColor(BORDER);
        column.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(.6f))));
    }
    TextView text(String label, int size, int color, boolean bold) {
        TextView t = new TextView(context);
        t.setText(label);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    GradientDrawable shape(int color, int radius, int border) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        if (border != 0) result.setStroke(Math.max(1,dp(border == ACCENT ? 1.6f : .75f)), border);
        return result;
    }
    void clickable(View v, int color, int radius, int border, Runnable action) {
        v.setFocusable(true);
        v.setMinimumHeight(dp(48));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf((ACCENT & 0x00ffffff) | 0x24000000),
                shape(color, radius, border), shape(Color.WHITE, radius, 0)));
        v.setOnClickListener(ignored -> action.run());
    }
    ImageView icon(String name, int size, int color) {
        ImageView view = new ImageView(context);
        view.setImageDrawable(LineIcons.get(context, name));
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setColorFilter(color);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return view;
    }
    IconButton button(String name, String label, Runnable action) {
        IconButton v = new IconButton(context, name, label);
        v.setOnClickListener(ignored -> action.run());
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        return v;
    }
    ImageView radio(boolean checked) {
        ImageView dot = icon("tick", 18, ON_ACCENT);
        if (!checked) dot.setImageDrawable(null);
        dot.setPadding(dp(2), dp(2), dp(2), dp(2));
        dot.setBackground(shape(checked ? ACCENT : SURFACE, 12, checked ? 0 : MUTED));
        return dot;
    }

    /** Render both halves from the same two bundled previews. There is no user content here. */
    View preview(int mode) {
        return new View(context) {
            final Drawable light = sample("light"), dark = sample("dark");
            private Drawable sample(String mode) {
                int id = context.getResources().getIdentifier("sample_" + mode, "drawable", context.getPackageName());
                return context.getDrawable(id).mutate();
            }
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int w = MeasureSpec.getSize(widthSpec);
                setMeasuredDimension(w, Math.max(dp(56), Math.min(dp(178), Math.round(w / 1.92f))));
            }
            @Override protected void onDraw(Canvas c) {
                int w = getWidth(), h = getHeight();
                if (mode != 2) {
                    light.setBounds(0, 0, w, h);
                    light.draw(c);
                }
                if (mode != 1) {
                    c.save();
                    if (mode == 0) c.clipRect(w/2, 0, w, h);
                    dark.setBounds(0, 0, w, h);
                    dark.draw(c);
                    c.restore();
                }
            }
        };
    }

    /** A paper swatch or the illustrative pen sample. The full try-out uses NoteCanvasView. */
    View paper(int tone, boolean example) {
        View view = new View(context) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path stroke = new Path();
            @Override protected void onDraw(Canvas c) {
                int w = getWidth(), h = getHeight();
                int step = dp(example ? 22 : 8);
                paint.setColor(tone == Color.WHITE ? 0xffe8e8e8 : PAPER_GRID);
                paint.setStrokeWidth(Math.max(1,dp(.7f)));
                for (int x = w/2 % step; x < w; x += step) c.drawLine(x,0,x,h,paint);
                for (int y = h/2 % step; y < h; y += step) c.drawLine(0,y,w,y,paint);
                if (!example) return;
                c.save();
                c.translate(w/2f,h/2f);
                float scale = Math.min(getResources().getDisplayMetrics().density,w/354f);
                c.scale(scale,scale);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(3.2f);
                paint.setColor(0xff342e28);
                stroke.rewind();
                stroke.moveTo(-137,10);
                stroke.cubicTo(-15,-53,-115,6,-100,15);
                stroke.cubicTo(-90,29,7,-34,13,-19);
                stroke.cubicTo(19,-7,-46,24,-14,16);
                stroke.cubicTo(38,6,92,-25,137,-12);
                c.drawPath(stroke,paint);
                c.restore();
            }
        };
        view.setBackground(shape(tone,example ? 12 : 4,0xffded9cf));
        view.setClipToOutline(true);
        return view;
    }
}
