package cn.qingyue.pdf;

import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Display preferences never change stored ink or exported pages. */
public final class AppearanceActivity extends ThemedActivity {
    private SharedPreferences prefs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("appearance", MODE_PRIVATE);
        LinearLayout root = column();
        root.setBackgroundColor(AppColors.BACKGROUND);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(dp(20) + insets.getSystemWindowInsetLeft(), dp(10) + insets.getSystemWindowInsetTop(),
                    dp(20) + insets.getSystemWindowInsetRight(), dp(20) + insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        IconButton back = new IconButton(this, "back", "返回");
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("外观", 24, AppColors.INK);
        title.setTypeface(null, 1);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.leftMargin = dp(8);
        bar.addView(title, titleParams);
        root.addView(bar);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = column();
        content.setPadding(0, dp(12), 0, dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        heading(content, "界面主题", "选择阅读时的界面颜色");
        int mode = prefs.getInt("mode", 0);
        choice(content, "跟随系统", "自动适应设备的深浅色设置", "◐", 0, mode, "mode", false);
        choice(content, "浅色 · 奶油白", "柔和底色与杏橙点缀", "☀", 1, mode, "mode", false);
        choice(content, "深色 · 暖灰", "夜间阅读更舒适", "☾", 2, mode, "mode", true);
        heading(content, "笔记纸张", "纸张预览底色独立于界面主题");
        int paper = prefs.getInt("paper", 0);
        choice(content, "柔和米白", "温暖、低对比的纸张", "▤", 0, paper, "paper", false);
        choice(content, "纯白", "清晰明亮的纸张", "▤", 1, paper, "paper", false);
        TextView note = text("外观设置不会改写笔迹颜色、原 PDF 或导出文件。", 13, AppColors.MUTED);
        note.setPadding(dp(4), dp(18), dp(4), dp(12));
        content.addView(note);
        TextView sample = text("晴阅\n读一份文档，记下一点灵感。", 17, 0xff36291f);
        sample.setLineSpacing(dp(6), 1f);
        sample.setPadding(dp(20), dp(20), dp(20), dp(20));
        sample.setBackground(card(AppColors.PAPER, 0xffe8ded1, 12));
        content.addView(sample, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        root.requestApplyInsets();
    }

    private void heading(LinearLayout parent, String title, String subtitle) {
        TextView label = text(title, 19, AppColors.INK);
        label.setTypeface(null, 1);
        label.setPadding(dp(4), dp(20), dp(4), dp(3));
        parent.addView(label);
        TextView hint = text(subtitle, 13, AppColors.MUTED);
        hint.setPadding(dp(4), 0, dp(4), dp(12));
        parent.addView(hint);
    }

    private void choice(LinearLayout parent, String title, String detail, String symbol,
                        int value, int selected, String key, boolean darkPreview) {
        boolean checked = value == selected;
        LinearLayout option = new LinearLayout(this);
        option.setGravity(Gravity.CENTER_VERTICAL);
        option.setPadding(dp(14), dp(12), dp(14), dp(12));
        option.setBackground(card(checked ? AppColors.SOFT : AppColors.SURFACE,
                checked ? AppColors.ACCENT_DARK : AppColors.BORDER, 16));
        option.setClickable(true);
        option.setFocusable(true);
        option.setContentDescription(title + (checked ? "，已选择" : "，未选择"));
        option.setOnClickListener(v -> update(key, value));
        TextView preview = text(symbol, 24, darkPreview ? 0xfff4e9dd : 0xffad4a14);
        preview.setGravity(Gravity.CENTER);
        preview.setBackground(card(darkPreview ? 0xff342c27 : 0xfffff5e9,
                darkPreview ? 0xff6d5648 : 0xffefdcc9, 12));
        option.addView(preview, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout copy = column();
        TextView name = text(title, 16, AppColors.INK);
        name.setTypeface(null, 1);
        copy.addView(name);
        TextView description = text(detail, 12, AppColors.MUTED);
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
        descriptionParams.topMargin = dp(3);
        copy.addView(description, descriptionParams);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, -2, 1);
        copyParams.leftMargin = dp(13);
        option.addView(copy, copyParams);
        TextView indicator = text(checked ? "✓" : "", 16, AppColors.ON_ACCENT);
        indicator.setGravity(Gravity.CENTER);
        indicator.setBackground(card(checked ? AppColors.ACCENT : AppColors.SURFACE,
                checked ? AppColors.ACCENT : AppColors.BORDER, 12));
        option.addView(indicator, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(9);
        parent.addView(option, params);
    }

    private void update(String key, int value) {
        if (prefs.getInt(key, 0) == value) return;
        prefs.edit().putInt(key, value).apply();
        AppColors.apply(this);
        recreate();
    }
    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }
    private GradientDrawable card(int color, int border, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), border);
        return drawable;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
