package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

/** Compact, density-independent toolbar icons with a full-size touch target. */
public final class IconButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint caption = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics captionMetrics = new Paint.FontMetrics();
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final String kind;
    private final Drawable glyph;
    private Drawable selectedMark;
    private boolean active;
    private int tint = AppColors.INK;
    private boolean customTint;
    private String visualLabel;
    private final String title;
    private int inkSample;

    public IconButton(Context context, String kind, String label) {
        super(context);
        this.kind = kind;
        this.title = label;
        glyph = LineIcons.get(context, kind);
        caption.setTextAlign(Paint.Align.CENTER);
        caption.setTextSize(UiMetrics.sp(context, 10));
        setContentDescription(label);
        setClickable(true);
        setFocusable(true);
        setMinimumWidth(UiMetrics.touch(context));
        setMinimumHeight(UiMetrics.touch(context));
        setOnLongClickListener(v -> {
            Toast.makeText(getContext(), getContentDescription(), Toast.LENGTH_SHORT).show();
            return true;
        });
    }

    public void setActive(boolean active) {
        this.active = active;
        setSelected(active);
        invalidate();
    }

    public void setTint(int color) {
        tint = color;
        customTint = true;
        invalidate();
    }

    /** The palette in a tool strip retains a live color sample and a spoken hex value. */
    void setInkSample(int color) {
        color |= 0xff000000;
        if (inkSample == color) return;
        inkSample = color;
        setContentDescription(title + String.format(java.util.Locale.ROOT, "，#%06X", color & 0xffffff));
        invalidate();
    }

    void addTool(android.widget.LinearLayout strip, String label, int heightDp) {
        setVisualLabel(label);
        strip.addView(this,new android.widget.LinearLayout.LayoutParams(-2,dp(heightDp)));
    }

    /** Optional short caption for the spacious paper-style tool strip. */
    public void setVisualLabel(String label) {
        if (android.text.TextUtils.equals(visualLabel, label)) return;
        visualLabel = label;
        requestLayout();
        invalidate();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    String toolKind() { return kind; }
    String caption() { return visualLabel==null ? title : visualLabel; }

    int toolWidth() {
        int width = UiMetrics.touch(getContext());
        if (!AppColors.isClassic() && visualLabel != null) {
            width = Math.max(dp(48), (int) Math.ceil(caption.measureText(visualLabel)) + dp(10));
        }
        return width;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(toolWidth(), widthSpec),
                resolveSize(UiMetrics.touch(getContext()), heightSpec));
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override public CharSequence getAccessibilityClassName() {
        return "android.widget.Button";
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setSelected(active);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float opacity = isEnabled() ? 1f : 0.32f;
        paint.setStyle(Paint.Style.FILL);
        if (active || isPressed() || isFocused()) {
            paint.setColor(active && glyph != null && !AppColors.isClassic()
                    ? (AppColors.isDark() ? 0xff493326 : 0xfff9ebdf)
                    : isPressed() || active ? AppColors.SOFT : AppColors.BACKGROUND);
            paint.setAlpha(Math.round(255 * opacity));
            float inset = dp(3);
            rect.set(inset, inset, getWidth() - inset, getHeight() - inset);
            canvas.drawRoundRect(rect, dp(12), dp(12), paint);
        }
        paint.setColor(customTint ? tint : active ? AppColors.ACCENT_DARK : AppColors.INK);
        paint.setAlpha(Math.round(((paint.getColor() >>> 24) & 255) * opacity));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(AppColors.isClassic() ? 1.8f : 1.55f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.save();
        caption.getFontMetrics(captionMetrics);
        float captionHeight = captionMetrics.bottom - captionMetrics.top;
        int gap = dp(2);
        boolean labeled = !AppColors.isClassic() && visualLabel != null && !visualLabel.isEmpty()
                && caption.measureText(visualLabel) <= getWidth() - dp(6)
                && dp(22) + gap + captionHeight + dp(4) <= getHeight();
        float size = dp(labeled ? 22 : 24);
        float groupHeight = labeled ? size + gap + captionHeight : size;
        float top = (getHeight() - groupHeight) / 2f;
        canvas.translate((getWidth() - size) / 2f, top);
        if (glyph != null) {
            int side = Math.round(size);
            if (active) {
                canvas.save();
                canvas.translate(1.67f * size / 28f, -.46f * size / 28f);
                canvas.scale(.88f, .88f);
            }
            drawGlyph(canvas, glyph, side);
            if (active) {
                canvas.restore();
                if (selectedMark == null) selectedMark = LineIcons.get(getContext(), "stroke_mark");
                drawGlyph(canvas, selectedMark, side);
            }
        } else {
            canvas.scale(size / 24f, size / 24f);
            drawIcon(canvas);
        }
        canvas.restore();
        if (inkSample != 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(AppColors.BORDER);
            canvas.drawCircle(getWidth()/2f+dp(8),top+size-dp(3),dp(5),paint);
            paint.setColor(inkSample);
            paint.setAlpha(Math.round(255*opacity));
            canvas.drawCircle(getWidth()/2f+dp(8),top+size-dp(3),dp(4),paint);
        }
        if (labeled) {
            caption.setColor(active ? AppColors.ACCENT_DARK : AppColors.MUTED);
            caption.setAlpha(Math.round(255 * opacity));
            canvas.drawText(visualLabel, getWidth() / 2f, top + size + gap - captionMetrics.top, caption);
        }
    }

    private void drawGlyph(Canvas c, Drawable image, int side) {
        image.setBounds(0, 0, side, side);
        image.setTint(paint.getColor());
        image.draw(c);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void poly(Canvas c, boolean close, float... points) {
        path.reset();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        if (close) path.close();
        c.drawPath(path, paint);
    }

    private void pen(Canvas c) {
        poly(c, true, 4, 20, 5.5f, 14.5f, 16.4f, 3.6f, 20.4f, 7.6f, 9.5f, 18.5f);
        line(c, 14, 6, 18, 10);
        line(c, 5.5f, 14.5f, 9.5f, 18.5f);
    }

    private void drawIcon(Canvas c) {
        switch (kind) {
            case "note":
                rect.set(5, 3, 20, 21);
                c.drawRoundRect(rect, 2, 2, paint);
                line(c, 8, 3, 8, 21);
                line(c, 2.5f, 7, 6, 7); line(c, 2.5f, 12, 6, 12); line(c, 2.5f, 17, 6, 17);
                line(c, 11, 8, 17, 8); line(c, 11, 12, 17, 12);
                break;
            case "page":
                poly(c, true, 6, 3, 14, 3, 19, 8, 19, 21, 6, 21);
                poly(c, false, 14, 3, 14, 8, 19, 8);
                line(c, 9, 12, 16, 12);
                line(c, 9, 16, 14, 16);
                break;
            case "grid":
                for (int row = 0; row < 2; row++) for (int col = 0; col < 2; col++) {
                    rect.set(3 + col * 10, 3 + row * 10, 10 + col * 10, 10 + row * 10);
                    c.drawRoundRect(rect, 1.2f, 1.2f, paint);
                }
                break;
            case "vertical":
                rect.set(5, 8, 19, 16);
                c.drawRoundRect(rect, 1.5f, 1.5f, paint);
                line(c, 12, 1, 12, 5);
                poly(c, false, 9.5f, 3.5f, 12, 1, 14.5f, 3.5f);
                line(c, 12, 19, 12, 23);
                poly(c, false, 9.5f, 20.5f, 12, 23, 14.5f, 20.5f);
                break;
            case "horizontal":
                rect.set(8, 5, 16, 19);
                c.drawRoundRect(rect, 1.5f, 1.5f, paint);
                line(c, 1, 12, 5, 12);
                poly(c, false, 3.5f, 9.5f, 1, 12, 3.5f, 14.5f);
                line(c, 19, 12, 23, 12);
                poly(c, false, 20.5f, 9.5f, 23, 12, 20.5f, 14.5f);
                break;
            case "book":
                path.reset();
                path.moveTo(12, 6);
                path.cubicTo(9, 3.5f, 5.5f, 3.5f, 3, 5);
                path.lineTo(3, 19);
                path.cubicTo(6, 17.5f, 9, 18, 12, 20);
                path.cubicTo(15, 18, 18, 17.5f, 21, 19);
                path.lineTo(21, 5);
                path.cubicTo(18.5f, 3.5f, 15, 3.5f, 12, 6);
                path.close();
                c.drawPath(path, paint);
                line(c, 12, 6, 12, 20);
                break;
            case "rename":
                pen(c);
                line(c, 13, 21, 21, 21);
                break;
            case "dropper":
                poly(c, true, 5, 14, 13.5f, 5.5f, 18.5f, 10.5f, 10, 19, 6, 19, 3, 21, 5, 17);
                poly(c, false, 12, 7, 16.5f, 2.5f, 21.5f, 7.5f, 17, 12);
                line(c, 11, 6, 18, 13);
                break;
            case "plus":
                line(c, 12, 5, 12, 19);
                line(c, 5, 12, 19, 12);
                break;
            case "import":
                line(c, 12, 3, 12, 15);
                poly(c, false, 7, 10, 12, 15, 17, 10);
                poly(c, false, 4, 17, 4, 21, 20, 21, 20, 17);
                break;
            case "up":
                poly(c, false, 5, 15, 12, 8, 19, 15);
                break;
            case "down":
                poly(c, false, 5, 9, 12, 16, 19, 9);
                break;
            default:
                c.drawCircle(12, 12, 7, paint);
                break;
        }
    }
}
