package au.h6gt.wireless;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public final class LocalAdbShell {
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int ADB_VERSION = 0x01000001;
    private static final int MAX_DATA = 256 * 1024;

    public static String exec(String command, int timeoutMs) throws IOException {
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress("127.0.0.1", 5556), 2000);
            sock.setSoTimeout(timeoutMs);
            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();

            writePacket(out, A_CNXN, ADB_VERSION, MAX_DATA,
                    "host::features=cmd,shell_v2".getBytes(StandardCharsets.UTF_8));
            Packet cnxn = readPacket(in);
            if (cnxn.cmd == A_AUTH) {
                throw new IOException("Local ADB requested AUTH");
            }
            if (cnxn.cmd != A_CNXN) {
                throw new IOException("Expected CNXN, got 0x" + Integer.toHexString(cnxn.cmd));
            }

            int localId = 1;
            byte[] svc = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
            writePacket(out, A_OPEN, localId, 0, svc);

            ByteArrayOutputStream result = new ByteArrayOutputStream();
            int remoteId = 0;
            while (true) {
                Packet p = readPacket(in);
                if (p.cmd == A_OKAY) {
                    remoteId = p.arg0;
                } else if (p.cmd == A_WRTE) {
                    if (p.data != null && p.data.length > 0) {
                        result.write(p.data);
                    }
                    if (remoteId != 0) {
                        writePacket(out, A_OKAY, localId, remoteId, null);
                    }
                } else if (p.cmd == A_CLSE) {
                    if (remoteId != 0) {
                        writePacket(out, A_CLSE, localId, remoteId, null);
                    }
                    break;
                }
            }
            return new String(result.toByteArray(), StandardCharsets.UTF_8).trim();
        }
    }

    /**
     * Reads /data/misc/wifi/softap.conf via local root ADB shell (line 1 = SSID, line 2 = passphrase).
     */
    public static String[] readSoftApCredentials() {
        try {
            String out = exec("strings /data/misc/wifi/softap.conf", 3000);
            android.util.Log.i("H6GTWirelessAA", "readSoftApCredentials raw len=" + (out == null ? -1 : out.length())
                    + " head=" + (out == null ? "null" : out.replace("\n", "|").substring(0, Math.min(24, out.length()))));
            String[] lines = out.split("\n");
            if (lines.length >= 2) {
                String ssid = lines[0].trim();
                String pass = lines[1].trim();
                if (!ssid.isEmpty() && !pass.isEmpty()) {
                    return new String[] { ssid, pass };
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("H6GTWirelessAA", "readSoftApCredentials: " + t);
            return null;
        }
        android.util.Log.w("H6GTWirelessAA", "readSoftApCredentials: short output");
        return null;
    }

    private static void writePacket(OutputStream out, int cmd, int arg0, int arg1, byte[] data)
            throws IOException {
        int len = (data == null) ? 0 : data.length;
        int sum = 0;
        if (data != null) {
            for (byte b : data) sum += (b & 0xFF);
        }
        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(cmd);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(len);
        hdr.putInt(sum);
        hdr.putInt(cmd ^ 0xFFFFFFFF);
        out.write(hdr.array());
        if (len > 0) out.write(data);
        out.flush();
    }

    private static Packet readPacket(InputStream in) throws IOException {
        byte[] hdrBytes = readExact(in, 24);
        ByteBuffer hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN);
        int cmd = hdr.getInt();
        int arg0 = hdr.getInt();
        int arg1 = hdr.getInt();
        int len = hdr.getInt();
        hdr.getInt();
        hdr.getInt();
        byte[] data = (len > 0) ? readExact(in, len) : null;
        return new Packet(cmd, arg0, arg1, data);
    }

    private static byte[] readExact(InputStream in, int n) throws IOException {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r < 0) throw new EOFException("Unexpected EOF");
            off += r;
        }
        return buf;
    }

    private static final class Packet {
        final int cmd;
        final int arg0;
        final int arg1;
        final byte[] data;

        Packet(int cmd, int arg0, int arg1, byte[] data) {
            this.cmd = cmd;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }
}
