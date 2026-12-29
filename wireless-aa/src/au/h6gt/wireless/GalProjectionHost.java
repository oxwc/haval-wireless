package au.h6gt.wireless;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.media.VolumeShaper;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import com.google.android.projection.common.BufferPool;
import com.google.android.projection.proto.Protos;
import com.google.android.projection.protocol.AudioSink;
import com.google.android.projection.protocol.AudioSource;
import com.google.android.projection.protocol.GalReceiver;
import com.google.android.projection.protocol.InputSource;
import com.google.android.projection.protocol.MediaPlaybackStatus;
import com.google.android.projection.protocol.NavigationStatus;
import com.google.android.projection.protocol.SensorSource;
import com.google.android.projection.protocol.Transport;
import com.google.android.projection.protocol.VideoFrame;
import com.google.android.projection.protocol.VideoSink;
import com.google.android.projection.transport.TransportFactory;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hosts Google's native libautoreceiver_jni.so + GalReceiver over TcpDelegate (port 5277)
 * with media + nav guidance audio, mic AudioSource, configurable DPI, and surface re-attach.
 */
public final class GalProjectionHost {
    public static final int TCP_PORT = 5277;

    private static final String ROOT_CERT =
            "-----BEGIN CERTIFICATE-----\n" +
            "MIIDiTCCAnGgAwIBAgIJAMFO56WkVE1CMA0GCSqGSIb3DQEBBQUAMFsxCzAJBgNV\n" +
            "BAYTAlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBW\n" +
            "aWV3MR8wHQYDVQQKDBZHb29nbGUgQXV0b21vdGl2ZSBMaW5rMB4XDTE0MDYwNjE4\n" +
            "MjgxOVoXDTQ0MDYwNTE4MjgxOVowWzELMAkGA1UEBhMCVVMxEzARBgNVBAgMCkNh\n" +
            "bGlmb3JuaWExFjAUBgNVBAcMDU1vdW50YWluIFZpZXcxHzAdBgNVBAoMFkdvb2ds\n" +
            "ZSBBdXRvbW90aXZlIExpbmswggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIB\n" +
            "AQDUH+iIbwwVb74NdI5eBv/ACFmh4ml/NOW7gUVWdYX50n8uQQsHHLCNIhk5VV2H\n" +
            "hanvAZ/XXHPuVAPadE2HpnNqePKF/RDo4eJo/+rOief8gBYq/Z+OQTZeLdNm+GoI\n" +
            "HBrEjU4Ms8IdLuFW0jF8LlIRgekjLHpc7duUl3QpwBlmAWQK40T/SZjprlmhyqfJ\n" +
            "g1rxFdnGbrSibmCsTmb3m6WZyZUyrcwmd7t6q3pHbMABO+o02asPG/YPj/SJo4+i\n" +
            "fb5/Nk56f3hH9pBiPKQXJnVUdVLKMXSRgydDBsGSBol4C0JL77MNDrMR5jdafJ4j\n" +
            "mWmsa2+mnzoAv9AxEL9T0LiNAgMBAAGjUDBOMB0GA1UdDgQWBBS5dqvv8DPQiwrM\n" +
            "fgn8xKR91k7wgjAfBgNVHSMEGDAWgBS5dqvv8DPQiwrMfgn8xKR91k7wgjAMBgNV\n" +
            "HRMEBTADAQH/MA0GCSqGSIb3DQEBBQUAA4IBAQDKcnBsrbB0Jbz2VGJKP2lwYB6P\n" +
            "dCTCCpQu7dVp61UQOX+zWfd2hnNMnLs/r1xPO+eyN0vmw7sD05phaIhbXVauKWZi\n" +
            "9WqWHTaR+9s6CTyBOc1Mye0DMj+4vHt+WLmf0lYjkYUVYvR1EImX8ktXzkVmOqn+\n" +
            "e30siqlZ8pQpsOgegIKfJ+pNQM8c3eXVv3KFMUgjZW33SziZL8IMsLvSO+1LtH37\n" +
            "KqbTEMP6XUwVuZopgGvaHU74eT/WSRGlL7vX4OL5/UXXP4qsGH2Zp7uQlErv4H9j\n" +
            "kMs37UL1vGb4M8RM7Eyu9/RulepSmqZUF+3i+3eby8iGq/3OWk9wgJf7AXnx\n" +
            "-----END CERTIFICATE-----\n";

    private static final String CLIENT_CERT =
            "-----BEGIN CERTIFICATE-----\n" +
            "MIIDIzCCAgsCAgKfMA0GCSqGSIb3DQEBCwUAMFsxCzAJBgNVBAYTAlVTMRMwEQYD\n" +
            "VQQIDApDYWxpZm9ybmlhMRYwFAYDVQQHDA1Nb3VudGFpbiBWaWV3MR8wHQYDVQQK\n" +
            "DBZHb29nbGUgQXV0b21vdGl2ZSBMaW5rMCAXDTE0MDcwNDAwMDAwMFoYDzIwNTEw\n" +
            "NTAxMjAyMzA2WjBRMQswCQYDVQQGEwJDTjEOMAwGA1UECAwFSGViZWkxEDAOBgNV\n" +
            "BAcMB0Jhb2RpbmcxEzARBgNVBAoMCkdyZWF0X1dhbGwxCzAJBgNVBAsMAjAyMIIB\n" +
            "IjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA9mZUZ/0k2wX21IQSQbTiFPWe\n" +
            "iRJMy8w8WyeOhPTHTVqCsTHqVEmopMqx9Z4vQULI/vs8wzvEtOEUp84/ekhQKlkU\n" +
            "MELBovD6Un8BV2N5HW1YTlVYI9YeOiVSJ0UMNsksKrQyeFfEVqqqD2dyTZA/49ic\n" +
            "pipierTUptCpXbPC7J/WzSzTALCKwfRZ1PuEz636loZ2q9t61L3nIZixnKQ7/Ny1\n" +
            "vwkOSo9jOfFIOA/GU2u4wNbuT73YrhjnjKhgTJ94wu5gJeZwNPzYN1ya+k/afyaL\n" +
            "YojfH3BtzlZgf4d6IbucIJyvT9EKbYCxh0144rZKfreOaaRHwFKvbcnINKcHmwID\n" +
            "AQABMA0GCSqGSIb3DQEBCwUAA4IBAQC8Izh6h5r+9iXwcR9rjwXq5IUuuWQdDD3S\n" +
            "861jvrqxQUrQUVeKPmKYoWAWOJyvkbzVwxRsX2dpQFtBloFD188JcUG7dgNsXo/g\n" +
            "YgrylsYTcdZNGMxN6Ms/wAQYyzPvEgsS0sQlsQzPzp2ryUPWE/rN78vmQkBh+5s1\n" +
            "OWDx9Fkd78673dkdGSL/ygLBO4LLmXRk8mBRKtuISiZ8xnpdxaFhsAVU0hecA9sd\n" +
            "wN84/Td3aQla2WCJiDsbB+Caef7TBNCxpARC1EOLRSX0bloIk2QlUrGP5Dbk4Kpj\n" +
            "POkFMabTzZc6ATQxBg6jRMWLjn8FDU35jNB2fYPT+O89QWA0QYer\n" +
            "-----END CERTIFICATE-----\n";

