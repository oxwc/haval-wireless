package com.google.android.projection.protocol;

import android.os.Handler;
import com.google.android.projection.proto.Protos;

public class GalReceiver {
    public static final int AUDIO_FOCUS_STATE_GAIN = 1;
    public static final int AUDIO_FOCUS_STATE_GAIN_TRANSIENT = 2;
    public static final int AUDIO_FOCUS_STATE_LOSS = 3;
    public static final int AUDIO_FOCUS_STATE_LOSS_TRANSIENT_CAN_DUCK = 4;
    public static final int AUDIO_FOCUS_STATE_LOSS_TRANSIENT = 5;
    public static final int AUDIO_FOCUS_STATE_GAIN_TRANSIENT_GUIDANCE_ONLY = 7;
    // Not a compile-time constant, so the value is read from the stock class at runtime.
    public static int NAVIGATION_FOCUS_STATE_PROJECTED;

    public interface AppMessageListener {
        void onBatteryStatusNotification(int batteryLevel, int timeRemainingSeconds, boolean criticalBattery);
        void onDisconnected(Transport.StopReason reason);
        void onNavigationFocusRequest(int focusType);
        void onPoorWirelessNetworkConnectivity();
        void onUnrecoverableError(Protos.MessageStatus status);
        void onVoiceSessionNotification(int status);
    }
    public interface AudioFocusListener { void onAudioFocusRequest(int request); }
    public interface ProjectedModeIconReceiver { void setProjectedModeIcon(byte[] icon, String name); }
    public interface ByeByeHandler {
        void onByeByeRequest(int reason);
        void onByeByeResponse();
    }
    public static class CarInfo {
        public CarInfo(String manufacturer, String model, String modelYear, String vehicleId,
                       int driverPosition, String headUnitMake, String headUnitModel,
                       String swBuild, String swVersion, boolean canPlayNativeMediaDuringVr,
                       int sessionConfig, String displayName) {}
    }

    public GalReceiver(AppMessageListener app, AudioFocusListener af, ProjectedModeIconReceiver icon,
                       ByeByeHandler byebye, Handler handler, CarInfo carInfo,
                       String rootCert, String clientCert, String privateKey) {}
    public boolean registerCarService(int id, CarServiceProvider provider) { return false; }
    public void start(Transport transport) {}
    public void stop(Transport.StopReason reason) {}
    public void setAudioFocus(int state, boolean unsolicited) {}
    public void sendNavigationFocusState(int state) {}
    public void destroy() {}
}
