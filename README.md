<p align="center">
  <img src="docs/aa-icon.svg" width="96" alt="Android Auto (H6GT) icon">
</p>

# Wireless AA + CarPlay for the Haval H6GT (AU)

Direct **wireless Android Auto** for the Australian-spec GWM Haval H6GT head unit (`B03G_R` / `gwmv3`, Android 9). It installs as one APK under `/data` with no dongle and no system partition changes. The same app also unlocks **native wireless CarPlay** (using the stock CarPlay pathway and home screen icon) and includes an Engineer Menu shortcut.

Wireless Android Auto has also been tested on the Australian **Haval H6 (non-GT)**, head unit `B01G`. See [Firmware compatibility](#firmware-compatibility) for what has been checked on each car.

| | |
|---|---|
| **Current release** | v0.81 (`wireless-aa-v0.81.apk`), [Releases](https://github.com/oxwc/haval-wireless/releases) |
| **Package** | `au.h6gt.wireless` |
| **Verified firmware** | H6GT: `S018A02XKN17011` (`B03G_R`, `gwmv3-HW14`, Android 9)<br>H6 (partly tested): `S018A02XKN11013` (`B01G`, `gwmv3-HW14`, Android 9) |
| **Uninstall** | `adb uninstall au.h6gt.wireless` |

## What you need

- A **USB-A to USB-A male-to-male data cable**. Plug into the front passenger-side USB data port (not a charge-only port). On a USB-C laptop, you still need a USB-A to USB-A cable with a USB-A to USB-C adapter on the end. A straight A-to-C cable will **not** work.
- [Android platform tools](https://developer.android.com/tools/releases/platform-tools) (`adb`).
- Your phone already **paired over Bluetooth** to the head unit.
- The car parked in **P** with the parking brake on.

## Install

1. **Turn on ADB on the head unit.**
   Go to **Settings -> System Info / Factory Settings** and open **Engineer Mode**:
   - Use the steering-wheel buttons: **Vol+ x5, Vol- x3, Vol+ x2, Vol- x1**, or tap **SW Version** 10 times and enter `*#4435ab`.
   - Tap **HW Version** 10 times and enter `aZ10&*+30`.
   - Go to **Others -> USB Mode** and choose **peripheral**.

2. **Check the laptop sees the head unit.**
   ```sh
   adb devices
   ```
   You should see one device listed as `device`.

3. **Install the APK.**
   ```sh
   adb install -r wireless-aa-v0.81.apk
   ```

4. **Grant log access** (needed for the steering-wheel Voice button and stock UI events):
   ```sh
   adb shell pm grant au.h6gt.wireless android.permission.READ_LOGS
   ```

5. **Enable local TCP ADB** (required for hotspot credential auto-fill, the Wireless CarPlay unlock, and the Engineer Menu shortcut):
   ```sh
   adb shell setprop persist.adb.tcp.port 5556
   ```

### Only using Wireless CarPlay? You are almost done

Wireless CarPlay uses the head unit's **native CarPlay pathway and stock home screen icon**, so you can skip the Android Auto setup wizard:

1. Open the **Android Auto** app on the head unit (tap **Later** if the wizard opens).
2. Tap **Settings**.
3. Tap **Wireless CarPlay: Locked** so it changes to **Available**.
4. Connect your Bluetooth-paired iPhone and CarPlay opens wirelessly through the normal CarPlay icon. It stays re-applied on future boots, and if a session ever gets stuck, tap **Reconnect** right next to the toggle.

### Setting up Wireless Android Auto

6. **Open Android Auto on the head unit** and follow the setup wizard.
   It walks through Wi-Fi, Bluetooth, the accessibility voice-dialog service, and microphone permission. Each row ticks green when done.

7. **Tap Start Wireless AA**, then open Android Auto on your phone. It joins the head unit's hotspot and opens fullscreen.

### Optional extras

- **Auto-start:** turn on **Auto-start when Bluetooth connects** or **Auto-start at boot** in Settings.
- **Home screen shortcut:** hold down on an existing app icon, tap **+** on an empty or existing space, select the **Android Auto** app, and confirm.

## Features

- **Dongle-free wireless AA** over Bluetooth RFCOMM, the head unit's 5 GHz SoftAP (`wlan1`), and TLSv1.2.
- **Fast, reliable startup.** Connects more reliably and faster than USB wireless dongles.
- **Fullscreen 1920x720 at 60 fps** projection with hardware H.264 decode and configurable screen size.
- **Guided setup wizard.** Walks through Wi-Fi, Bluetooth, microphone, and accessibility permissions with a green tick per step.
- **Auto-start & Disconnect.** Boot and Bluetooth auto-start, plus a **Disconnect** button (also in the notification) that shuts down the hotspot and pauses auto-start so it does not fight a physical dongle.
- **Steering-wheel Voice & stock popup suppression.** Triggers AA voice search and hides the stock right-side voice popup while AA is active.
- **Reverse / 360 camera yield.** Automatically pauses and resumes video around the factory camera overlay.
- **Instrument cluster bridge.** Sends media and turn-by-turn navigation metadata to the cluster.
- **Drop recovery.** Re-arms the hotspot automatically on drop with a forced AP cycle.
- **Wireless CarPlay unlock.** Uses the native CarPlay pathway and stock home screen icon (toggle and Reconnect button in Settings).
- **Hidden-menu shortcuts.** Direct buttons for Wi-Fi settings, Android Settings, and Engineer Mode.
- **Selectable app icon.** Switch between **Redline** and **Stock AA** icons in Settings.
- **Direct home screen shortcut.** Hold down on an existing app icon, tap **+** on an empty or existing space, select this Android Auto app, and confirm.

## Safety and uninstall

- Installs only in `/data` (user space). Never touches `/system`, `/vendor`, dm-verity, ECUs, CAN, QNX, or ADAS.
- Factory wired AA/CarPlay, cameras, climate, and the stock launcher keep working as normal.
- Before dealership service, uninstall the app and turn ADB off:

```sh
adb shell pm revoke au.h6gt.wireless android.permission.READ_LOGS
adb uninstall au.h6gt.wireless
adb shell setprop persist.adb.tcp.port ""
```

To back up app data before uninstalling:

```sh
adb shell "tar -czf /sdcard/h6gt_appdata.tgz /data/data/au.h6gt.wireless"
```

## Known limitations

- **Single Wi-Fi radio.** Background client Wi-Fi scanning can cause occasional stutter or brief drops; tap **Wi-Fi** in the app bar to turn client Wi-Fi off while connected.
- **Album art** depends on the phone app (some apps stream frames without embedded art).
- **Stock Home AA card** only opens wired AA (`com.citos.androidauto`); pin this app to your home screen instead.
- **Two phones at once.** With both CarPlay and AA connected, the firmware decides focus based on whichever phone activated or played audio last.
- **USB Mode is sticky.** Leaving it on `peripheral` works fine with these apps; only switch `Others -> USB Mode` back to `host` for a USB flash drive, wired CarPlay/AA, or dealership service.

## Firmware compatibility

| Firmware | Head unit | Verified live | Notes |
|---|---|---|---|
| `S018A02XKN17011` | AU H6GT (`B03G_R` / `gwmv3-HW14`) | v0.78 | v0.81 built and ready to test |
| `S018A02XKN11013` | AU H6 non-GT (`B01G` / `gwmv3-HW14`) | v0.80 plus the v0.81 navigation fix | Wireless AA connects, and routes start from the car screen. Not yet tested: sessions over 10 minutes, reversing camera, instrument cluster, steering-wheel Voice button, wireless CarPlay |

## Build from source

Requires the Android SDK (`build-tools/35.0.0`, `platforms/android-34`). The two required stock files (`deps/AndroidAuto.apk` and `deps/libautoreceiver_jni.so`) are committed in this repo so `./build.sh` works without a head-unit dump. You can override them with `AA_APK` and `AA_SO`.

```sh
cd wireless-aa
./build.sh
# output: build/wireless-aa.apk
```

## Advanced

### How it works

![Connection path](docs/aa-connection.svg)

The stock AU firmware already ships Google's wireless AA receiver inside `AndroidAuto.apk` (`libautoreceiver_jni.so` and the GAL classes), but its `ConnectionManager` only starts USB modes. This app wires up the missing pieces:

1. **Signalling** uses the existing Bluetooth RFCOMM pair.
2. **Video and media** run over TLSv1.2 on the head unit's 5 GHz SoftAP (`wlan1`, channel 149) via `AptivWifiService`.
3. **Projection** reuses the stock GAL receiver and hardware H.264 decoder on an immersive 1920x720@60 surface.
4. **Cluster and camera** forward media/nav metadata to the cluster and watch `aptivcar_service` (`RvcMonitor`) to yield around reverse and 360 camera overlays.
5. **Recovery** re-arms the hotspot on drop and cycles the AP when needed.

Full reverse-engineering notes are in [`AA_ARCHITECTURE.md`](AA_ARCHITECTURE.md).

### Wireless CarPlay

**Settings -> Wireless CarPlay** reuses the wireless CarPlay unlock method from **GWM Toolbox** (by **pone**, community app): it writes the `com.osgwm.toolbox.tool.SetElk` system setting and re-applies it at boot while enabled. **Reconnect** runs the same recovery sequence (stops the Aptiv projection processes, broadcasts the projection query, and cycles Bluetooth).

- Undo manually: `adb shell settings put system com.osgwm.toolbox.tool.SetElk 0`
- If GWM Toolbox is also installed, both apps read and write the same key, so its watchdog may re-enable CarPlay after you turn it off here.

### Engineer Menu shortcut

**Settings -> Engineer Menu** runs:

```sh
setprop persist.sys.aptiv.dio false
am start -n com.gwmv3.engineermode/.screen.main.EngineerModeActivity
```

Requires TCP ADB (`persist.adb.tcp.port 5556`).

### Stock voice popup gate

When you press the Voice button, `CarInputService` broadcasts `SHOW_VR_POP` and `com.android.systemui/com.gwmv3.systemui.VrReceiver` shows the stock popup for 3 seconds. This app disables `VrReceiver` while an AA session is live and re-enables it when the session ends.

- Reset manually: `adb shell pm default-state --user 0 com.android.systemui/com.gwmv3.systemui.VrReceiver`
- The optional Accessibility service (**Settings -> Accessibility -> Android Auto**) dismisses the popup if the receiver is ever active during a session.

### Screen size values

Under **Settings -> PREFERENCES**: Normal (`200`, default, 4 right-bar icons), Large (`205`), X-Large (`210`), and XX-Large (`220`).

### Manual commands (if skipping the wizard)

- **Wi-Fi:** tap **Wi-Fi** in the app bar and turn it on.
- **Accessibility:** **Settings -> Accessibility -> Android Auto -> on**.
- **Hotspot credentials:** filled automatically when TCP ADB is enabled, or type SSID and password manually and tap **Save**.
- **Turn off TCP ADB:** `adb shell setprop persist.adb.tcp.port ""`

## Disclaimer

This app runs in user space (`/data`) only and never writes to vehicle computers, CAN, or system partitions. It is provided as is, without warranty, under the MIT licence. Install and use it at your own discretion while parked, and uninstall the app and turn ADB off before dealership visits.
