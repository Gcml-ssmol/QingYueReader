package cn.qingyue.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;

/** The main app and side-by-side previews use the same gesture file name inside their own sandbox. */
final class GesturePreferences {
    private static final String FILE = "MainActivity";
    private static final String[] KEYS = {"stylusOnly", "twoFingerUndo", "twoFingerUndoTwice"};

    private GesturePreferences() { }

    static SharedPreferences open(Context context) {
        SharedPreferences shared = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        String activity = MainActivity.class.getName();
        if (!activity.equals(context.getPackageName() + "." + FILE)) {
            // In a preview Activity.getPreferences previously used the fully qualified Java name.
            SharedPreferences legacy = context.getSharedPreferences(activity, Context.MODE_PRIVATE);
            importMissing(shared, legacy.getAll());
        }
        return shared;
    }

    static void importMissing(SharedPreferences shared, Map<String, ?> previous) {
        SharedPreferences.Editor edit = null;
        for (String key : KEYS) {
            Object value = previous.get(key);
            if (shared.contains(key) || !(value instanceof Boolean)) continue;
            if (edit == null) edit = shared.edit();
            edit.putBoolean(key, (Boolean) value);
        }
        if (edit != null) edit.apply();
    }
}
