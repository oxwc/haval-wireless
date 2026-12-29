package au.h6gt.wireless;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Patterns;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import java.util.ArrayList;
import java.util.List;

/**
 * Foreground service keeping Wireless AA RFCOMM + TCP projection alive in the background
 * and bringing MainActivity to front automatically when a phone connects.
 */
public final class WirelessAaService extends Service {
    public static final String ACTION_AUTO_START = "au.h6gt.wireless.AUTO_START";
    public static final String ACTION_DISCONNECT = "au.h6gt.wireless.DISCONNECT";
    public static final String EXTRA_START_TRIGGER = "start_trigger";
    private static final String TAG = "H6GTWirelessAA";
    private static final String CHANNEL_ID = "wireless_aa_channel";
    private static final int NOTIF_ID = 1001;
    private static final long START_TIMEOUT_MS = 60_000;

    public interface UiListener {
        void onLog(String msg);
        void onProjectionState(boolean active);
        void onServiceState(boolean running, boolean paused);
        void onReturnToCar();
        void onAlbumArt(byte[] art);
    }

    public final class LocalBinder extends Binder {
        public WirelessAaService getService() { return WirelessAaService.this; }
    }

    private final IBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String> logBuffer = new ArrayList<>();
    private UiListener uiListener;
    private Runnable reconnectTask;
    private Runnable passiveWatchdog;

    private AptivWifiBridge wifiBridge;
    private BtRfcommServer btServer;
    private GalProjectionHost galHost;
    private VoiceKeyMonitor voiceKeyMonitor;
    private AaReturnOverlay returnOverlay;
    private MediaSession mediaSession;
    private int lastPopupX = 20;
    private int lastPopupY = 72;
    private boolean popupParkedLatch;
    private boolean projectionActive;
    private boolean uiForeground;
    private boolean cameraActive;
    private boolean carPlayBootApplied;
    private boolean homeSlotFree = false;
    private long lastUiPauseMs = 0;
    private Thread startWorker;
    private int startGeneration;
    private int callReassertRemaining = 0;
    private final Runnable callReassertTask = new Runnable() {
        @Override public void run() {
            if (callReassertRemaining <= 0) return;
            callReassertRemaining--;
            if (projectionActive && !cameraActive
                    && (uiForeground || (SystemClock.elapsedRealtime() - lastUiPauseMs) < 2500)) {
                bringAaToFront("Re-asserted AA in front during call");
                if (callReassertRemaining > 0) main.postDelayed(callReassertTask, 800);
            }
        }
    };

    // The stock floating call popup is draggable and its drag writes shared TOP|END offsets
    // (x measured from the RIGHT edge) that persist for the life of the GwmBluetooth process.
    // Park it top-left the instant it appears so it never sits over the AA call card.
    /** Entry point for the accessibility window hook; idempotent, safe to call repeatedly. */
    public void requestPopupPark() {
        schedulePopupPark();
    }

    private void schedulePopupPark() {
        // Drag as soon as the window lands (before the first frame) so it never reads as a
        // flash at the right; retry once in case the first gesture arrived before the add.
        main.postDelayed(this::parkPopupTopLeft, 0);
        main.postDelayed(this::parkPopupTopLeft, 350);
    }

    private void parkPopupTopLeft() {
        if (!projectionActive || cameraActive) return;
        if (popupParkedLatch) return;           // already parked this call; don't over-drag
        if (lastPopupX >= 960) return;          // already on the left half
        final int cx = 1920 - lastPopupX - 219; // popup centre x (card is 438 wide)
        final int cy = lastPopupY + 59;         // popup centre y (card is 118 tall)
        final int tx = 179;                     // target centre x (past the left edge)
        final int ty = 131;                     // target centre y (top row, y=72)
        popupParkedLatch = true;                // one park per call; re-armed on stock reset
        // The plain input swipe is what actually moves this window; dispatchGesture does not
        // reach it. Two sequential swipes (flush, then past the edge) reproduce the maximum
        // left travel v0.18 reached by accident. The socket read may time out even though the
        // swipe runs, so treat that ok.
        new Thread(() -> {
            try {
                LocalAdbShell.exec("input swipe " + cx + " " + cy + " " + tx + " " + ty + " 150", 3000);
                LocalAdbShell.exec("input swipe 219 " + ty + " -500 " + ty + " 150", 3000);
                Log.i(TAG, "Parked call popup top-left via swipe from (" + cx + "," + cy + ")");
            } catch (Throwable t) {
                Log.i(TAG, "Popup swipe sent (read timeout ok): " + t.getMessage());
            }
        }, "AA-PopupPark").start();
    }

