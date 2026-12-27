package cn.qingyue.pdf;

import android.content.Context;
import android.graphics.drawable.Drawable;

/** The same 28-unit vectors serve settings, notes, and the PDF toolbar. */
final class LineIcons {
    private LineIcons() {}

    static Drawable get(Context context, String name) {
        switch (name) {
            case "sidebar": name = "pages"; break;
            case "settings": name = "gear"; break;
            case "check": name = "tick"; break;
            case "right": name = "next"; break;
        }
        int res = context.getResources().getIdentifier("line_" + name, "drawable", context.getPackageName());
        return res == 0 ? null : context.getDrawable(res).mutate();
    }
}
