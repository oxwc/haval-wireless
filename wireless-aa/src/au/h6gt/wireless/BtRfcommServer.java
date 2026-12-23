package au.h6gt.wireless;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Listens on Android Auto Wireless BT RFCOMM UUID 4de17a00-52cb-11e6-bdf4-0800200c9a66
 * and exchanges the length-prefixed protobuf Wi-Fi handoff frames with the phone.
 */
public final class BtRfcommServer {
    public static final UUID AA_WIRELESS_UUID =
            UUID.fromString("4de17a00-52cb-11e6-bdf4-0800200c9a66");

    private static final int MSG_WIFI_START_REQUEST = 1;
    private static final int MSG_WIFI_INFO_REQUEST = 2;
    private static final int MSG_WIFI_INFO_RESPONSE = 3;
    private static final int MSG_WIFI_CONNECT_STATUS = 6;
    private static final int MSG_WIFI_START_RESPONSE = 7;

    public interface Callback {
        void onLog(String msg);
        void onListening();
        void onListenFailed();
        void onPhoneReady();
    }

    private final int tcpPort;
    private final String ssid;
    private final String passphrase;
    private final Callback callback;
    private final CountDownLatch endpointReady = new CountDownLatch(1);
    private String ipAddress;
    private String bssid;

    private volatile boolean running;
    private volatile String lastPhoneMac;
    private BluetoothServerSocket serverSocket;
    private BluetoothSocket clientSocket;
    private Thread acceptThread;
    private static final long HANDSHAKE_MS = 45_000L;
    private Timer handshakeTimer;
    private boolean projecting;

    public synchronized void setProjecting(boolean active) {
        projecting = active;
        if (active) cancelDeadline();
    }

    private synchronized void cancelDeadline() {
        if (handshakeTimer != null) handshakeTimer.cancel();
        handshakeTimer = null;
    }

    // Only the pending socket can expire. Never time out idle accept or a live session.
    private synchronized void armDeadline(BluetoothSocket client) {
        if (!running || projecting) return;
        Timer timer = new Timer("AA-BT-Handshake", true);
        handshakeTimer = timer;
        timer.schedule(new TimerTask() {
            @Override public void run() {
                synchronized (BtRfcommServer.this) {
                    if (!running || projecting || clientSocket != client || handshakeTimer != timer) return;
                    cancelDeadline();
                    try { client.close(); } catch (IOException ignored) {}
                }
                callback.onLog("RFCOMM initial handshake timed out");
            }
        }, HANDSHAKE_MS);
    }

    public BtRfcommServer(int tcpPort, String ssid, String passphrase, Callback callback) {
        this.tcpPort = tcpPort;
        this.ssid = ssid;
        this.passphrase = passphrase;
        this.callback = callback;
    }

    public void setEndpoint(String ipAddress, String bssid) {
        this.ipAddress = ipAddress;
        this.bssid = bssid;
        endpointReady.countDown();
    }

    public void start() {
        if (running) return;
        running = true;
        acceptThread = new Thread(this::runAcceptLoop, "AA-BT-RFCOMM");
        acceptThread.start();
    }

