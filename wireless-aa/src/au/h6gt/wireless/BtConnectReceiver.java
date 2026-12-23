package au.h6gt.wireless;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Handles the opt-in boot and bonded Bluetooth link triggers.
 */
public final class BtConnectReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        SharedPreferences sp = context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean("manual_paused", false)) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            // Start for AA when auto-boot is on; start for the CarPlay boot
            // re-apply when the unlock key is on even if AA auto-start is off.
            if (!sp.getBoolean("auto_boot", false) && !CarPlayUnlock.isOn()) return;
        } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            if (!sp.getBoolean("auto_bt", false)) return;
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (device == null || device.getBondState() != BluetoothDevice.BOND_BONDED) return;
        } else {
            return;
        }

        Intent svc = new Intent(context, WirelessAaService.class);
        svc.setAction(WirelessAaService.ACTION_AUTO_START);
        svc.putExtra(WirelessAaService.EXTRA_START_TRIGGER, action);
        context.startForegroundService(svc);
    }
}
