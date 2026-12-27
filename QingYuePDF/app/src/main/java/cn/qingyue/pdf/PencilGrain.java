package cn.qingyue.pdf;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Paper grain for pencil strokes on screen: a small tiled texture in the stroke colour whose
 * alpha varies per cell, fixed to the paper so it does not swim while writing or zooming.
 * Screen only; export and thumbnails keep plain translucent ink.
 */
final class PencilGrain {
    private static final int SIZE = 64, MAX_COLORS = 8;
    /** One texture cell in note points: fine enough to read as graphite, not as dots. */
    private static final float CELL = .42f;
    private static final LinkedHashMap<Integer, Shader> SHADERS = new LinkedHashMap<Integer, Shader>(8, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Shader> eldest) { return size() > MAX_COLORS; }
    };
    private PencilGrain() { }

    /** UI thread only. The paint's own alpha still sets the overall depth of the stroke. */
    static void apply(Paint paint, int color) {
        int rgb = color & 0x00ffffff;
        Shader shader = SHADERS.get(rgb);
        if (shader == null) {
            int[] pixels = new int[SIZE * SIZE];
            long seed = 0x9E3779B97F4A7C15L ^ rgb;
            for (int i = 0; i < pixels.length; i++) {
                seed ^= seed << 13; seed ^= seed >>> 7; seed ^= seed << 17; // xorshift: deterministic grain
                int noise = (int) (seed & 0xff);
                // Mostly solid with scattered light cells, like graphite skipping over paper tooth.
                int alpha = noise < 46 ? 70 + noise : 175 + (noise * 80 >> 8);
                pixels[i] = alpha << 24 | rgb;
            }
            Bitmap tile = Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888);
            BitmapShader created = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            Matrix scale = new Matrix(); scale.setScale(CELL, CELL);
            created.setLocalMatrix(scale);
            SHADERS.put(rgb, shader = created);
        }
        paint.setShader(shader);
    }

    static void clear(Paint paint) { paint.setShader(null); }
}
