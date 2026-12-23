package au.h6gt.wireless;

import android.content.Context;
import android.util.Log;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bridges Android Auto NavigationStatus & MediaPlaybackStatus to the digital instrument cluster
 * via aptiv.core's AptivMultiDisplayManager (verified zero permission checks in AptivMultiDisplay.apk).
 */
public final class ClusterBridge {
    private static final String TAG = "H6GTWirelessAA";
    private static final int SOURCE_ANDROID_AUTO = 0x14;
    private static final int MSG_CURRENT_SOURCE = 0x01;
    private static final int MSG_MEDIA_DEVICE_STATUS = 0x10;
    private static final int MSG_MEDIA_PLAY_STATUS = 0x11;
    private static final int MSG_MEDIA_TRACK_INFO = 0x12;
    private static final int MSG_MEDIA_PLAY_TIME = 0x13;
    private static final int MSG_NAVI_STATUS = 0x40;
    private static final int MSG_NAVI_TBT = 0x41;
    private static final int MSG_FILE_TRANSFER_REQ = 0x71;
    private static final String QNX_FTP_HOST = "192.168.10.1";
    private static final int QNX_FTP_PORT = 21;
    private static final String QNX_FTP_USER = "qnxuser";
    private static final String QNX_FTP_DIR = "/persistence/media/";

    public interface Logger {
        void onLog(String msg);
    }

    private final Context ctx;
    private final Logger logger;
    private final ExecutorService artExecutor = Executors.newSingleThreadExecutor();
    private Object mdInterface;
    private Object mdManager;
    private Method notifyValueMethod;
    private boolean aaSourceActive;
    private Boolean lastSentActive;

    public ClusterBridge(Context ctx, Logger logger) {
        this.ctx = ctx.getApplicationContext();
        this.logger = logger;
    }

    public void connect() {
        if (mdInterface != null) return;
        try {
            Class<?> ifaceCls = Class.forName("aptiv.multidisplay.MultiDisplayInterface");
            Class<?> cbCls = Class.forName("aptiv.multidisplay.MultiDisplayInterface$ConnectionCallback");
            Object cb = Proxy.newProxyInstance(ifaceCls.getClassLoader(), new Class<?>[] { cbCls },
                    (proxy, method, args) -> {
                        if ("onServiceConnected".equals(method.getName())) {
                            try {
                                mdManager = ifaceCls.getMethod("getManager").invoke(mdInterface);
                                if (mdManager != null) {
                                    notifyValueMethod = mdManager.getClass().getMethod("notifyValue", int.class, Object.class);
                                    logger.onLog("ClusterBridge: MultiDisplay connected");
                                    if (aaSourceActive) {
                                        setAaSourceActive(true);
                                    }
                                }
                            } catch (Throwable t) {
                                logger.onLog("ClusterBridge init err: " + t.getMessage());
                            }
                        } else if ("onServiceDisconnected".equals(method.getName())) {
                            mdManager = null;
                            notifyValueMethod = null;
                            lastSentActive = null;
                        }
                        return null;
                    });
            mdInterface = ifaceCls.getConstructor(Context.class, cbCls).newInstance(ctx, cb);
            ifaceCls.getMethod("connect").invoke(mdInterface);
        } catch (Throwable t) {
            logger.onLog("ClusterBridge unavailable: " + t.getMessage());
        }
    }

    public void disconnect() {
        if (mdInterface != null) {
            try { mdInterface.getClass().getMethod("disconnect").invoke(mdInterface); } catch (Throwable ignored) {}
            mdInterface = null;
        }
        mdManager = null;
        notifyValueMethod = null;
        lastSentActive = null;
    }

