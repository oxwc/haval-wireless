package au.h6gt.wireless;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Dismisses GwmSystemUI's stock VR AlertDialog ("please use this function after
 * connecting your mobile phone") in ~20-50 ms when armed by VoiceKeyMonitor.
 */
public final class VrDialogAccessibilityService extends AccessibilityService {
    private static final String TAG = "H6GTWirelessAA";
    private static final long DISMISS_DEBOUNCE_MS = 350;

    private static volatile VrDialogAccessibilityService instance;
    private static volatile long armedUntilMs;
    private static volatile PopupWatcher popupWatcher;
    private long lastDismissMs;
    private long lastPopupParkMs;

    /** Notified when a GwmBluetooth window appears, so the caller can park the call popup. */
    public interface PopupWatcher {
        void onGwmBluetoothWindow();
    }

    public static void setPopupWatcher(PopupWatcher w) {
        popupWatcher = w;
    }

    public static void arm(long durationMs) {
        armedUntilMs = SystemClock.elapsedRealtime() + durationMs;
    }

    public static boolean isConnected() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "VrDialogAccessibilityService connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now > armedUntilMs) return;
        if (now - lastDismissMs < DISMISS_DEBOUNCE_MS) return;

        CharSequence pkg = event.getPackageName();
        CharSequence cls = event.getClassName();
        // Park hook: any GwmBluetooth window event (the floating call popup is owned by this
        // package) triggers the caller's idempotent park drag, ahead of the log-line path.
        if (pkg != null && "com.gwmv3.bluetooth".contentEquals(pkg) && popupWatcher != null) {
            if (now - lastPopupParkMs > 300) {
                lastPopupParkMs = now;
                popupWatcher.onGwmBluetoothWindow();
            }
        }
        if (pkg == null || !"com.android.systemui".contentEquals(pkg)) return;
        if (cls == null || !cls.toString().contains("Dialog")) return;

        lastDismissMs = now;
        armedUntilMs = 0;
        boolean ok = performGlobalAction(GLOBAL_ACTION_BACK);
        if (!ok) {
            tapCornerFallback();
        }
        Log.i(TAG, "VrDialogAccessibilityService dismissed " + cls + " via back=" + ok);
    }

    /** Drag the stock call popup from (cx,cy) to (tx,ty) via a synthetic gesture. */
    public static boolean dispatchPark(int cx, int cy, int tx, int ty) {
        VrDialogAccessibilityService s = instance;
        if (s == null) return false;
        try {
            Path p = new Path();
            p.moveTo(cx, cy);
            p.lineTo(tx, ty);
            GestureDescription gd = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, 150))
                    .build();
            return s.dispatchGesture(gd, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    private void tapCornerFallback() {
        try {
            Path p = new Path();
            p.moveTo(10f, 10f);
            GestureDescription gd = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, 20))
                    .build();
            dispatchGesture(gd, null, null);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
