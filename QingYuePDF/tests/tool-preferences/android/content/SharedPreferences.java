package android.content;

public interface SharedPreferences {
    int getInt(String key, int fallback);
    java.util.Map<String, ?> getAll();
    boolean contains(String key);
    Editor edit();
    interface Editor {
        Editor putInt(String key, int value);
        Editor putBoolean(String key, boolean value);
        void apply();
    }
}