    private static final String PRIVATE_KEY =
            "-----BEGIN PRIVATE KEY-----\n" +
            "MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQD2ZlRn/STbBfbU\n" +
            "hBJBtOIU9Z6JEkzLzDxbJ46E9MdNWoKxMepUSaikyrH1ni9BQsj++zzDO8S04RSn\n" +
            "zj96SFAqWRQwQsGi8PpSfwFXY3kdbVhOVVgj1h46JVInRQw2ySwqtDJ4V8RWqqoP\n" +
            "Z3JNkD/j2JymKmJ6tNSm0Klds8Lsn9bNLNMAsIrB9FnU+4TPrfqWhnar23rUvech\n" +
            "mLGcpDv83LW/CQ5Kj2M58Ug4D8ZTa7jA1u5PvdiuGOeMqGBMn3jC7mAl5nA0/Ng3\n" +
            "XJr6T9p/JotiiN8fcG3OVmB/h3ohu5wgnK9P0QptgLGHTXjitkp+t45ppEfAUq9t\n" +
            "ycg0pwebAgMBAAECggEAQvuehoZytnfwmeUtcV9S9o+vAWRQLDbhUYZ3X/2LEKRC\n" +
            "UxlWsoMzrVjM+BCAmCUnrulto0VkPCfUDaor53oxENIWgugi68DGzBZqru8DxdQr\n" +
            "5V+eDl/u56+tna9PmrUlpJZIAh8Z6NWMVZOxpxRHyhDgxOtQyjrOdGrVH/v2SYzB\n" +
            "sokQSUvalYdGAaM1MreYXz1oVoSWKYNqf0Zwa8G2ysCo3M57wkqoFf/WK/9Z6OBL\n" +
            "naWloJKXT2eaWkDTbT2kHoxn6J1d1wOtZnHtJnwCsWVZ9rbC0/EM++7hioWbTHCr\n" +
            "9MKfDBMukp3WIud4/DH+lfqYEkYw2EUeZtN1S4rBAQKBgQD7lO2FGxjD2v8Ivj5g\n" +
            "KkwnglUnjITbbeqHsmWt/7DOhuwRkts41xtqa1QPYePYwduKAUVLc5jtL3xnbjdJ\n" +
            "lDiLFGrDYRpdku61pvriKhmeiJpYOPfhsHVe+omo+Q9zAnQF9+aQCPu6qrQKDNXf\n" +
            "MLR2wMjioH5cTD9LzL6enciaSwKBgQD6uhq1b3oQOOSZCUWb4cdIk9J6ohV9+kma\n" +
            "BYtNYZrDJr7QlK46XlMPrFv720PeRs/quc2YMeVaR8tgQBPHxoaiyYU+b20k2Psa\n" +
            "t3myBnPybjaC/wX9ZQn9DZC/b9XcVI+Kle/jhRsMxmog+RCL9pdXP5UJLCXCjWUG\n" +
            "WHtMFuz18QKBgQC+xotq8UZRVuMonSMtx0VifHnYeL1SrEI5znU+gfNwWW3wUZ29\n" +
            "t5jJlUP0OjYOa8rwFtCWS71+txCuWizAtg4+oSfoqtzUcpRj2ZDMKkKtLkdkeSa3\n" +
            "1RjcAj6bjOpDO2wCDp+fP8CsJ8BJEryn+AYRO1XaTPwlP4iMEWHHZDz3iwKBgAY1\n" +
            "i6nIm/ZA4nBjyWSF3+CNQJ4m229mPmJhFsUQ0Ltaf0k9FV9+rIHr289N681aZZXD\n" +
            "ijLlsW9d7cxxacv9v6HSaclVCxfpg7ZyqsHc5Qww7Iqr9CMFWIz6xAXpqBsvwOpG\n" +
            "sk0pI7VaSJCOenls3uybN36lqD28MK9Ki6sjujSRAoGAPor3Tp1VhSueevhVo62C\n" +
            "2AuLRlDCSHxpB0ECIjyif7t3zOjRM7ELy11Ak5VhmD+y4B/xPQLL4l+FhOT7mc+M\n" +
            "wEXLnWT08FShkn/ggDKSKsbnu+AvDG0usqFJ/QMAPrw79MIEQ8DiIDLYk3j9+myG\n" +
            "0oMdt3+BIeZopmhImXT4Vbo=\n" +
            "-----END PRIVATE KEY-----\n";

    public interface HostListener {
        void onLog(String msg);
        void onProjectionState(boolean active);
        /** Live link dropped (TCP or GAL), not a local stop. */
        void onLinkLost(String reason);
        /** Album art bytes from GAL media metadata (composite over the card). */
        void onAlbumArt(byte[] art);
        void onReturnToCar();
    }

    private final Context ctx;
    private final HostListener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioManager audioManager;

    private int densityDpi = 200;
    private Surface surface;
    private byte[] lastCsd0;
    private volatile MediaCodec videoDecoder;
    private volatile boolean decoderConfigured;
    private volatile boolean waitForKeyframe;
    private boolean forceSwDecoder;
    private Thread videoOutThread;
    // Surface the running decoder is bound to, and when it was (re)configured, so a
    // SurfaceView hand-over a *new* surface re-attaches instead of leaving a dead one.
    private Surface configuredSurface;
    private volatile long decoderConfiguredAtMs;
    private static final long KEYFRAME_WAIT_LIMIT_MS = 2500;

    private static final int VIDEO_W = 1920;
    private static final int VIDEO_H = 1080;
    private static final int VIDEO_H_MARGIN = 360;
    private static final int TOUCH_W = 1920;
    private static final int TOUCH_H = 720;
    private static final int[] GUIDANCE_SAMPLE_RATES = {48000, 16000};

