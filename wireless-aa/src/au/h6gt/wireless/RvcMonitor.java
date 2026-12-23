package au.h6gt.wireless;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import java.lang.reflect.Method;

/**
 * Listens to AptivSourceManagerService ("RVC" and "AVM") via aptivcar_service
 * (no system permission required per IAptivCarImpl/AptivSourceManagerService audit)
 * so projection yields video focus cleanly during reverse / 360 camera.
 */
public final class RvcMonitor {
    private static final String CAR_SVC_NAME = "aptivcar_service";
    private static final String DESC_CAR = "aptiv.car.IAptivCar";
    private static final String DESC_SSM = "aptiv.car.sourcemanager.IAptivSourceManager";
    private static final String DESC_LISTENER = "aptiv.car.sourcemanager.ISourceChangedListener";

    private static final int TX_GET_APTIV_CAR_SERVICE = 2;
    private static final int TX_REGISTER_LISTENER = 5;
    private static final int TX_UNREGISTER_LISTENER = 6;

    public interface Callback {
        void onReverseCameraChanged(boolean active);
        void onLog(String msg);
    }

    private final Callback callback;
    private IBinder ssmBinder;
    private boolean rvcActive;
    private boolean avmActive;

    private final Binder listenerBinder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == 1) {
                data.enforceInterface(DESC_LISTENER);
                if (data.readInt() != 0) {
                    String type = data.readString();
                    String status = data.readString();
                    data.readString(); // mFront
                    boolean enabled = "enabled".equals(status);
                    if ("RVC".equals(type)) rvcActive = enabled;
                    else if ("AVM".equals(type)) avmActive = enabled;
                    callback.onReverseCameraChanged(rvcActive || avmActive);
                }
                return true;
            }
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESC_LISTENER);
                return true;
            }
            try { return super.onTransact(code, data, reply, flags); } catch (Throwable t) { return false; }
        }
    };

    public RvcMonitor(Callback callback) {
        this.callback = callback;
    }

    public void start() {
        if (ssmBinder != null) return;
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method getSvc = sm.getMethod("getService", String.class);
            IBinder car = (IBinder) getSvc.invoke(null, CAR_SVC_NAME);
            if (car == null) {
                callback.onLog("RvcMonitor: aptivcar_service unavailable");
                return;
            }
            Parcel d = Parcel.obtain();
            Parcel r = Parcel.obtain();
            try {
                d.writeInterfaceToken(DESC_CAR);
                d.writeString("source_manager_service");
                car.transact(TX_GET_APTIV_CAR_SERVICE, d, r, 0);
                r.readException();
                ssmBinder = r.readStrongBinder();
            } finally {
                d.recycle();
                r.recycle();
            }
            if (ssmBinder != null) {
                reg("RVC", true);
                reg("AVM", true);
                callback.onLog("RvcMonitor: listening for RVC/AVM");
            }
        } catch (Throwable t) {
            callback.onLog("RvcMonitor err: " + t.getMessage());
        }
    }

    public void stop() {
        if (ssmBinder == null) return;
        try {
            reg("RVC", false);
            reg("AVM", false);
        } catch (Throwable ignored) {}
        ssmBinder = null;
        rvcActive = false;
        avmActive = false;
    }

    private void reg(String sourceType, boolean register) throws Exception {
        Parcel d = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC_SSM);
            d.writeString(sourceType);
            d.writeStrongBinder(listenerBinder);
            ssmBinder.transact(register ? TX_REGISTER_LISTENER : TX_UNREGISTER_LISTENER, d, r, 0);
            r.readException();
        } finally {
            d.recycle();
            r.recycle();
        }
    }
}