    public void setAaSourceActive(boolean active) {
        aaSourceActive = active;
        if (mdManager == null || notifyValueMethod == null) {
            Log.i(TAG, "ClusterBridge.setAaSourceActive(" + active + ") deferred: not connected");
            return;
        }
        if (lastSentActive != null && lastSentActive.booleanValue() == active) {
            return;
        }
        try {
            Class<?> devCls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$MediaDeviceStatus");
            Object devObj = devCls.getConstructor().newInstance();
            devCls.getMethod("setSourceType", int.class).invoke(devObj, SOURCE_ANDROID_AUTO);
            devCls.getMethod("setDeviceStatus", int.class).invoke(devObj, active ? 1 : 0);
            notifyValueMethod.invoke(mdManager, MSG_MEDIA_DEVICE_STATUS, devObj);

            Class<?> srcCls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$InfotainmentCurrentSource");
            Object srcObj = srcCls.getConstructor().newInstance();
            srcCls.getMethod("setCurrentSource", int.class).invoke(srcObj, SOURCE_ANDROID_AUTO);
            srcCls.getMethod("setSourceAction", int.class).invoke(srcObj, active ? 1 : 0);
            notifyValueMethod.invoke(mdManager, MSG_CURRENT_SOURCE, srcObj);
            lastSentActive = active;
            Log.i(TAG, "ClusterBridge sent AA source active=" + active + " (src=0x14)");
        } catch (Throwable t) {
            Log.w(TAG, "ClusterBridge.setAaSourceActive err: " + t);
            logger.onLog("Cluster src err: " + t.getMessage());
        }
    }

    public void updateNaviStatus(boolean active) {
        if (mdManager == null || notifyValueMethod == null) {
            Log.w(TAG, "ClusterBridge.updateNaviStatus skipped: not connected");
            return;
        }
        try {
            Class<?> cls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$NaviCurrentNaviStatus");
            Class<?> enumCls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$NaviAppTypeEnum");
            Object aaEnum = Enum.valueOf((Class<Enum>) enumCls, "APP_ANDROIDAUTO");
            Object obj = cls.getConstructor().newInstance();
            cls.getMethod("setNaviApp", enumCls).invoke(obj, aaEnum);
            cls.getMethod("setNaviStatus", int.class).invoke(obj, active ? 1 : 0);
            notifyValueMethod.invoke(mdManager, MSG_NAVI_STATUS, obj);
            Log.i(TAG, "ClusterBridge sent NaviStatus active=" + active);
        } catch (Throwable t) {
            Log.w(TAG, "ClusterBridge.updateNaviStatus err: " + t);
            logger.onLog("Cluster naviStatus err: " + t.getMessage());
        }
    }

    public void updateTurnByTurn(String roadName, int arrowIcon, int distance) {
        if (mdManager == null || notifyValueMethod == null) {
            Log.w(TAG, "ClusterBridge.updateTurnByTurn skipped: not connected");
            return;
        }
        try {
            Class<?> cls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$NaviTurnByTurnInformation");
            Object obj = cls.getConstructor().newInstance();
            cls.getMethod("setNaviApp", int.class).invoke(obj, 3);
            cls.getMethod("setNextRoadName", String.class).invoke(obj, roadName != null ? roadName : "");
            cls.getMethod("setNextArrowIcon", int.class).invoke(obj, arrowIcon);
            cls.getMethod("setDistanceToNextArrowNumber", int.class).invoke(obj, distance);
            notifyValueMethod.invoke(mdManager, MSG_NAVI_TBT, obj);
            Log.i(TAG, "ClusterBridge sent TBT road=" + roadName + " icon=" + arrowIcon + " dist=" + distance);
        } catch (Throwable t) {
            Log.w(TAG, "ClusterBridge.updateTurnByTurn err: " + t);
            logger.onLog("Cluster TBT err: " + t.getMessage());
        }
    }

    public void updateMediaPlayStatus(int playStatus) {
        if (mdManager == null || notifyValueMethod == null) {
            Log.w(TAG, "ClusterBridge.updateMediaPlayStatus skipped: not connected");
            return;
        }
        try {
            Class<?> cls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$MediaPlayStatus");
            Object obj = cls.getConstructor().newInstance();
            cls.getMethod("setSourceType", int.class).invoke(obj, SOURCE_ANDROID_AUTO);
            cls.getMethod("setPlayStatus", int.class).invoke(obj, playStatus);
            notifyValueMethod.invoke(mdManager, MSG_MEDIA_PLAY_STATUS, obj);
            Log.i(TAG, "ClusterBridge sent MediaPlayStatus status=" + playStatus);
        } catch (Throwable t) {
            Log.w(TAG, "ClusterBridge.updateMediaPlayStatus err: " + t);
            logger.onLog("Cluster playStatus err: " + t.getMessage());
        }
    }

