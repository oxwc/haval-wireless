package au.h6gt.wireless;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Binds to AptivWifiService's exported WifiServiceManager (no permission guard)
 * using exact IAptivWIfiConnectionManager transaction IDs from AptivWifiService.apk.
 */
public final class AptivWifiBridge {
    private static final String ACTION = "com.aptiv.wifi.wifimanager.AptivWifiManager";
    private static final String PKG = "com.aptiv.wifi";
    private static final String DESCRIPTOR = "com.aptiv.wifi.wifimanager.IAptivWIfiConnectionManager";

    private static final int TX_TURN_ON_HOTSPOT = 0x08;
    private static final int TX_TURN_OFF_HOTSPOT = 0x09;
    private static final int TX_GET_HOTSPOT_MAC = 0x0a;
    private static final int TX_GET_AP_IP_AIDL = 0x13;
    private static final int TX_GET_UPDATED_AP_STATE = 0x17;

    public interface Listener {
        void onLog(String msg);
        void onBound(boolean bound);
    }

    private final Context ctx;
    private final Listener listener;
    private volatile IBinder remote;
    private boolean bound;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            remote = service;
            listener.onLog("Bound to AptivWifiManager");
            listener.onBound(true);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            listener.onLog("AptivWifiManager disconnected");
            listener.onBound(false);
        }
    };

    public AptivWifiBridge(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    public void bind() {
        if (bound) return;
        Intent i = new Intent(ACTION);
        i.setPackage(PKG);
        bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
        listener.onLog("bindService(AptivWifiManager) -> " + bound);
    }

    public void unbind() {
        if (!bound) return;
        try {
            ctx.unbindService(conn);
        } catch (Throwable ignored) {}
        bound = false;
        remote = null;
    }

    public boolean isConnected() {
        return remote != null;
    }

    public boolean turnOnHotspot() {
        return transactBool(TX_TURN_ON_HOTSPOT);
    }

    public boolean turnOffHotspot() {
        return transactBool(TX_TURN_OFF_HOTSPOT);
    }

    public int getApState() {
        IBinder service = remote;
        if (service == null) return -1;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            service.transact(TX_GET_UPDATED_AP_STATE, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } catch (RemoteException e) {
            listener.onLog("getApState err: " + e.getMessage());
            return -1;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public String getHotspotMac() {
        IBinder service = remote;
        if (service == null) return null;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            service.transact(TX_GET_HOTSPOT_MAC, data, reply, 0);
            reply.readException();
            return reply.readString();
        } catch (RemoteException e) {
            listener.onLog("getHotspotMac err: " + e.getMessage());
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public String getApIpv4() {
        IBinder service = remote;
        if (service == null) return null;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(1); // ipv4 = true
            service.transact(TX_GET_AP_IP_AIDL, data, reply, 0);
            reply.readException();
            return reply.readString();
        } catch (RemoteException e) {
            listener.onLog("getApIpv4 err: " + e.getMessage());
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private boolean transactBool(int code) {
        IBinder service = remote;
        if (service == null) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            service.transact(code, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } catch (RemoteException e) {
            listener.onLog("transact(" + code + ") err: " + e.getMessage());
            return false;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}