    public synchronized void stop() {
        running = false;
        cancelDeadline();
        if (clientSocket != null) {
            try { clientSocket.close(); } catch (IOException ignored) {}
            clientSocket = null;
        }
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (IOException ignored) {}
            serverSocket = null;
        }
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
    }

    public String getLastPhoneMac() {
        return lastPhoneMac;
    }

    private void runAcceptLoop() {
        try (BluetoothServerSocket socket = openListener()) {
            synchronized (this) {
                if (!running) return;
                serverSocket = socket;
            }
            callback.onListening();
            while (running) {
                try (BluetoothSocket client = socket.accept()) {
                    synchronized (this) {
                        if (!running) return;
                        clientSocket = client;
                    }
                    if (client.getRemoteDevice() != null) {
                        lastPhoneMac = client.getRemoteDevice().getAddress();
                    }
                    callback.onLog("RFCOMM client connected");
                    try {
                        if (endpointReady.await(45, TimeUnit.SECONDS) && running) {
                            armDeadline(client);
                            handleClient(client);
                        } else if (running) {
                            callback.onLog("RFCOMM endpoint wait expired");
                        }
                    } catch (IOException e) {
                        if (running) callback.onLog("RFCOMM client disconnected");
                    } finally {
                        synchronized (this) {
                            cancelDeadline();
                            clientSocket = null;
                        }
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | SecurityException e) {
            if (running) {
                callback.onLog("RFCOMM unavailable: " + e.getMessage());
                callback.onListenFailed();
            }
        }
    }

    private BluetoothServerSocket openListener() throws IOException {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            throw new IOException("Bluetooth adapter unavailable");
        }
        return adapter.listenUsingRfcommWithServiceRecord("AndroidAuto", AA_WIRELESS_UUID);
    }

    private void handleClient(BluetoothSocket sock) throws IOException {
        DataInputStream in = new DataInputStream(sock.getInputStream());
        OutputStream out = sock.getOutputStream();

        long started = System.nanoTime();
        byte[] startReq = encodeWifiStartRequest(ipAddress, tcpPort);
        sendFrame(out, MSG_WIFI_START_REQUEST, startReq);
        callback.onLog("Sent WifiStartRequest");

        while (running) {
            int len = in.readUnsignedShort();
            int msgId = in.readUnsignedShort();
            byte[] payload = new byte[len];
            in.readFully(payload);
            if (msgId == MSG_WIFI_INFO_REQUEST || msgId == MSG_WIFI_START_RESPONSE
                    || msgId == MSG_WIFI_CONNECT_STATUS) {
                cancelDeadline();
            }

            callback.onLog("RFCOMM rx msgId=" + msgId + " elapsedMs=" + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
            if (msgId == MSG_WIFI_INFO_REQUEST) {
                byte[] infoResp = encodeWifiInfoResponse(ssid, passphrase, bssid);
                sendFrame(out, MSG_WIFI_INFO_RESPONSE, infoResp);
                callback.onLog("Sent WifiInfoResponse");
                callback.onPhoneReady();
            } else if (msgId == MSG_WIFI_START_RESPONSE) {
                callback.onPhoneReady();
            } else if (msgId == MSG_WIFI_CONNECT_STATUS) {
                callback.onLog("Phone sent WifiConnectStatus");
            }
        }
    }

    private static void sendFrame(OutputStream out, int msgId, byte[] payload) throws IOException {
        int len = payload.length;
        byte[] hdr = new byte[] {
            (byte) ((len >> 8) & 0xff), (byte) (len & 0xff),
            (byte) ((msgId >> 8) & 0xff), (byte) (msgId & 0xff)
        };
        out.write(hdr);
        out.write(payload);
        out.flush();
    }

    // Protobuf: 1: string ip_address, 2: int32 port
    private static byte[] encodeWifiStartRequest(String ip, int port) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writeStringField(bos, 1, ip);
        writeVarintField(bos, 2, port);
        return bos.toByteArray();
    }

    // Protobuf: 1: ssid, 2: key, 3: bssid, 4: security_mode (8=WPA2_PERSONAL), 5: access_point_type (1=DYNAMIC)
    private static byte[] encodeWifiInfoResponse(String ssid, String key, String bssid) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        writeStringField(bos, 1, ssid);
        writeStringField(bos, 2, key);
        writeStringField(bos, 3, bssid != null ? bssid.toUpperCase() : null);
        writeVarintField(bos, 4, 8);
        writeVarintField(bos, 5, 1);
        return bos.toByteArray();
    }

    private static void writeStringField(ByteArrayOutputStream bos, int fieldNum, String val) throws IOException {
        if (val == null) return;
        byte[] bytes = val.getBytes(StandardCharsets.UTF_8);
        writeVarint(bos, (fieldNum << 3) | 2);
        writeVarint(bos, bytes.length);
        bos.write(bytes);
    }

    private static void writeVarintField(ByteArrayOutputStream bos, int fieldNum, int val) {
        writeVarint(bos, (fieldNum << 3));
        writeVarint(bos, val);
    }

    private static void writeVarint(ByteArrayOutputStream bos, int v) {
        long u = v & 0xffffffffL;
        while ((u & ~0x7fL) != 0) {
            bos.write((int) ((u & 0x7f) | 0x80));
            u >>>= 7;
        }
        bos.write((int) u);
    }
}