    public void updateMediaPlayTime(int playSec, int totalSec) {
        if (mdManager == null || notifyValueMethod == null) {
            return;
        }
        try {
            Class<?> cls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$MediaPlayTime");
            Object obj = cls.getConstructor().newInstance();
            cls.getMethod("setSourceType", int.class).invoke(obj, SOURCE_ANDROID_AUTO);
            cls.getMethod("setPlayTime", int.class).invoke(obj, Math.max(0, playSec));
            cls.getMethod("setTotalTime", int.class).invoke(obj, Math.max(0, totalSec));
            notifyValueMethod.invoke(mdManager, MSG_MEDIA_PLAY_TIME, obj);
        } catch (Throwable t) {
            Log.w(TAG, "ClusterBridge.updateMediaPlayTime err: " + t);
        }
    }

    public void updateMediaTrack(String title, String artist, String album, byte[] art) {
        if (mdManager == null || notifyValueMethod == null) {
            Log.w(TAG, "ClusterBridge.updateMediaTrack skipped: not connected");
            return;
        }
        final Object mgr = mdManager;
        final Method notify = notifyValueMethod;
        final byte[] artCopy = (art != null && art.length > 0) ? art.clone() : null;
        artExecutor.execute(() -> sendMediaTrackInternal(mgr, notify, title, artist, album, artCopy));
    }