    private void handleStockCallLaunch(String reason) {
        main.post(() -> {
            if (projectionActive && !cameraActive
                    && (uiForeground || (SystemClock.elapsedRealtime() - lastUiPauseMs) < 2500)) {
                bringAaToFront(reason);
                // The stock call screen can re-assert itself on top shortly after our
                // recovery (a second INCALL launch). Re-check a bounded number of times.
                if (callReassertRemaining <= 0) callReassertRemaining = 3;
                main.removeCallbacks(callReassertTask);
                main.postDelayed(callReassertTask, 800);
            }
        });
    }

    private void bringAaToFront(String reason) {
        Intent i = new Intent(WirelessAaService.this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(i);
            Log.i(TAG, reason);
        } catch (Throwable ignored) {}
    }

    private boolean vrReceiverDisabled;

    /** Gate the stock VR popup on the AA session: disabled while a session is live (no blip during handoffs), re-enabled when it ends (stock voice popup returns). Edge-only; SYSTEMUI restarts briefly on each toggle. */
    private void setVrReceiver(boolean disabled) {
        if (vrReceiverDisabled == disabled) return;
        vrReceiverDisabled = disabled;
        new Thread(() -> {
            try {
                LocalAdbShell.exec(disabled
                        ? "pm disable --user 0 com.android.systemui/com.gwmv3.systemui.VrReceiver"
                        : "pm enable --user 0 com.android.systemui/com.gwmv3.systemui.VrReceiver", 5000);
                startupLog(disabled ? "VrReceiver disabled (AA session live)"
                        : "VrReceiver enabled (stock voice popup)");
            } catch (Throwable t) {
                startupLog("VrReceiver toggle skipped: " + t.getClass().getSimpleName());
            }
        }, "AA-VrToggle").start();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIF_ID, buildNotification("Wireless AA standby"));

        returnOverlay = new AaReturnOverlay(this);
        VrDialogAccessibilityService.setPopupWatcher(this::requestPopupPark);
        wifiBridge = new AptivWifiBridge(this, new AptivWifiBridge.Listener() {
            @Override public void onLog(String msg) { emitLog(msg); }
            @Override public void onBound(boolean bound) {
                if (bound) {
                    emitLog("AP state=" + wifiBridge.getApState()
                            + " MAC=" + wifiBridge.getHotspotMac()
                            + " IP=" + wifiBridge.getApIpv4());
                }
            }
        });
        wifiBridge.bind();

        galHost = new GalProjectionHost(this, new GalProjectionHost.HostListener() {
            @Override public void onLog(String msg) { emitLog(msg); }
            @Override public void onProjectionState(boolean active) {
                main.post(() -> updateProjectionState(active));
            }
            @Override public void onReturnToCar() {
                main.post(() -> {
                    if (uiListener != null) uiListener.onReturnToCar();
                });
            }
            @Override public void onLinkLost(String reason) {
                main.post(() -> {
                    if (btServer == null && startWorker == null) return; // local stop, not a drop
                    scheduleReconnect(reason);
                });
            }
            @Override public void onAlbumArt(byte[] art) {
                main.post(() -> {
                    if (uiListener != null) uiListener.onAlbumArt(art);
                });
            }
        });