    private AudioTrack mediaTrack;
    private AudioTrack guidanceTrack;
    private AudioPumper mediaPumper;
    private AudioPumper guidancePumper;
    private int guidanceSessionId = -1;
    private AudioSink mediaAudio;
    private AudioSink guidanceAudio;

    private AudioSource micSource;
    private AudioRecord micRecord;
    private volatile boolean micStreaming;
    private Thread micThread;

    private TransportFactory transportFactory;
    private TransportFactory.FactoryHandle tcpHandle;
    private ServerSocket serverSocket;
    private GalReceiver galReceiver;
    private VideoSink videoSink;
    private InputSource inputSource;
    private SensorSource sensors;
    private RvcMonitor rvcMonitor;
    private ClusterBridge clusterBridge;
    private String lastRoadName = "";
    private int lastArrowIcon = 0;
    private int lastDistMeters = 0;
    private int lastMediaDurSec = 0;
    private AudioFocusRequest mediaFocusRequest;
    private volatile String phoneBtMac;
    private Object aptivBtConnMgr;
    private volatile boolean a2dpBlocked;

    private final AudioManager.OnAudioFocusChangeListener afListener = focusChange -> {
        if (galReceiver == null) return;
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
            galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_LOSS, true);
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_LOSS_TRANSIENT, true);
        } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_LOSS_TRANSIENT_CAN_DUCK, true);
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_GAIN, true);
        }
    };

    public GalProjectionHost(Context ctx, HostListener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
        this.audioManager = (AudioManager) this.ctx.getSystemService(Context.AUDIO_SERVICE);
        this.mediaFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setOnAudioFocusChangeListener(afListener)
                .build();
    }

    public void setPhoneBtMac(String mac) {
        this.phoneBtMac = mac;
    }

    private void blockA2dpIfKnown() {
        String mac = phoneBtMac;
        if (mac == null || mac.isEmpty() || a2dpBlocked) return;
        try {
            if (aptivBtConnMgr == null) {
                Class<?> cls = Class.forName("aptiv.bluetooth.AptivBluetoothConnectionManager");
                aptivBtConnMgr = cls.getConstructor(Context.class).newInstance(ctx);
            }
            boolean ok = (Boolean) aptivBtConnMgr.getClass()
                    .getMethod("blockProfileForDevice", String.class, int.class)
                    .invoke(aptivBtConnMgr, mac, 6);
            a2dpBlocked = ok;
            Log.i("H6GTWirelessAA", "Blocked BT A2DP_SINK for " + mac + " -> " + ok);
        } catch (Throwable t) {
            Log.w("H6GTWirelessAA", "blockA2dpIfKnown err: " + t.getMessage());
        }
    }

    private void unblockA2dp() {
        if (!a2dpBlocked || aptivBtConnMgr == null) return;
        try {
            aptivBtConnMgr.getClass()
                    .getMethod("unBlockProfileForDevice", String.class, int.class)
                    .invoke(aptivBtConnMgr, "FF:FF:FF:FF:FF:FF", 0x3f);
            Log.i("H6GTWirelessAA", "Unblocked BT A2DP_SINK");
        } catch (Throwable ignored) {}
        a2dpBlocked = false;
    }

    public void setDensityDpi(int dpi) {
        this.densityDpi = dpi;
    }

    public synchronized void setSurface(Surface newSurface) {
        this.surface = newSurface;
        if (newSurface == null) {
            releaseDecoder();
            return;
        }
        if (lastCsd0 == null) return;
        // Re-attach whenever the SurfaceView hands us a surface the running decoder is
        // not already bound to (fresh connect, or a hand-over after activity re-entry /
        // route change). Previously this only fired when not configured, so a new surface
        // left the decoder rendering to a dead one and the screen stayed blank.
        if (!decoderConfigured || configuredSurface != newSurface) {
            configureDecoder(lastCsd0, VIDEO_W, VIDEO_H);
            // Nudge the phone to resend a keyframe against the fresh surface.
            requestProjectedVideoFocus();
        }
    }

    public void sendTouch(MotionEvent ev) {
        if (inputSource != null) {
            inputSource.sendTouchEvent(ev);
        }
    }

    private static final int[] MEDIA_KEYS = {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_SEARCH
    };

    public boolean sendKey(KeyEvent ev) {
        InputSource source = inputSource;
        if (source == null) return false;
        for (int key : MEDIA_KEYS) {
            if (ev.getKeyCode() == key) {
                source.sendKeyEvent(ev);
                return true;
            }
        }
        return false;
    }

    public boolean sendVoiceAssist() {
        InputSource source = inputSource;
        if (source == null) return false;
        long now = android.os.SystemClock.uptimeMillis();
        source.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SEARCH, 0));
        source.sendKeyEvent(new KeyEvent(now, now + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SEARCH, 0));
        android.util.Log.i("H6GTWirelessAA", "Injected AA voice key (KEYCODE_SEARCH)");
        return true;
    }

    public void updateNightMode(boolean night) {
        if (sensors != null) {
            try { sensors.reportNightModeData(night); } catch (Throwable ignored) {}
        }
    }

    /** Yield projected video while the factory reverse/360 camera HMI is up (log-driven). */
    public void setNativeCameraActive(boolean active) {
        listener.onLog("Camera HMI active=" + active + " (log monitor)");
        if (videoSink != null) {
            try { videoSink.setVideoFocus(active ? 2 : 1, 0, true); } catch (Throwable ignored) {}
        }
    }

    public void requestProjectedVideoFocus() {
        if (videoSink != null) {
            try {
                videoSink.setVideoFocus(2, 0, false);
                if (handler != null) {
                    handler.postDelayed(() -> {
                        if (videoSink != null) {
                            try { videoSink.setVideoFocus(1, 0, true); } catch (Throwable ignored) {}
                        }
                    }, 50);
                } else {
                    videoSink.setVideoFocus(1, 0, true);
                }
            } catch (Throwable ignored) {}
        }
    }

    public void start() {
        if (transportFactory != null) return;
        initGal();
        TransportFactory.TcpConnectionSocketOptions opts = new TransportFactory.TcpConnectionSocketOptions();
        opts.enableSendNoDelay = true;
        opts.readSocketBufferSize = 524288;
        opts.readTimeoutInMillis = 10000;

        transportFactory = TransportFactory.builder()
                .setContext(ctx)
                .setServerSocketProvider(() -> {
                    if (serverSocket == null || serverSocket.isClosed()) {
                        serverSocket = new ServerSocket(TCP_PORT);
                        serverSocket.setReuseAddress(true);
                    }
                    return serverSocket;
                })
                .setTcpConnectionSocketOptions(opts)
                .build();

        tcpHandle = transportFactory.open(null, new TransportFactory.Callback() {
            @Override
            public void onConnected(Transport transport) {
                listener.onLog("TCP connected -> starting GalReceiver (" + densityDpi + " DPI)");
                blockA2dpIfKnown();
                if (galReceiver != null) {
                    galReceiver.start(transport);
                    int nightMask = ctx.getResources().getConfiguration().uiMode
                            & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                    updateNightMode(nightMask == android.content.res.Configuration.UI_MODE_NIGHT_YES);
                }
            }

            @Override
            public void onDisconnected() {
                listener.onLog("TCP disconnected");
                unblockA2dp();
                if (clusterBridge != null) clusterBridge.setAaSourceActive(false);
                listener.onProjectionState(false);
                listener.onLinkLost("TCP disconnected");
            }
        });
        listener.onLog("TCP projection server listening on port " + TCP_PORT);
        if (rvcMonitor == null) {
            rvcMonitor = new RvcMonitor(new RvcMonitor.Callback() {
                @Override public void onReverseCameraChanged(boolean active) {
                    listener.onLog("RVC/AVM active=" + active);
                    if (videoSink != null) {
                        videoSink.setVideoFocus(active ? 2 : 1, 0, true);
                    }
                }
                @Override public void onLog(String msg) { listener.onLog(msg); }
            });
        }
        rvcMonitor.start();
        if (clusterBridge == null) {
            clusterBridge = new ClusterBridge(ctx, listener::onLog);
        }
        clusterBridge.connect();
    }

    public void stop() {
        if (rvcMonitor != null) { rvcMonitor.stop(); }
        if (clusterBridge != null) {
            clusterBridge.setAaSourceActive(false);
            clusterBridge.disconnect();
        }
        listener.onProjectionState(false);
        unblockA2dp();
        stopMic();
        if (audioManager != null && mediaFocusRequest != null) {
            audioManager.abandonAudioFocusRequest(mediaFocusRequest);
        }
        if (galReceiver != null) {
            try { galReceiver.stop(Transport.StopReason.HU_BYEBYE); } catch (Throwable ignored) {}
            try { galReceiver.destroy(); } catch (Throwable ignored) {}
            galReceiver = null;
        }
        if (tcpHandle != null) {
            try { tcpHandle.interrupt(); } catch (Throwable ignored) {}
            tcpHandle = null;
        }
        if (transportFactory != null) {
            try { transportFactory.shutdown(); } catch (Throwable ignored) {}
            transportFactory = null;
        }
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (IOException ignored) {}
            serverSocket = null;
        }
        lastCsd0 = null;
        releaseDecoder();
        releaseAudio();
    }

    private void initGal() {
        GalReceiver.CarInfo carInfo = new GalReceiver.CarInfo(
                "Haval", "H6GT", "2024", "AU-B03G", 1,
                "Aptiv", "gwmv3", "1.0", "1.0", false, 0, "Haval");

        galReceiver = new GalReceiver(
                new GalReceiver.AppMessageListener() {
                    @Override public void onBatteryStatusNotification(int l, int t, boolean c) {}
                    @Override public void onDisconnected(Transport.StopReason r) {
                        listener.onLog("GAL disconnected: " + r);
                        listener.onProjectionState(false);
                        listener.onLinkLost("GAL " + r);
                    }
                    @Override public void onNavigationFocusRequest(int f) {
                        // Maps waits for this answer before starting a route. Like the
                        // stock receiver, always grant navigation focus to the phone.
                        if (galReceiver == null) return;
                        galReceiver.sendNavigationFocusState(GalReceiver.NAVIGATION_FOCUS_STATE_PROJECTED);
                        android.util.Log.i("H6GTWirelessAA", "Navigation focus granted to phone (request=" + f + ")");
                    }
                    @Override public void onPoorWirelessNetworkConnectivity() {
                        listener.onLog("Poor wireless connectivity");
                    }
                    @Override public void onUnrecoverableError(Protos.MessageStatus s) {
                        listener.onLog("GAL unrecoverable error: " + s);
                    }
                    @Override public void onVoiceSessionNotification(int s) {
                        android.util.Log.d("H6GTWirelessAA", "Voice session notification=" + s);
                    }
                },
                req -> {
                    if (galReceiver == null) return;
                    if (req == 4) {
                        if (audioManager != null && mediaFocusRequest != null) {
                            audioManager.abandonAudioFocusRequest(mediaFocusRequest);
                        }
                        galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_LOSS, false);
                    } else if (req == 2) {
                        galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_GAIN_TRANSIENT, false);
                    } else if (req == 3) {
                        galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_GAIN_TRANSIENT_GUIDANCE_ONLY, false);
                    } else {
                        if (audioManager != null && mediaFocusRequest != null) {
                            audioManager.requestAudioFocus(mediaFocusRequest);
                        }
                        galReceiver.setAudioFocus(GalReceiver.AUDIO_FOCUS_STATE_GAIN, false);
                    }
                },
                (icon, name) -> android.util.Log.i("H6GTWirelessAA", "AA phone discovery callback received"),
                new GalReceiver.ByeByeHandler() {
                    @Override public void onByeByeRequest(int reason) {
                        listener.onLog("ByeBye request: " + reason);
                        try {
                            if (galReceiver != null) {
                                galReceiver.getClass().getMethod("sendByeByeResponse").invoke(galReceiver);
                            }
                        } catch (Throwable ignored) {}
                        listener.onReturnToCar();
                    }
                    @Override public void onByeByeResponse() {}
                },
                handler, carInfo, ROOT_CERT, CLIENT_CERT, PRIVATE_KEY);

        videoSink = new VideoSink(new VideoSink.ProjectionListener() {
            @Override
            public void onCodecConfig(byte[] data) {
                lastCsd0 = data;
                configureDecoder(data, VIDEO_W, VIDEO_H);
                if (clusterBridge != null) clusterBridge.setAaSourceActive(true);
                listener.onProjectionState(true);
            }

            @Override
            public void onProjectionUpdate(VideoFrame frame) {
                decodeFrame(frame);
                if (videoSink != null) {
                    videoSink.ackFrames(frame.sessionId, 1);
                }
                if (frame != null && frame.data != null) {
                    BufferPool.returnBuffer(frame.data);
                    frame.data = null;
                }
            }

            @Override
            public void onVideoFocusRequest(int focus, int reason) {
                listener.onLog("VideoFocus request=" + focus + " reason=" + reason);
                if (videoSink != null) {
                    videoSink.setVideoFocus(focus, reason, false);
                }
                if (focus == 2) {
                    listener.onReturnToCar();
                }
            }
        }, true, 700);

        inputSource = new InputSource(new InputSource.InputInjector() {});

        mediaAudio = new AudioSink(new AudioSink.AudioListener() {
            @Override public void mediaConfigurationCallback(int idx) {}
            @Override public void onCodecConfig(byte[] data) {}
            @Override public void onSetUp(int codecType) {
                if (mediaTrack == null) {
                    mediaTrack = buildPcmTrack(48000, AudioFormat.CHANNEL_OUT_STEREO,
                            AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC);
                    mediaPumper = new AudioPumper(mediaTrack, "AA-MediaAudio", 98304, 4, mediaAudio, true);
                }
            }
            @Override public void onShutdown() {
                if (mediaPumper != null) { mediaPumper.stop(); mediaPumper = null; }
                if (mediaTrack != null) { try { mediaTrack.release(); } catch (Throwable ignored) {} mediaTrack = null; }
            }
            @Override public void onStart(int sessionId) {
                if (clusterBridge != null) clusterBridge.setAaSourceActive(true);
                if (mediaPumper != null) mediaPumper.beginStream(sessionId);
                else if (mediaTrack != null) mediaTrack.play();
            }
            @Override public void onStop(int sessionId) {
                if (mediaPumper != null) mediaPumper.endStream(sessionId);
                if (mediaTrack != null) {
                    try { mediaTrack.pause(); } catch (Throwable ignored) {}
                }
            }
            @Override public void onAudioData(int sessionId, long ts, byte[] data) {
                if (mediaPumper != null && data != null && data.length > 0) {
                    mediaPumper.offer(sessionId, data);
                } else if (mediaAudio != null) {
                    mediaAudio.ackFrames(sessionId, 1);
                }
            }
        });

        guidanceAudio = new AudioSink(new AudioSink.AudioListener() {
            @Override public void mediaConfigurationCallback(int idx) {
                if (idx < 0 || idx >= GUIDANCE_SAMPLE_RATES.length) {
                    Log.w("H6GTWirelessAA", "Invalid guidance audio configuration index " + idx);
                    return;
                }
                synchronized (GalProjectionHost.this) {
                    int sampleRate = GUIDANCE_SAMPLE_RATES[idx];
                    Log.i("H6GTWirelessAA", "Negotiated guidance audio config " + idx
                            + " at " + sampleRate + " Hz");
                    configureGuidanceTrack(sampleRate);
                }
            }
            @Override public void onCodecConfig(byte[] data) {}
            @Override public void onSetUp(int codecType) {}
            @Override public void onShutdown() {
                synchronized (GalProjectionHost.this) {
                    guidanceSessionId = -1;
                    releaseGuidanceTrack();
                }
            }
            @Override public void onStart(int sessionId) {
                synchronized (GalProjectionHost.this) {
                    if (guidanceTrack == null) {
                        Log.w("H6GTWirelessAA", "No guidance configuration received before start; using config 0");
                        configureGuidanceTrack(GUIDANCE_SAMPLE_RATES[0]);
                    }
                    guidanceSessionId = sessionId;
                    guidancePumper.beginStream(sessionId);
                }
            }
            @Override public void onStop(int sessionId) {
                synchronized (GalProjectionHost.this) {
                    if (guidanceSessionId != sessionId) return;
                    guidanceSessionId = -1;
                    if (guidancePumper != null) guidancePumper.endStream(sessionId);
                    if (guidanceTrack != null) {
                        try { guidanceTrack.pause(); } catch (Throwable ignored) {}
                    }
                }
            }
            @Override public void onAudioData(int sessionId, long ts, byte[] data) {
                synchronized (GalProjectionHost.this) {
                    if (guidancePumper != null && data != null && data.length > 0) {
                        guidancePumper.offer(sessionId, data);
                        return;
                    }
                }
                if (guidanceAudio != null) guidanceAudio.ackFrames(sessionId, 1);
            }
        });

        micSource = new AudioSource(Protos.MediaCodecType.MEDIA_CODEC_AUDIO_PCM, new AudioSource.AudioSourceListener() {
            @Override public void ackCallback(int sessionId, int ackCount) {}
            @Override public int microphoneRequestCallback(boolean open, boolean anc, boolean ec, int maxUnacked) {
                listener.onLog("Mic request open=" + open);
                if (open) startMic(); else stopMic();
                return 0;
            }
        });

        sensors = new SensorSource(
                new int[] { 10, 13 }, 0x100,
                new Protos.FuelType[] { Protos.FuelType.FUEL_TYPE_UNLEADED },
                new Protos.EvConnectorType[] { Protos.EvConnectorType.EV_CONNECTOR_TYPE_UNKNOWN });

        galReceiver.registerCarService(1, videoSink);
        galReceiver.registerCarService(2, inputSource);
        galReceiver.registerCarService(3, sensors);
        galReceiver.registerCarService(4, mediaAudio);
        galReceiver.registerCarService(5, guidanceAudio);
        galReceiver.registerCarService(7, micSource);

        // Configure native properties AFTER registerCarService() initializes native handles
        videoSink.setCodecType(Protos.MediaCodecType.MEDIA_CODEC_VIDEO_H264_BP);
        videoSink.setDisplayIdAndType(0, Protos.DisplayType.DISPLAY_TYPE_MAIN);
        videoSink.addSupportedConfiguration(Protos.VideoConfiguration.newBuilder()
                .setCodecResolution(Protos.VideoCodecResolutionType.VIDEO_1920x1080)
                .setFrameRate(Protos.VideoFrameRateType.VIDEO_FPS_60)
                .setWidthMargin(0)
                .setHeightMargin(VIDEO_H_MARGIN)
                .setDensity(densityDpi)
                .build());

        inputSource.setDisplayId(0);
        inputSource.registerKeyCodes(MEDIA_KEYS);
        inputSource.registerTouchScreen(TOUCH_W, TOUCH_H, 1);

        mediaAudio.setAudioType(Protos.AudioStreamType.AUDIO_STREAM_MEDIA);
        mediaAudio.setCodecType(Protos.MediaCodecType.MEDIA_CODEC_AUDIO_PCM);
        mediaAudio.addSupportedConfiguration(48000, 16, 2);

        guidanceAudio.setAudioType(Protos.AudioStreamType.AUDIO_STREAM_GUIDANCE);
        guidanceAudio.setCodecType(Protos.MediaCodecType.MEDIA_CODEC_AUDIO_PCM);
        for (int sampleRate : GUIDANCE_SAMPLE_RATES) {
            guidanceAudio.addSupportedConfiguration(sampleRate, 16, 1);
        }

        micSource.setConfig(16000, 16, 1);

        NavigationStatus navStatus = new NavigationStatus(new NavigationStatus.NavigationStatusListener() {
            @Override public void onNavigationCurrentPosition(Protos.NavigationCurrentPosition p) {
                if (p == null) return;
                try {
                    boolean hasSd = (Boolean) p.getClass().getMethod("hasStepDistance").invoke(p);
                    if (hasSd) {
                        Object sd = p.getClass().getMethod("getStepDistance").invoke(p);
                        if (sd != null && (Boolean) sd.getClass().getMethod("hasDistance").invoke(sd)) {
                            Object dist = sd.getClass().getMethod("getDistance").invoke(sd);
                            if (dist != null) {
                                lastDistMeters = (Integer) dist.getClass().getMethod("getMeters").invoke(dist);
                                if (clusterBridge != null) {
                                    clusterBridge.updateTurnByTurn(lastRoadName, lastArrowIcon, lastDistMeters);
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
            @Override public void onNavigationState(Protos.NavigationState s) {
                if (s == null) return;
                try {
                    int count = (Integer) s.getClass().getMethod("getStepsCount").invoke(s);
                    if (count > 0) {
                        Object step = s.getClass().getMethod("getSteps", int.class).invoke(s, 0);
                        if (step != null) {
                            if ((Boolean) step.getClass().getMethod("hasManeuver").invoke(step)) {
                                Object man = step.getClass().getMethod("getManeuver").invoke(step);
                                if (man != null) {
                                    Object navType = man.getClass().getMethod("getType").invoke(man);
                                    if (navType != null) {
                                        lastArrowIcon = (Integer) navType.getClass().getMethod("getNumber").invoke(navType);
                                    }
                                }
                            }
                            if ((Boolean) step.getClass().getMethod("hasRoad").invoke(step)) {
                                Object road = step.getClass().getMethod("getRoad").invoke(step);
                                if (road != null) {
                                    int rc = (Integer) road.getClass().getMethod("getNameCount").invoke(road);
                                    if (rc > 0) {
                                        lastRoadName = String.valueOf(road.getClass().getMethod("getName", int.class).invoke(road, 0));
                                    }
                                }
                            }
                        }
                        android.util.Log.i("H6GTWirelessAA", "GAL NavState road=" + lastRoadName
                                + " icon=" + lastArrowIcon + " dist=" + lastDistMeters);
                        if (clusterBridge != null) {
                            clusterBridge.updateTurnByTurn(lastRoadName, lastArrowIcon, lastDistMeters);
                        }
                    }
                } catch (Throwable ignored) {}
            }
            @Override public void onStatus(int status) {
                android.util.Log.i("H6GTWirelessAA", "GAL NaviStatus=" + status);
                if (clusterBridge != null) clusterBridge.updateNaviStatus(status == 1);
            }
            @Override public void onNextTurn(String roadName, int turnSide, int event, byte[] img, int num, int unit) {
                android.util.Log.i("H6GTWirelessAA", "GAL NextTurn road=" + roadName + " event=" + event);
                lastRoadName = roadName != null ? roadName : "";
                lastArrowIcon = event;
                if (clusterBridge != null) clusterBridge.updateTurnByTurn(lastRoadName, lastArrowIcon, 0);
            }
            @Override public void onNextTurnDistance(int distMeters, int timeSec, int dispDist, int dispUnit) {
                lastDistMeters = distMeters;
                if (clusterBridge != null) clusterBridge.updateTurnByTurn(lastRoadName, lastArrowIcon, distMeters);
            }
        }, 500, Protos.NavigationStatusService.InstrumentClusterType.ENUM, 480, 480, 16);

        MediaPlaybackStatus mediaStatus = new MediaPlaybackStatus(new MediaPlaybackStatus.MediaPlaybackStatusListener() {
            @Override public void onMediaMetadata(String title, String album, String artist, byte[] art,
                                                  String playlist, int dur, int rating) {
                android.util.Log.i("H6GTWirelessAA", "GAL MediaMetadata title=" + title + " artist=" + artist + " album=" + album + " dur=" + dur);
                if (dur > 0) {
                    lastMediaDurSec = dur > 1000 ? dur / 1000 : dur;
                }
                if (clusterBridge != null) clusterBridge.updateMediaTrack(title, artist, album, art);
                listener.onAlbumArt(art); // null/empty clears the overlay on track change
            }
            @Override public void onMediaStatus(int state, String source, int pos,
                                                boolean shuf, boolean rep, boolean rep1) {
                android.util.Log.i("H6GTWirelessAA", "GAL MediaStatus state=" + state + " source=" + source + " pos=" + pos);
                if (clusterBridge != null) {
                    if (state == 2) clusterBridge.setAaSourceActive(true);
                    clusterBridge.updateMediaPlayStatus(state);
                    clusterBridge.updateMediaPlayTime(pos, lastMediaDurSec);
                }
            }
        });

        galReceiver.registerCarService(9, navStatus);
        galReceiver.registerCarService(10, mediaStatus);
    }

    private void startMic() {
        if (micStreaming) return;
        int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            micRecord = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, 4096));
            if (micRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                listener.onLog("Mic AudioRecord init failed");
                return;
            }
            micStreaming = true;
            micRecord.startRecording();
            micThread = new Thread(() -> {
                byte[] buf = new byte[1024];
                while (micStreaming && micRecord != null) {
                    int n = micRecord.read(buf, 0, buf.length);
                    if (n > 0 && micSource != null) {
                        byte[] pkt = new byte[n];
                        System.arraycopy(buf, 0, pkt, 0, n);
                        micSource.send(System.nanoTime() / 1000L, pkt);
                    }
                }
            }, "AA-Mic");
            micThread.start();
        } catch (Throwable t) {
            listener.onLog("Mic err: " + t.getMessage());
            stopMic();
        }
    }

    private void stopMic() {
        micStreaming = false;
        if (micThread != null) { micThread.interrupt(); micThread = null; }
        if (micRecord != null) {
            try { micRecord.stop(); } catch (Throwable ignored) {}
            try { micRecord.release(); } catch (Throwable ignored) {}
            micRecord = null;
        }
    }

    private static AudioTrack buildPcmTrack(int sampleRate, int channels, int usage, int contentType) {
        int minBuf = AudioTrack.getMinBufferSize(sampleRate, channels, AudioFormat.ENCODING_PCM_16BIT);
        int targetBuf = (channels == AudioFormat.CHANNEL_OUT_MONO)
                ? Math.max(minBuf * 4, 32768)
                : Math.max(minBuf * 6, 262144);
        return new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(contentType)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(channels)
                        .build())
                .setBufferSizeInBytes(targetBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
    }

    private synchronized void configureDecoder(byte[] csd0, int w, int h) {
        if (surface == null) return;
        releaseDecoder();
        try {
            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
            fmt.setInteger(MediaFormat.KEY_PRIORITY, 0);
            if (csd0 != null && csd0.length > 0) {
                fmt.setByteBuffer("csd-0", ByteBuffer.wrap(csd0));
            }
            if (forceSwDecoder) {
                videoDecoder = MediaCodec.createByCodecName("OMX.google.h264.decoder");
            } else {
                videoDecoder = MediaCodec.createDecoderByType("video/avc");
            }
            videoDecoder.configure(fmt, surface, null, 0);
            videoDecoder.start();
            waitForKeyframe = true;
            decoderConfigured = true;
            configuredSurface = surface;
            decoderConfiguredAtMs = android.os.SystemClock.uptimeMillis();
            startVideoOutThread();
            listener.onLog("H.264 MediaCodec started (" + w + "x" + h + (forceSwDecoder ? " SW" : " HW") + ")");
        } catch (Throwable t) {
            listener.onLog("MediaCodec err: " + t.getMessage());
            if (!forceSwDecoder) {
                forceSwDecoder = true;
                configureDecoder(csd0, w, h);
            }
        }
    }

    private void startVideoOutThread() {
        // A blocked dequeue can outlive stop/start. Never adopt a newer codec.
        final MediaCodec dec = videoDecoder;
        Thread prev = videoOutThread;
        if (prev != null) prev.interrupt();
        Thread t = new Thread(() -> {
            boolean firstOutput = true;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (decoderConfigured && dec == videoDecoder && !Thread.currentThread().isInterrupted()) {
                try {
                    int outIdx = dec.dequeueOutputBuffer(info, 10000);
                    while (outIdx >= 0 && decoderConfigured && dec == videoDecoder) {
                        dec.releaseOutputBuffer(outIdx, true);
                        if (firstOutput) {
                            firstOutput = false;
                            listener.onLog("First video buffer submitted after "
                                    + (android.os.SystemClock.uptimeMillis() - decoderConfiguredAtMs) + " ms");
                        }
                        outIdx = dec.dequeueOutputBuffer(info, 0);
                    }
                } catch (Throwable ignored) {
                    if (!decoderConfigured || dec != videoDecoder) break;
                }
            }
        }, "AA-VideoOut");
        videoOutThread = t;
        t.start();
    }

    private void decodeFrame(VideoFrame frame) {
        MediaCodec dec = videoDecoder;
        if (!decoderConfigured || dec == null || frame == null || frame.data == null) return;
        ByteBuffer src = frame.data.duplicate();
        if (waitForKeyframe) {
            boolean hasIdr = containsIdrOrSps(src);
            boolean expired = android.os.SystemClock.uptimeMillis() - decoderConfiguredAtMs
                    > KEYFRAME_WAIT_LIMIT_MS;
            // Drop frames until an IDR arrives, but bound the wait: if the phone has not
            // sent one within the limit, accept the frame anyway (brief artefacts beat a
            // minutes-long blank screen).
            if (!hasIdr && !expired) return;
            waitForKeyframe = false;
            src.rewind();
        }
        try {
            int inIdx = dec.dequeueInputBuffer(100000);
            if (inIdx >= 0) {
                ByteBuffer inBuf = dec.getInputBuffer(inIdx);
                if (inBuf != null) {
                    inBuf.clear();
                    int size = src.remaining();
                    inBuf.put(src);
                    dec.queueInputBuffer(inIdx, 0, size, System.nanoTime() / 1000L, 0);
                }
            } else {
                waitForKeyframe = true;
            }
        } catch (Throwable t) {
            synchronized (this) {
                if (dec != videoDecoder || !decoderConfigured) return;
                if (!forceSwDecoder && surface != null && lastCsd0 != null) {
                    forceSwDecoder = true;
                    listener.onLog("HW decoder failed (" + t.getClass().getSimpleName() + "), switching to SW");
                    configureDecoder(lastCsd0, VIDEO_W, VIDEO_H);
                }
            }
        }
    }

    private static boolean containsIdrOrSps(ByteBuffer buf) {
        int pos = buf.position();
        int lim = buf.limit();
        int zeros = 0;
        for (int i = pos; i < lim - 1; i++) {
            byte b = buf.get(i);
            if (b == 0) {
                zeros++;
            } else {
                if (b == 1 && zeros >= 2) {
                    int nalType = buf.get(i + 1) & 0x1f;
                    if (nalType == 5 || nalType == 7) return true;
                }
                zeros = 0;
            }
        }
        return false;
    }

    private static final class AudioPumper implements AudioTrack.OnPlaybackPositionUpdateListener {
        private static final VolumeShaper.Configuration RAMP_IN = new VolumeShaper.Configuration.Builder()
                .setDuration(300)
                .setCurve(new float[] { 0f, 1f }, new float[] { 0f, 1f })
                .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR)
                .build();

        private final AudioTrack track;
        private final int prebufferBytes;
        private final int frameBytes;
        private final AudioSink sink;
        private final boolean rampOnStart;
        private final Handler watchdog = new Handler(Looper.getMainLooper());
        private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(256);
        private final AtomicInteger pendingAcks = new AtomicInteger(0);
        private final AtomicBoolean underflowLatched = new AtomicBoolean(false);
        private volatile boolean active = true;
        private volatile boolean streamPlaying = false;
        private volatile boolean waitingForPlay = false;
        private volatile int activeSessionId = -1;
        private int periodFrames = 0;
        private int bufferedSinceStart = 0;
        private VolumeShaper activeShaper;
        private final Thread thread;

        private final Runnable underflowTask;

        AudioPumper(AudioTrack track, String name, int prebufferBytes, int frameBytes,
                    AudioSink sink, boolean rampOnStart) {
            this.track = track;
            this.prebufferBytes = prebufferBytes;
            this.frameBytes = frameBytes;
            this.sink = sink;
            this.rampOnStart = rampOnStart;
            this.underflowTask = () -> {
                if (!active || !streamPlaying) return;
                if (underflowLatched.compareAndSet(false, true)) {
                    int sid = activeSessionId;
                    if (this.sink != null && sid >= 0) {
                        try { this.sink.sendUnderflowNotification(sid); } catch (Throwable ignored) {}
                    }
                    if (this.prebufferBytes > 0) {
                        waitingForPlay = true;
                        bufferedSinceStart = 0;
                        try { this.track.pause(); } catch (Throwable ignored) {}
                    }
                }
            };
            try {
                track.setPlaybackPositionUpdateListener(this, watchdog);
                this.periodFrames = 1024;
                track.setPositionNotificationPeriod(this.periodFrames);
            } catch (Throwable ignored) {}

            this.thread = new Thread(() -> {
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
                } catch (Throwable ignored) {}
                while (active) {
                    try {
                        byte[] buf = queue.take();
                        int frames = buf.length / Math.max(1, this.frameBytes);
                        if (frames > 0 && frames != this.periodFrames) {
                            this.periodFrames = frames;
                            try { track.setPositionNotificationPeriod(frames); } catch (Throwable ignored) {}
                        }
                        track.write(buf, 0, buf.length, AudioTrack.WRITE_BLOCKING);
                        if (waitingForPlay) {
                            bufferedSinceStart += buf.length;
                            if (bufferedSinceStart >= prebufferBytes) {
                                waitingForPlay = false;
                                underflowLatched.set(false);
                                startTrackWithRamp();
                                armWatchdog();
                            }
                        }
                    } catch (InterruptedException ignored) {
                        if (!active) break;
                    } catch (Throwable ignored) {}
                }
            }, name);
            this.thread.start();
        }

        private void startTrackWithRamp() {
            try {
                if (rampOnStart) {
                    if (activeShaper != null) {
                        try { activeShaper.close(); } catch (Throwable ignored) {}
                    }
                    activeShaper = track.createVolumeShaper(RAMP_IN);
                    track.play();
                    activeShaper.apply(VolumeShaper.Operation.PLAY);
                } else {
                    track.play();
                }
            } catch (Throwable t) {
                try { track.play(); } catch (Throwable ignored) {}
            }
        }

        private void armWatchdog() {
            watchdog.removeCallbacks(underflowTask);
            if (active && streamPlaying) {
                watchdog.postDelayed(underflowTask, 1000);
            }
        }

        @Override
        public void onMarkerReached(AudioTrack track) {}

        @Override
        public void onPeriodicNotification(AudioTrack track) {
            if (!active || !streamPlaying) return;
            int sid = activeSessionId;
            if (pendingAcks.get() > 0 && pendingAcks.decrementAndGet() >= 0 && sink != null && sid >= 0) {
                try { sink.ackFrames(sid, new long[] { System.nanoTime() }); } catch (Throwable ignored) {}
            }
            armWatchdog();
        }

        void beginStream(int sessionId) {
            activeSessionId = sessionId;
            streamPlaying = true;
            underflowLatched.set(false);
            bufferedSinceStart = 0;
            if (prebufferBytes <= 0) {
                waitingForPlay = false;
                startTrackWithRamp();
                armWatchdog();
            } else {
                waitingForPlay = true;
            }
        }

        void offer(int sessionId, byte[] data) {
            activeSessionId = sessionId;
            if (!queue.offer(data)) {
                queue.poll();
                queue.offer(data);
            } else {
                pendingAcks.incrementAndGet();
            }
        }

        void endStream(int sessionId) {
            streamPlaying = false;
            waitingForPlay = false;
            bufferedSinceStart = 0;
            watchdog.removeCallbacks(underflowTask);
            queue.clear();
            int rem = pendingAcks.getAndSet(0);
            if (rem > 0 && sink != null && sessionId >= 0) {
                long[] ts = new long[Math.min(rem, 4096)];
                long now = System.nanoTime();
                for (int i = 0; i < ts.length; i++) ts[i] = now;
                try { sink.ackFrames(sessionId, ts); } catch (Throwable ignored) {}
            }
        }

        void stop() {
            active = false;
            streamPlaying = false;
            watchdog.removeCallbacks(underflowTask);
            queue.clear();
            pendingAcks.set(0);
            if (activeShaper != null) {
                try { activeShaper.close(); } catch (Throwable ignored) {}
                activeShaper = null;
            }
            thread.interrupt();
        }
    }

    private synchronized void releaseDecoder() {
        decoderConfigured = false;
        configuredSurface = null;
        if (videoOutThread != null) {
            videoOutThread.interrupt();
            videoOutThread = null;
        }
        if (videoDecoder != null) {
            try { videoDecoder.stop(); } catch (Throwable ignored) {}
            try { videoDecoder.release(); } catch (Throwable ignored) {}
            videoDecoder = null;
        }
    }

    private synchronized void releaseAudio() {
        if (mediaTrack != null) {
            try { mediaTrack.stop(); } catch (Throwable ignored) {}
            try { mediaTrack.release(); } catch (Throwable ignored) {}
            mediaTrack = null;
        }
        guidanceSessionId = -1;
        releaseGuidanceTrack();
    }

    private void configureGuidanceTrack(int sampleRate) {
        if (guidanceTrack != null && guidanceTrack.getSampleRate() == sampleRate) return;
        if (guidancePumper != null && guidanceSessionId >= 0) {
            guidancePumper.endStream(guidanceSessionId);
        }
        releaseGuidanceTrack();
        guidanceTrack = buildPcmTrack(sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, AudioAttributes.CONTENT_TYPE_SPEECH);
        guidancePumper = new AudioPumper(guidanceTrack, "AA-GuidanceAudio", 0, 2, guidanceAudio, false);
        if (guidanceSessionId >= 0) guidancePumper.beginStream(guidanceSessionId);
    }

    private void releaseGuidanceTrack() {
        if (guidancePumper != null) {
            guidancePumper.stop();
            guidancePumper = null;
        }
        if (guidanceTrack != null) {
            guidanceTrack.release();
            guidanceTrack = null;
        }
    }
}
