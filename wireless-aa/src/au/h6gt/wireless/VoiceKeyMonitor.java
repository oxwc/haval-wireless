package au.h6gt.wireless;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Watches CAR.INPUT logcat lines (requires user-space READ_LOGS granted via ADB)
 * so the steering-wheel Voice button (KEYCODE_VOICE_ASSIST = 231) can trigger
 * Android Auto voice search in user-space without modifying /system.
 */
public final class VoiceKeyMonitor {
    private static final String TAG = "H6GTWirelessAA";
    private static final long DEBOUNCE_MS = 1200;

    public interface Listener {
        void onVoiceKeyTriggered(String sourceLine);
        /** Factory RVC/AVM camera HMI shown (true) or removed (false). */
        void onCameraChanged(boolean shown);
        /** Factory bottom-left Home/Back slot is free (true on launcher Home, false on inner apps). */
        void onHomeSlotFree(boolean free);
        /** Stock GwmBluetooth OnCallingActivity was launched to foreground. */
        void onStockCallPopup();
        /** Stock GwmBluetooth floating call popup was shown (park it top-left). */
        void onCallPopupShown();
        /** The stock popup window moved (dragged or our own drag); x/y are its TOP|END offsets. */
        void onPopupMoved(int x, int y);
        /** A stock TBOX/eCall screen was launched to foreground. */
        void onTboxCall();
        void onLog(String msg);
    }

    private final Context ctx;
    private final Listener listener;
    private volatile boolean running;
    private Thread worker;
    private Process logcatProc;
    private long lastTriggerMs;

    public VoiceKeyMonitor(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    public synchronized void start() {
        if (running) return;
        if (ctx.checkSelfPermission("android.permission.READ_LOGS") != PackageManager.PERMISSION_GRANTED) {
            String msg = "VoiceKeyMonitor: READ_LOGS not granted; wheel voice button disabled";
            Log.i(TAG, msg);
            if (listener != null) listener.onLog(msg);
            return;
        }
        running = true;
        worker = new Thread(this::runLoop, "AA-VoiceKeyMon");
        worker.start();
    }

    public synchronized void stop() {
        running = false;
        Process p = logcatProc;
        logcatProc = null;
        if (p != null) {
            try { p.destroy(); } catch (Throwable ignored) {}
        }
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }

    private void runLoop() {
        Log.i(TAG, "VoiceKeyMonitor started (watching CAR.INPUT)");
        try {
            Process p = new ProcessBuilder("logcat", "-v", "brief", "-T", "1",
                    "CAR.INPUT:I", "AptivRvcService:I", "AptivAvmService:I", "UILog:I", "CAR.AM:I",
                    "ActivityManager:I", "*:S")
                    .redirectErrorStream(true)
                    .start();
            synchronized (this) {
                if (!running) {
                    p.destroy();
                    return;
                }
                logcatProc = p;
            }
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while (running && (line = br.readLine()) != null) {
                    if (line.contains("CAMERA_HMI_ON successfully")) {
                        Log.i(TAG, "VoiceKeyMonitor camera shown: " + line);
                        if (listener != null) listener.onCameraChanged(true);
                        continue;
                    }
                    if (line.contains("CAMERA_HMI_OFF successfully")) {
                        Log.i(TAG, "VoiceKeyMonitor camera hidden: " + line);
                        if (listener != null) listener.onCameraChanged(false);
                        continue;
                    }
                    if (line.contains("SideMenuManger: update home back showing")) {
                        if (line.contains("new state: 4")) {
                            if (listener != null) listener.onHomeSlotFree(true);
                        } else if (line.contains("new state: 0")) {
                            if (listener != null) listener.onHomeSlotFree(false);
                        }
                        continue;
                    }
                    if (line.contains("New top task:")) {
                        boolean isHome = line.contains("com.gwmv3.launcher/com.gwmv3.launcher.HomeActivity");
                        if (listener != null) {
                            listener.onHomeSlotFree(isHome);
                            if (line.contains("OnCallingActivity")) {
                                listener.onStockCallPopup();
                            }
                        }
                        continue;
                    }
                    // Stock GwmBluetooth launches its call screen with this START line. It can fire
                    // more than once per call (HFP call-setup then Telecom), so react to each launch
                    // and re-assert AA in front rather than only to the first top-task change.
                    if (line.contains("START u0") && line.contains("com.gwmv3.bluetooth.action.INCALL")) {
                        if (listener != null) {
                            listener.onStockCallPopup();
                        }
                        continue;
                    }
                    // The stock floating call popup re-announces itself while shown; use it to
                    // refresh the mask so the mask lives exactly as long as the popup.
                    if (line.contains("showCallPopup enableToShowCallPopupView:true")) {
                        if (listener != null) {
                            listener.onCallPopupShown();
                        }
                        continue;
                    }
                    // A dragged popup (or our own drag) moves the shared TOP|END offsets; track it.
                    if (line.contains("adjustLayout x = ")) {
                        int[] xy = parseXY(line);
                        if (listener != null && xy != null) listener.onPopupMoved(xy[0], xy[1]);
                        continue;
                    }
                    // TBOX/eCall launches its own full-screen activity; re-assert AA over it too.
                    if (line.contains("com.gwmv3.tbox.action.TBOX_INCALL")
                            || line.contains("TboxHMI Showing TboxCallActivity")) {
                        if (listener != null) listener.onTboxCall();
                        continue;
                    }
                    if (isVoiceTriggerLine(line)) {
                        long now = SystemClock.elapsedRealtime();
                        if (now - lastTriggerMs >= DEBOUNCE_MS) {
                            lastTriggerMs = now;
                            Log.i(TAG, "VoiceKeyMonitor matched: " + line);
                            if (listener != null) listener.onVoiceKeyTriggered(line);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            if (running) {
                Log.w(TAG, "VoiceKeyMonitor stopped: " + t.getMessage());
            }
        } finally {
            Process p;
            synchronized (this) {
                p = logcatProc;
                logcatProc = null;
            }
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    private static int[] parseXY(String line) {
        try {
            int xi = line.indexOf("x = ") + 4;
            int yi = line.indexOf("y = ") + 4;
            if (xi < 4 || yi < 4) return null;
            int x = Integer.parseInt(line.substring(xi, line.indexOf(' ', xi)).trim());
            int y = Integer.parseInt(line.substring(yi, line.indexOf(' ', yi)).trim());
            return new int[] { x, y };
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean isVoiceTriggerLine(String line) {
        if (line.contains("long press keyCode 231")) {
            return true;
        }
        return line.contains("input offline VR")
                && line.contains("mIsOfflineVoice = false")
                && line.contains("action = 0");
    }
}
