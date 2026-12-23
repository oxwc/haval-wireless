# Architecture: Wireless Android Auto & CarPlay on the Haval H6GT (AU)

Technical overview of the Australian-spec GWM Haval H6GT head unit (`B03G_R` / `gwmv3`, firmware `S018A02XKN17011`, Android 9) and how `au.h6gt.wireless` enables dongle-free wireless Android Auto and wireless CarPlay in user space.

## 1. Hardware and radio baseline

- **Wi-Fi / BT chip:** Broadcom `89459` (`android.hardware.wifi@1.0-service.89459`, `android.hardware.bluetooth@1.0-service.gwmv3`).
- **Single-radio constraint:** Client Wi-Fi (`STA`) and hotspot (`AP`) are mutually exclusive in normal operation. When `turnOnHotspot()` brings up SoftAP, `STA` disconnects; background client-Wi-Fi scanning is the main cause of wireless stutters.
- **Wi-Fi Direct disabled:** `wpa_supplicant.conf` sets `p2p_disabled=1`.
- **SoftAP defaults:** `WifiService` configures SoftAP on **5 GHz channel 149** (`apBand = 1`, or 2.4 GHz channel 6 as fallback). The SSID comes from `AptivConfigurationManager.getDeviceName()` and the default password comes from `NativePassword.GenSystemPassword(12)`.

## 2. Why stock wireless Android Auto does not start

The AU firmware already includes Google's wireless Android Auto receiver inside the stock `AndroidAuto.apk` (`com.citos.androidauto`), including `libautoreceiver_jni.so` and the GAL classes. It stays dormant because:

- There is no `def_config_android_auto_wireless_enable` setting enabled in the firmware.
- `PhoneProjectionService` (`com.aptiv.phoneprojectionmanager`) and `AndroidAuto.apk`'s `ConnectionManager` only start USB host/accessory modes.
- `GalReceiverManager` passes `null` for `CarWifi` and a placeholder BSSID (`00:11:22:aa:bb:cc`) into `GalIntegration.init(...)`.

## 3. Stock projection parameters

- **Video:** `1920x720` at **60 fps** (`FPS = 0x3c`), H.264 hardware decode onto a `SurfaceView`.
- **Audio:** Media sink at 48 kHz stereo; guidance sink at 16 kHz mono; microphone source at 16 kHz mono.
- **Bluetooth RFCOMM UUID:** `4de17a00-52cb-11e6-bdf4-0800200c9a66` (standard wireless Android Auto handoff).
- **TCP/TLS transport:** Port `5277` over the head unit's `wlan1` SoftAP interface using TLSv1.2 and the stock projection certificates.

## 4. How `au.h6gt.wireless` works

The APK lives entirely under `/data` and reuses Google's GAL `classes.dex` and `libautoreceiver_jni.so` extracted from the stock `AndroidAuto.apk` (no `/system`, `/vendor`, or dm-verity modifications):

1. **Hotspot (`AptivWifiBridge`):** Binds to `AptivWifiService` and calls `turnOnHotspot()` to bring up the 5 GHz SoftAP (`wlan1`).
2. **Credentials (`LocalAdbShell`):** Reads the SoftAP SSID and passphrase automatically over local TCP ADB (`127.0.0.1:5556`) via `dumpsys wifi`, or accepts manual entry.
3. **Bluetooth handoff (`BtRfcommServer`):** Listens on `4de17a00-52cb-11e6-bdf4-0800200c9a66` and exchanges `WifiStartRequest` (IP + port `5277`), `WifiInfoRequest`, and `WifiInfoResponse` (SSID, key, BSSID, `WPA2_PERSONAL`, `DYNAMIC`).
4. **Projection (`GalProjectionHost`):** Runs the TCP/TLS listener on port `5277`, `GalReceiver`, `VideoSink` (`1920x720@60`), `AudioSink`, `AudioSource`, and `InputSource` (touch and key events).
5. **Lifecycle and recovery (`WirelessAaService`):** Handles boot and Bluetooth auto-start, passive re-watch on drop, and a forced AP cycle when phone-side radio states prevent a normal reconnect.
6. **Camera yield (`RvcMonitor`):** Watches `aptivcar_service` state and yields/restores video focus around the factory reverse and 360 camera overlay.
7. **Cluster bridge (`ClusterBridge`):** Forwards media and turn-by-turn navigation metadata to the instrument cluster.
8. **Voice button and stock UI events (`VoiceKeyMonitor`, `VrDialogAccessibilityService`):** Uses `READ_LOGS` to catch steering-wheel Voice events and gates `com.android.systemui/com.gwmv3.systemui.VrReceiver` while an AA session is live so the stock popup does not flash.

## 5. Wireless CarPlay path

The AU firmware also ships wireless CarPlay support behind a disabled configuration gate:

- **Transport:** Bluetooth discovery and handshake via the iAP2 HAL daemon (`onRequestiAPWiFiStart`, `sendWiFiCredentials`), then iAP2 over Wi-Fi (`iAP2CPWiFiIntf`, mode `0x10`) over the same `wlan1` SoftAP. MFi authentication runs over I2C (`checkAuthenticationChip`). Wired CarPlay uses iAP2 over USB (`4/0x44`).
- **Config gate:** `Settings.System` has `def_config_carplay_wireless_enable=0` and `def_config_carplay_wireless_default=0` on `S018A02XKN17011`.
- **Unlock mechanism:** **Settings -> Wireless CarPlay** reuses the community unlock method from **GWM Toolbox** (by **pone**). It writes `settings put system com.osgwm.toolbox.tool.SetElk 1` through local TCP ADB (`127.0.0.1:5556`) and re-applies it at boot while enabled.
- **Reconnect:** Force-stops `com.aptiv.phoneprojectionmanager` and `com.aptiv.carplay`, broadcasts `aptiv.bluetooth.AptivBluetoothConnectionManager.action.QUERY_CURRENT_PROJECTION_DETAIL`, and cycles Bluetooth if needed.
- **Two phones at once:** Wireless AA and wireless CarPlay use separate stacks over the same SoftAP. Because source arbitration lives in the firmware, whichever phone activates or plays audio last takes focus.

## 6. Home screen and system boundaries

- The stock Home AA card stays tied to the factory USB-AA package (`com.citos.androidauto`).
- This app exposes a normal launcher activity, so you can pin it directly to the home screen (hold down an existing icon, tap **+**, pick **Android Auto**, and confirm).
- Wireless CarPlay uses the native CarPlay pathway and stock home screen icon.
- QNX host services, ECU firmware, CAN bus, and verified read-only partitions are never modified.
