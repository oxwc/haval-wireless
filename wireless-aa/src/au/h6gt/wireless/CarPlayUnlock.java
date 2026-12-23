package au.h6gt.wireless;

import java.io.IOException;

/**
 * Wireless CarPlay unlock reproducing GWM Toolbox (Pone)'s mechanism: the
 * Settings.System key com.osgwm.toolbox.tool.SetElk plus his reconnect
 * sequence (force-stop the Aptiv projection processes, broadcast the
 * projection query, Bluetooth cycle as fallback). Everything runs through
 * the local ADB shell, so no new permissions are needed; undo is writing 0.
 */
public final class CarPlayUnlock {
    public static final String KEY = "com.osgwm.toolbox.tool.SetElk";

    private CarPlayUnlock() {}

    public static boolean isOn() {
        try {
            return "1".equals(LocalAdbShell.exec("settings get system " + KEY, 4000).trim());
        } catch (Throwable t) {
            return false;
        }
    }

    public static void set(boolean on) throws IOException {
        LocalAdbShell.exec("settings put system " + KEY + (on ? " 1" : " 0"), 4000);
    }

    /** Pone's reconnect sequence; returns a one-line result for the UI. */
    public static String reconnect() {
        StringBuilder log = new StringBuilder();
        try {
            LocalAdbShell.exec("am force-stop com.aptiv.phoneprojectionmanager", 4000);
            LocalAdbShell.exec("am force-stop com.aptiv.carplay", 4000);
            log.append("projection processes stopped; ");
            LocalAdbShell.exec("am broadcast -a aptiv.bluetooth.AptivBluetoothConnectionManager.action.QUERY_CURRENT_PROJECTION_DETAIL", 4000);
            log.append("projection query broadcast; ");
            Thread.sleep(12000);
            LocalAdbShell.exec("svc bluetooth disable", 4000);
            Thread.sleep(6000);
            LocalAdbShell.exec("svc bluetooth enable", 4000);
            log.append("Bluetooth cycled; reconnecting.");
        } catch (Throwable t) {
            log.append("failed: ").append(t.getClass().getSimpleName());
        }
        return log.toString();
    }
}
