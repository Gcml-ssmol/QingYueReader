package cn.qingyue.pdf;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.MotionPredictor;
import android.view.WindowManager;
import android.view.View;

/**
 * Predicted points ahead of the pen tip for the stroke being written. They are display-only:
 * callers draw them after the real samples and discard them on the next event and on lift-off.
 * Android 14+ devices that ship a motion predictor use it; everything else uses StrokePredictor.
 */
final class InkPrediction {
    static final int MAX_POINTS = 8;
    private final StrokePredictor fallback = new StrokePredictor();
    private final float[] point = new float[2];
    private final float maxDistance;
    private final long frameNanos;
    private final Context app;
    private float lastRealX,lastRealY;
    private long lastRealTime;
    private Object system; // android.view.MotionPredictor, created lazily on API 34+
    private boolean systemTried, systemActive, tracking;

    private static final long PREVIEW_MS=36;
    private final View view;
    private final Runnable onExpired;
    private final Runnable expiry=this::expire;
    private boolean scheduled;

    InkPrediction(View view,Runnable onExpired) {
        this.view=view;
        this.onExpired=onExpired;
        Context context=view.getContext();
        app = context.getApplicationContext();
        maxDistance = 18 * context.getResources().getDisplayMetrics().density;
        float refresh = 60;
        try {
            WindowManager manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (manager != null) refresh = manager.getDefaultDisplay().getRefreshRate();
        } catch (RuntimeException ignored) { }
        if (!(refresh >= 30 && refresh <= 240)) refresh = 60;
        frameNanos = (long) (1e9 / refresh);
    }

    void begin(MotionEvent event, int pointerIndex) {
        reset();
        tracking = true;
        systemActive = false;
        if (Build.VERSION.SDK_INT >= 34 && event.getPointerCount() == 1) {
            try {
                if (!systemTried) { systemTried = true; system = Api34.create(app); }
                systemActive = system != null && Api34.available(system, event) && Api34.record(system, event);
            } catch (RuntimeException | LinkageError unavailable) { system = null; systemActive = false; }
        }
        addReal(event,pointerIndex);
    }
    private void addReal(MotionEvent event,int index){
        lastRealX=event.getX(index);lastRealY=event.getY(index);lastRealTime=event.getEventTime();
        fallback.add(lastRealTime,lastRealX,lastRealY);
    }

    void record(MotionEvent event, int pointerIndex) {
        if (!tracking) return;
        for (int h = 0; h < event.getHistorySize(); h++)
            fallback.add(event.getHistoricalEventTime(h), event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h));
        if(event.getEventTime()<lastRealTime)return;
        addReal(event,pointerIndex);
        if (systemActive) {
            // The system predictor follows one pointer; a resting palm ends its use for this stroke.
            try { systemActive = event.getPointerCount() == 1 && Api34.record(system, event); }
            catch (RuntimeException | LinkageError failure) { systemActive = false; }
        }
    }

    /** Writes up to MAX_POINTS screen-space x,y pairs and returns how many points were written. */
    int predict(float[] out) {
        int count=next(out);
        if(count>0&&!scheduled)scheduled=view.postDelayed(expiry,PREVIEW_MS);
        return count;
    }

    // With a still pen no subsequent move may arrive to remove the extrapolated tail.
    private void expire(){
        scheduled=false;
        if(!tracking)return;
        long age=Math.max(0,SystemClock.uptimeMillis()-lastRealTime);
        if(age<PREVIEW_MS)scheduled=view.postDelayed(expiry,PREVIEW_MS-age);
        else onExpired.run();
    }

    private int next(float[] out) {
        if (!tracking || SystemClock.uptimeMillis()-lastRealTime>24) return 0;
        if (systemActive) {
            try {
                int count = Api34.predict(system, System.nanoTime() + frameNanos, out, MAX_POINTS, maxDistance,lastRealX,lastRealY);
                if (count > 0) return count;
            } catch (RuntimeException | LinkageError failure) { systemActive = false; }
            return 0; // An available system predictor that declines to predict is trusted.
        }
        float horizon = Math.max(8f, Math.min(14f, frameNanos / 1e6f));
        if (!fallback.predict(SystemClock.uptimeMillis(), horizon, maxDistance, point)) return 0;
        out[0] = point[0]; out[1] = point[1];
        return 1;
    }

    void reset() {
        if(scheduled)view.removeCallbacks(expiry);
        scheduled=false;
        tracking=false;
        systemActive=false;
        fallback.reset();
    }

    /** Isolated so that devices below Android 14 never resolve MotionPredictor. */
    private static final class Api34 {
        static Object create(Context app) { return app == null ? null : new MotionPredictor(app); }
        static boolean available(Object predictor, MotionEvent event) {
            return ((MotionPredictor) predictor).isPredictionAvailable(event.getDeviceId(), event.getSource());
        }
        static boolean record(Object predictor, MotionEvent event) {
            try { ((MotionPredictor) predictor).record(event); return true; }
            catch (IllegalArgumentException inconsistentStream) { return false; }
        }
        static int predict(Object predictor, long timeNanos, float[] out, int max, float maxJump,float realX,float realY) {
            MotionEvent predicted = ((MotionPredictor) predictor).predict(timeNanos);
            if (predicted == null) return 0;
            try {
                int history = predicted.getHistorySize(), total = history + 1, skip = Math.max(0, total - max), count = 0;
                for (int i = skip; i < total; i++) {
                    float x = i < history ? predicted.getHistoricalX(0, i) : predicted.getX(0);
                    float y = i < history ? predicted.getHistoricalY(0, i) : predicted.getY(0);
                    if (Float.isNaN(x) || Float.isNaN(y) || Float.isInfinite(x) || Float.isInfinite(y)) return count;
                    // Reject a bad first point as well as jumps between predicted samples.
                    if (Math.hypot(x-realX,y-realY)>maxJump) return count;
                    out[count * 2] = x; out[count * 2 + 1] = y; count++;
                }
                return count;
            } finally { predicted.recycle(); }
        }
    }
}