    private void sendMediaTrackInternal(Object mgr, Method notify, String title, String artist,
                                        String album, byte[] art) {
        try {
            boolean hasArt = art != null && art.length > 0;
            int candidateId = hasArt ? art.length : Integer.MIN_VALUE;

            // Publish the track text FIRST so the cluster widget updates without
            // waiting for the album-art FTP upload (the old order blocked
            // MediaTrackInfo behind uploadArtToQnxFtp for ~200-300 ms per
            // track change; measured 2026-12-11 skip capture). The cluster's
            // SaveMusicMetaData starts a 500 ms art-wait timer for an uncached
            // albumFileID and applies the path when the art lands, so text and
            // art can arrive out of order safely.
            Class<?> cls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$MediaTrackInfo");
            Object obj = cls.getConstructor().newInstance();
            cls.getMethod("setSourceType", int.class).invoke(obj, SOURCE_ANDROID_AUTO);
            cls.getMethod("setSongName", String.class).invoke(obj, title != null ? title : "");
            cls.getMethod("setArtistName", String.class).invoke(obj, artist != null ? artist : "");
            cls.getMethod("setAlbumName", String.class).invoke(obj, album != null ? album : "");
            cls.getMethod("setAlbumFileID", int.class).invoke(obj, candidateId);
            notify.invoke(mgr, MSG_MEDIA_TRACK_INFO, obj);
            Log.i(TAG, "ClusterBridge sent MediaTrack title=" + title + " artist=" + artist
                    + " albumFileID=" + candidateId + " artBytes=" + (art != null ? art.length : 0));

            if (hasArt) {
                String fileName = "s20_f" + candidateId;
                if (uploadArtToQnxFtp(fileName, art)) {
                    Class<?> reqCls = Class.forName("aptiv.multidisplay.MultiDisplayDataType$FileTransferRequest");
                    Object req = reqCls.getConstructor().newInstance();
                    reqCls.getMethod("setSourceType", int.class).invoke(req, SOURCE_ANDROID_AUTO);
                    reqCls.getMethod("setFileID", int.class).invoke(req, candidateId);
                    reqCls.getMethod("setFileSize", int.class).invoke(req, art.length);
                    reqCls.getMethod("setTransferState", int.class).invoke(req, 3);
                    reqCls.getMethod("setFileName", String.class).invoke(req, fileName);
                    notify.invoke(mgr, MSG_FILE_TRANSFER_REQ, req);
                } else {
                    // Art never landed: retract the pending albumFileID so the
                    // cluster does not keep a stale art-wait for this track
                    // (same end-state as the old code's FTP-failure path).
                    Object obj2 = cls.getConstructor().newInstance();
                    cls.getMethod("setSourceType", int.class).invoke(obj2, SOURCE_ANDROID_AUTO);
                    cls.getMethod("setSongName", String.class).invoke(obj2, title != null ? title : "");
                    cls.getMethod("setArtistName", String.class).invoke(obj2, artist != null ? artist : "");
                    cls.getMethod("setAlbumName", String.class).invoke(obj2, album != null ? album : "");
                    cls.getMethod("setAlbumFileID", int.class).invoke(obj2, Integer.MIN_VALUE);
                    notify.invoke(mgr, MSG_MEDIA_TRACK_INFO, obj2);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "ClusterBridge.updateMediaTrack err: " + t);
            logger.onLog("Cluster mediaTrack err: " + t.getMessage());
        }
    }

    private static boolean uploadArtToQnxFtp(String remoteName, byte[] data) {
        try (Socket ctrl = new Socket()) {
            ctrl.connect(new InetSocketAddress(QNX_FTP_HOST, QNX_FTP_PORT), 2000);
            ctrl.setSoTimeout(3000);
            BufferedReader in = new BufferedReader(new InputStreamReader(ctrl.getInputStream(), StandardCharsets.US_ASCII));
            OutputStream out = ctrl.getOutputStream();

            if (!expectFtpCode(in, 220)) return false;
            sendFtpCmd(out, "USER " + QNX_FTP_USER);
            if (!expectFtpCode(in, 331)) return false;
            sendFtpCmd(out, "PASS " + QNX_FTP_USER);
            if (!expectFtpCode(in, 230)) return false;
            sendFtpCmd(out, "TYPE I");
            if (!expectFtpCode(in, 200)) return false;
            sendFtpCmd(out, "CWD " + QNX_FTP_DIR);
            if (!expectFtpCode(in, 250)) return false;

            try (ServerSocket dataServer = new ServerSocket(0, 1, ctrl.getLocalAddress())) {
                dataServer.setSoTimeout(3000);
                byte[] addr = ctrl.getLocalAddress().getAddress();
                int localPort = dataServer.getLocalPort();
                sendFtpCmd(out, String.format(Locale.US, "PORT %d,%d,%d,%d,%d,%d",
                        addr[0] & 0xFF, addr[1] & 0xFF, addr[2] & 0xFF, addr[3] & 0xFF,
                        (localPort >> 8) & 0xFF, localPort & 0xFF));
                if (!expectFtpCode(in, 200)) return false;

                sendFtpCmd(out, "STOR " + remoteName);
                String storResp = readFtpReply(in);
                if (storResp == null || (!storResp.startsWith("150") && !storResp.startsWith("125"))) {
                    Log.w(TAG, "QNX FTP STOR rejected: " + storResp);
                    return false;
                }
                try (Socket dataSock = dataServer.accept()) {
                    dataSock.setSoTimeout(3000);
                    OutputStream dataOut = dataSock.getOutputStream();
                    dataOut.write(data);
                    dataOut.flush();
                }
            }
            boolean ok = expectFtpCode(in, 226);
            try { sendFtpCmd(out, "QUIT"); } catch (Throwable ignored) {}
            if (ok) {
                Log.i(TAG, "QNX FTP uploaded " + remoteName + " (" + data.length + " bytes)");
            }
            return ok;
        } catch (Throwable t) {
            Log.w(TAG, "QNX FTP upload err: " + t.getMessage());
            return false;
        }
    }

    private static void sendFtpCmd(OutputStream out, String cmd) throws IOException {
        out.write((cmd + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    private static boolean expectFtpCode(BufferedReader in, int expected) throws IOException {
        String line = readFtpReply(in);
        if (line != null && line.startsWith(String.valueOf(expected))) return true;
        Log.w(TAG, "QNX FTP expected " + expected + ", got: " + line);
        return false;
    }

    private static String readFtpReply(BufferedReader in) throws IOException {
        String line = in.readLine();
        if (line == null) return null;
        if (line.length() >= 4 && line.charAt(3) == '-') {
            String prefix = line.substring(0, 3) + " ";
            while (true) {
                String next = in.readLine();
                if (next == null) return line;
                line = next;
                if (next.startsWith(prefix)) break;
            }
        }
        return line;
    }

    private static int parsePasvPort(String line) {
        int l = line.indexOf('(');
        int r = line.indexOf(')', l + 1);
        if (l < 0 || r < 0) return -1;
        String[] parts = line.substring(l + 1, r).split(",");
        if (parts.length < 6) return -1;
        try {
            int p1 = Integer.parseInt(parts[4].trim());
            int p2 = Integer.parseInt(parts[5].trim());
            return (p1 << 8) | p2;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