        voiceKeyMonitor = new VoiceKeyMonitor(this, new VoiceKeyMonitor.Listener() {
            @Override public void onVoiceKeyTriggered(String sourceLine) {
                VrDialogAccessibilityService.arm(1500);
                main.post(() -> {
                    if (projectionActive && galHost != null) {
                        galHost.sendVoiceAssist();
                        if (!VrDialogAccessibilityService.isConnected()) {
                            new Thread(() -> {
                                try {
                                    String tap = "sendevent $d 3 53 10; sendevent $d 3 54 10; sendevent $d 0 2 0; sendevent $d 0 0 0; "
                                            + "sendevent $d 0 2 0; sendevent $d 0 0 0";
                                    LocalAdbShell.exec("d=/dev/input/event0; sleep 0.06; " + tap + "; sleep 0.06; " + tap, 1500);
                                    Log.i(TAG, "DismissVrDlg MT-A tap sent");
                                } catch (Throwable t) {
                                    Log.w(TAG, "DismissVrDlg err: " + t);
                                }
                            }, "AA-DismissVrDlg").start();
                        }
                    }
                });
            }
            @Override public void onCameraChanged(boolean shown) {
                main.post(() -> {
                    cameraActive = shown;
                    updateReturnOverlay();
                    if (projectionActive && galHost != null) {
                        galHost.setNativeCameraActive(shown);
                    }
                });
            }
            @Override public void onHomeSlotFree(boolean free) {
                main.post(() -> {
                    homeSlotFree = free;
                    updateReturnOverlay();
                });
            }
            @Override public void onStockCallPopup() {
                handleStockCallLaunch("Kept AA in front over stock OnCallingActivity");
            }
            @Override public void onTboxCall() {
                handleStockCallLaunch("Kept AA in front over stock TboxCallActivity");
            }
            @Override public void onCallPopupShown() {
                main.post(WirelessAaService.this::schedulePopupPark);
            }
            @Override public void onPopupMoved(int x, int y) {
                main.post(() -> {
                    lastPopupX = x;
                    lastPopupY = y;
                    if (x < 960) popupParkedLatch = false; // stock reset to the right; re-arm
                });
            }
            @Override public void onLog(String msg) { emitLog(msg); }
        });
    }

    private void updateProjectionState(boolean active) {
        if (active && btServer == null) return;
        if (projectionActive == active) return;
        projectionActive = active;
        setVrReceiver(active);
        if (active) main.post(overlayTick); else main.removeCallbacks(overlayTick);
        if (btServer != null) btServer.setProjecting(active);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(active
                    ? "Wireless AA active. Tap to return" : "Wireless AA standby"));
        }
        if (uiListener != null) uiListener.onProjectionState(active);
        if (active) {
            if (passiveWatchdog != null) { main.removeCallbacks(passiveWatchdog); passiveWatchdog = null; }
            activateMediaSession();
            if (voiceKeyMonitor != null) voiceKeyMonitor.start();
            Log.i(TAG, "Projection video ready. Opening Wireless AA.");
            // A working session proves setup is finished, however it was started,
            // so the wizard does not reopen on the next launch.
            getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                    .putBoolean("setup_done", true).apply();
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("projection_active", true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } else {
            cameraActive = false;
            callReassertRemaining = 0;
            main.removeCallbacks(callReassertTask);
            releaseMediaSession();
            if (voiceKeyMonitor != null) voiceKeyMonitor.stop();
        }
        updateReturnOverlay();
    }

    private void activateMediaSession() {
        if (mediaSession != null) return;
        try {
            MediaSession ms = new MediaSession(this, "H6GTWirelessAA");
            ms.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            ms.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); }
                @Override public void onPause() { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); }
                @Override public void onSkipToNext() { sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); }
                @Override public void onSkipToPrevious() { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); }
                @Override public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                    KeyEvent ev = mediaButtonIntent != null
                            ? mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT) : null;
                    if (ev != null && projectionActive && galHost != null && galHost.sendKey(ev)) {
                        return true;
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent);
                }
            }, main);
            PlaybackState state = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY
                            | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_SKIP_TO_NEXT
                            | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(PlaybackState.STATE_PLAYING, 0, 1.0f, SystemClock.elapsedRealtime())
                    .build();
            ms.setPlaybackState(state);
            ms.setActive(true);
            mediaSession = ms;
            Log.i(TAG, "MediaSession activated for background wheel media keys");
        } catch (Throwable t) {
            Log.w(TAG, "activateMediaSession err: " + t);
        }
    }

    private void releaseMediaSession() {
        MediaSession ms = mediaSession;
        mediaSession = null;
        if (ms != null) {
            try { ms.setActive(false); } catch (Throwable ignored) {}
            try { ms.release(); } catch (Throwable ignored) {}
        }
    }

    private void sendMediaKey(int keyCode) {
        if (!projectionActive || galHost == null) return;
        long now = SystemClock.uptimeMillis();
        galHost.sendKey(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        galHost.sendKey(new KeyEvent(now, now + 20, KeyEvent.ACTION_UP, keyCode, 0));
        Log.i(TAG, "Dispatched background MediaSession key=" + keyCode);
    }

    public void setUiForeground(boolean fg) {
        main.post(() -> {
            uiForeground = fg;
            if (!fg) {
                lastUiPauseMs = SystemClock.elapsedRealtime();
            }
            updateReturnOverlay();
        });
    }

    private void updateReturnOverlay() {
        if (returnOverlay == null) return;
        boolean want = projectionActive && !uiForeground && !cameraActive && homeSlotFree;
        android.util.Log.i("H6GTWirelessAA", "overlay: want=" + want
                + " proj=" + projectionActive + " fg=" + uiForeground
                + " cam=" + cameraActive + " slot=" + homeSlotFree);
        if (want) {
            returnOverlay.show();
        } else {
            returnOverlay.hide();
        }
    }

    /** Re-evaluate the return overlay while projecting so a missed show self-heals. */
    private final Runnable overlayTick = new Runnable() {
        @Override public void run() {
            updateReturnOverlay();
            if (projectionActive) main.postDelayed(this, 2000);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            manualStopForDongle();
        }
        if (intent != null && ACTION_AUTO_START.equals(intent.getAction())) {
            SharedPreferences sp = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
            boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(intent.getStringExtra(EXTRA_START_TRIGGER));
            if (boot) {
                // Boot re-apply: absorb pone's watchdog boot function. The
                // one-shot SetElk key may not bring wireless CarPlay up on its
                // own, so run his reconnect sequence once per boot while the
                // key is on, independent of the AA auto-start toggle.
                if (!carPlayBootApplied && CarPlayUnlock.isOn()) {
                    carPlayBootApplied = true;
                    startupLog("CarPlay boot re-apply (SetElk=1)");
                    new Thread(() -> CarPlayUnlock.reconnect(), "AA-CpBoot").start();
                }
            }
            if (sp.getBoolean("auto_boot", false) || !boot) {
                startWirelessAa(sp.getString("ssid", ""), sp.getString("pass", ""),
                        sp.getInt("dpi_hd4", sp.getInt("dpi", 200)),
                        boot ? "boot" : "Bluetooth", false);
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    public synchronized void setUiListener(UiListener listener) {
        this.uiListener = listener;
        if (listener != null) {
            for (String s : logBuffer) listener.onLog(s);
            listener.onProjectionState(projectionActive);
            listener.onServiceState(isRunning(), isManualPaused());
        }
    }

    public boolean isProjectionActive() { return projectionActive; }
    public boolean isRunning() { return startWorker != null || btServer != null; }
    public boolean isManualPaused() {
        return getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
                .getBoolean("manual_paused", false);
    }

    private void notifyServiceState() {
        final boolean running = isRunning();
        final boolean paused = isManualPaused();
        main.post(() -> {
            if (uiListener != null) uiListener.onServiceState(running, paused);
        });
    }

    public void setSurface(Surface s) {
        if (galHost != null) galHost.setSurface(s);
    }

    public void sendTouch(MotionEvent ev) {
        if (galHost != null) galHost.sendTouch(ev);
    }

    public boolean sendKey(KeyEvent ev) {
        boolean forwarded = projectionActive && galHost.sendKey(ev);
        if (forwarded && ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
            Log.d(TAG, "Forwarded focused media key " + ev.getKeyCode());
        }
        return forwarded;
    }

    public void updateNightMode(boolean night) {
        if (galHost != null) galHost.updateNightMode(night);
    }

    public void requestProjectedVideoFocus() {
        if (galHost != null) galHost.requestProjectedVideoFocus();
    }

    public void startWirelessAa(String ssid, String pass, int dpi) {
        startWirelessAa(ssid, pass, dpi, "manual start", true);
    }

    private void startWirelessAa(String ssid, String pass, int dpi, String trigger, boolean manual) {
        if (manual) {
            getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                    .putBoolean("manual_paused", false).apply();
        } else if (isManualPaused()) {
            startupLog("Skipping " + trigger + " start (paused for dongle).");
            return;
        }
        if (startWorker != null || btServer != null) return;
        if (!manual && !hasCredentials(ssid, pass)) {
            startupLog("Skipping " + trigger + " start. Save the hotspot credentials first.");
            return;
        }
        int generation = ++startGeneration;
        startupLog("Starting Wireless AA from " + trigger);
        wifiBridge.bind();
        startWorker = new Thread(() -> prepareStartup(generation, ssid, pass, dpi, manual), "AA-Start");
        startWorker.start();
        notifyServiceState();
    }

    private void prepareStartup(int generation, String ssid, String pass, int dpi, boolean manual) {
        try {
            if (manual && !hasCredentials(ssid, pass)) {
                String[] creds = LocalAdbShell.readSoftApCredentials();
                if (creds != null) {
                    ssid = creds[0];
                    pass = creds[1];
                }
            }
            if (!hasCredentials(ssid, pass)) {
                failStartup(generation, "Enter the head unit hotspot name and password.");
                return;
            }

            String configuredSsid = ssid;
            String configuredPass = pass;
            BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
            long deadline = SystemClock.elapsedRealtime() + START_TIMEOUT_MS;
            boolean requestedAp = false;
            boolean requestedBluetooth = false;
            while (SystemClock.elapsedRealtime() < deadline && !Thread.currentThread().isInterrupted()) {
                if (!requestedBluetooth && bt != null && bt.isEnabled()) {
                    requestedBluetooth = true;
                    main.post(() -> startBluetooth(generation, configuredSsid, configuredPass));
                }
                if (requestedBluetooth && wifiBridge.isConnected()) {
                    int state = wifiBridge.getApState();
                    if (state == 13) {
                        String ip = wifiBridge.getApIpv4();
                        String bssid = wifiBridge.getHotspotMac();
                        if (ip != null && Patterns.IP_ADDRESS.matcher(ip).matches()
                                && !"0.0.0.0".equals(ip)
                                && bssid != null && bssid.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")
                                && !"00:00:00:00:00:00".equals(bssid)
                                && !"02:00:00:00:00:00".equals(bssid)) {
                            main.post(() -> startProjection(generation, ip, bssid, dpi));
                            return;
                        }
                    } else if (state == 11 && !requestedAp) {
                        requestedAp = true;
                        startupLog("Requested head unit hotspot. Accepted=" + wifiBridge.turnOnHotspot());
                    }
                }
                Thread.sleep(500);
            }
            failStartup(generation, "Timed out waiting for Bluetooth and the head unit hotspot.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            failStartup(generation, "Startup failed: " + e.getClass().getSimpleName());
        }
    }

    private static boolean hasCredentials(String ssid, String pass) {
        return !ssid.isEmpty() && !"Haval-H6GT".equals(ssid) && !pass.isEmpty();
    }

    private void startBluetooth(int generation, String ssid, String pass) {
        if (generation != startGeneration) return;
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                .putString("ssid", ssid).putString("pass", pass).apply();
        btServer = new BtRfcommServer(GalProjectionHost.TCP_PORT, ssid, pass,
                new BtRfcommServer.Callback() {
                    @Override public void onLog(String msg) { emitLog(msg); }
                    @Override public void onListening() { startupLog("RFCOMM ready for the phone"); }
                    @Override public void onListenFailed() {
                        main.post(() -> {
                            if (generation == startGeneration) {
                                startupLog("Could not open Bluetooth listener. Press Start to retry.");
                                stopWirelessAa();
                            }
                        });
                    }
                    @Override public void onPhoneReady() {
                        if (galHost != null && btServer != null) {
                            galHost.setPhoneBtMac(btServer.getLastPhoneMac());
                        }
                        startupLog("Waiting for phone TCP");
                    }
                });
        btServer.start();
    }

    private void startProjection(int generation, String ip, String bssid, int dpi) {
        if (generation != startGeneration) return;
        startWorker = null;
        try {
            galHost.setDensityDpi(dpi);
            galHost.start();
            btServer.setEndpoint(ip, bssid);
            startupLog("Head unit hotspot and projection endpoint ready");
            if (passiveWatchdog != null) main.removeCallbacks(passiveWatchdog);
            passiveWatchdog = () -> {
                passiveWatchdog = null;
                if (!projectionActive && btServer != null) {
                    scheduleReconnect("projection never activated");
                }
            };
            main.postDelayed(passiveWatchdog, 75_000);
        } catch (RuntimeException | LinkageError e) {
            startupLog("Could not initialise projection: " + e.getClass().getSimpleName());
            stopWirelessAa();
        }
    }

    private void failStartup(int generation, String reason) {
        main.post(() -> {
            if (generation != startGeneration) return;
            startupLog(reason);
            stopWirelessAa();
        });
    }

    private void startupLog(String msg) {
        Log.i(TAG, msg);
        emitLog(msg);
    }

    /** Link dropped or passive wait expired: re-arm hotspot + endpoint like a manual start. */
    private void scheduleReconnect(String reason) {
        if (isManualPaused()) return;
        if (reconnectTask != null) main.removeCallbacks(reconnectTask);
        reconnectTask = () -> {
            reconnectTask = null;
            reArmAndRestart(reason);
        };
        main.postDelayed(reconnectTask, 3000);
    }

    /** Cancel a scheduled reconnect; used when the user turns auto-start off mid-flight. */
    public void cancelPendingReconnect() {
        if (reconnectTask != null) { main.removeCallbacks(reconnectTask); reconnectTask = null; }
    }

    private void reArmAndRestart(String reason) {
        if (isManualPaused()) return;
        startupLog("Re-arming projection after " + reason);
        stopWirelessAa();
        boolean apCycled = false;
        if (wifiBridge != null && wifiBridge.isConnected()) {
            apCycled = wifiBridge.turnOffHotspot();
        }
        if (apCycled) {
            // Force the AP fully down before restarting, so the startup loop takes the
            // off->on cycle that reliably re-establishes the phone link (a still-up AP
            // lets it reuse the stale endpoint and the phone never re-initiates).
            new Thread(() -> {
                long deadline = SystemClock.elapsedRealtime() + 6000;
                while (SystemClock.elapsedRealtime() < deadline && wifiBridge != null
                        && wifiBridge.isConnected() && wifiBridge.getApState() == 13) {
                    try { Thread.sleep(300); } catch (InterruptedException e) { break; }
                }
                main.post(() -> restartAfterReArm(reason));
            }, "AA-ReArm").start();
        } else {
            main.post(() -> restartAfterReArm(reason));
        }
    }

    private void restartAfterReArm(String reason) {
        if (isManualPaused()) return;
        SharedPreferences sp = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        startWirelessAa(sp.getString("ssid", ""), sp.getString("pass", ""),
                sp.getInt("dpi_hd4", sp.getInt("dpi", 200)), "reconnect (" + reason + ")", false);
    }

    public void manualStopForDongle() {
        getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE).edit()
                .putBoolean("manual_paused", true).apply();
        stopWirelessAa();
        if (wifiBridge != null && wifiBridge.isConnected()) {
            boolean off = wifiBridge.turnOffHotspot();
            startupLog("Stopped (dongle-safe: auto-start paused, hotspot off=" + off + ")");
        } else {
            startupLog("Stopped (dongle-safe: auto-start paused)");
        }
        notifyServiceState();
    }

    public void stopWirelessAa() {
        ++startGeneration;
        if (reconnectTask != null) { main.removeCallbacks(reconnectTask); reconnectTask = null; }
        if (passiveWatchdog != null) { main.removeCallbacks(passiveWatchdog); passiveWatchdog = null; }
        if (startWorker != null) {
            startWorker.interrupt();
            startWorker = null;
        }
        if (voiceKeyMonitor != null) voiceKeyMonitor.stop();
        if (btServer != null) { btServer.stop(); btServer = null; }
        if (galHost != null) galHost.stop();
        updateProjectionState(false);
        notifyServiceState();
    }

    private synchronized void emitLog(String msg) {
        if (logBuffer.size() > 80) logBuffer.remove(0);
        logBuffer.add(msg);
        if (uiListener != null) uiListener.onLog(msg);
    }

    private void createNotificationChannel() {
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Wireless AA Service", NotificationManager.IMPORTANCE_LOW);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent disconnect = new Intent(this, WirelessAaService.class).setAction(ACTION_DISCONNECT);
        PendingIntent disconnectPi = PendingIntent.getService(this, 1, disconnect,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Android Auto")
                .setContentText(text)
                .setContentIntent(openPi)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.stat_sys_data_bluetooth, "Open", openPi).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.stat_sys_data_bluetooth, "Disconnect", disconnectPi).build())
                .build();
    }

    @Override
    public void onDestroy() {
        if (returnOverlay != null) returnOverlay.hide();
        releaseMediaSession();
        stopWirelessAa();
        if (wifiBridge != null) wifiBridge.unbind();
        super.onDestroy();
    }
}
