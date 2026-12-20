# SP Home Assistant Kiosk

A minimal Android kiosk app that turns a tablet into a wall panel for **Home Assistant**.
It shows your dashboard full screen, turns the screen off when nobody is around and back on when
someone walks by, and is fully controllable from Home Assistant over **MQTT** (with automatic discovery).

No ads, no accounts, no cloud: one small APK that does only what a Home Assistant panel needs.

- [Features](#features)
- [Compatibility](#compatibility)
- [Installation](#installation)
- [First setup](#first-setup)
- [Using the kiosk](#using-the-kiosk)
- [Screen modes](#screen-modes)
- [MQTT and Home Assistant](#mqtt-and-home-assistant)
- [Local HTTP API](#local-http-api)
- [Moving to another system (reset)](#moving-to-another-system-reset)
- [Troubleshooting](#troubleshooting)
- [Uninstall](#uninstall)
- [Building from source](#building-from-source)
- [How it works](#how-it-works)
- [Privacy](#privacy)
- [License](#license)

## Features

- **Full-screen dashboard** in a WebView: immersive mode (no status or navigation bar), no zoom,
  no text selection, and your Home Assistant login is kept.
- **Kiosk behaviour**: starts at boot, can be set as the Home app, and comes back to the front
  by itself if another app or the stock launcher takes over.
- **Hidden settings**: 5 taps in the top-left corner, then a PIN.
- **Screen management**:
  - `motion` mode (default): the screen turns off after N seconds without touches and turns on
    when the front camera detects movement;
  - `ha` mode: no camera, Home Assistant decides when the screen is on.
- **Brightness** controlled from Home Assistant.
- **Watchdog**: reloads the page after network or server errors, reloads when Wi‑Fi comes back,
  and recreates the WebView if it crashes or stops responding.
- **MQTT with Home Assistant discovery**: one device with a switch, numbers, a select, a text field,
  buttons and sensors (motion, battery, power, Wi‑Fi signal). The broker can be changed at any time,
  even remotely.
- **Optional local HTTP API** protected by a password.
- **Full reset** that also removes the device from Home Assistant, for when the tablet moves to
  another home or system.

## Compatibility

Android **8.0 (API 26) or later**. Any phone or tablet works: there is nothing device-specific in the code.

Tested on an **Amazon Fire HD 10 (11th gen, Fire OS 7.3 / Android 9)**.

| Android version | Notes |
|---|---|
| 8 – 9 (incl. Fire OS 7) | Everything works. |
| 10 and later | Returning to the front needs the **Display over other apps** permission (the install script grants it; it can also be granted from the kiosk settings). |
| 13 and later | The app asks for the notification permission at first start (the notification only shows that the kiosk service is running). |
| 14 and later | After a reboot, Android may block camera use in the background until the app is opened once, so motion wake-up may not work until then. Everything else works. |

**Amazon Fire tablets**: Fire OS always sends the Home button to the Amazon launcher, even if another
Home app is set as default. The kiosk detects this and returns to the front after about 2 seconds.

## Installation

### 1. Enable USB debugging on the tablet

- **Fire tablets**: Settings → Device Options → About Fire Tablet → tap **Serial number** 7 times.
  Then Settings → Device Options → Developer Options → enable **ADB debugging**.
- **Other Android devices**: Settings → About → tap **Build number** 7 times, then
  Settings → System → Developer options → enable **USB debugging**.

Connect the tablet to the computer with a **data** USB cable (some cables are charge-only),
accept the "Allow USB debugging?" prompt on the tablet and check:

```sh
adb devices
```

`adb` comes with the [Android platform tools](https://developer.android.com/tools/releases/platform-tools)
(`brew install android-platform-tools` on macOS).

### 2. Install the app

Download `sp-ha-kiosk-<version>.apk` from the [Releases](../../releases) page, then from a clone of this repository:

```sh
scripts/install.sh path/to/sp-ha-kiosk-<version>.apk
```

The script installs the app and:

| Step | Why |
|---|---|
| grants the camera permission | motion detection |
| activates the app as **device admin** | the only way for a normal app to turn the screen off (it uses only the "lock screen" policy) |
| allows **display over other apps** | Android 10+: return to the front |
| grants the notification permission | Android 13+ |
| adds the app to the battery-optimisation whitelist | keeps MQTT and the camera running with the screen off |
| sets the app as the **Home** activity | starts on the Home button and at boot |

Prefer to do it by hand? These are the same commands:

```sh
PKG=com.sp.hakiosk
adb install -r sp-ha-kiosk.apk
adb shell pm grant $PKG android.permission.CAMERA
adb shell dpm set-active-admin $PKG/.AdminReceiver
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS   # Android 13+
adb shell dumpsys deviceidle whitelist +$PKG
adb shell cmd package set-home-activity $PKG/.KioskActivity
adb shell am start -n $PKG/.KioskActivity
```

### 3. Recommended: disable the lock screen

When the kiosk turns the screen off, Android locks the device. With a lock screen you would have
to unlock the tablet every time it wakes up. Disable it:

```sh
adb shell locksettings set-disabled true
```

(Only works when no PIN or password is set. Otherwise remove it first in the Android settings.)

### Optional: adb over Wi‑Fi

While the cable is still connected:

```sh
adb tcpip 5555
adb connect <tablet-ip>:5555
```

This lasts until the next reboot.

## First setup

At first start the kiosk opens the **First setup** screen:

| Field | Description |
|---|---|
| Dashboard URL | Full URL of the dashboard, e.g. `http://192.168.1.10:8123/lovelace/0`. Kiosk-mode parameters such as `?kiosk` are fine. |
| Device name | Used in the Home Assistant device name (`SP HA Kiosk <name>`). |
| Settings PIN | At least 4 digits. Needed to open the settings later. |
| Broker | MQTT broker host or IP. Leave empty to run without MQTT. |
| Port / Username / Password / TLS | Broker connection (`1883` plain, usually `8883` with TLS). |
| Discovery prefix | `homeassistant` unless you changed it in the MQTT integration. |
| Screen mode | Motion (front camera) or Controlled by Home Assistant. |
| Screen off after | Seconds without activity before the screen turns off. `0` = never. |
| Motion sensitivity | 0–100. Higher = smaller movements wake the screen. |
| Brightness | 1–255. |
| Local HTTP API port / password | Leave the password empty to keep the API off. |

Tap **Test MQTT connection** to check the broker, then **Save**. The dashboard opens: log in to
Home Assistant once (tick "Keep me logged in"), and the login is kept from then on.

If you use the official Mosquitto add-on, use a Home Assistant user or a user from the add-on's
`logins` option, and the IP of your Home Assistant host as the broker.

## Using the kiosk

- **Open the settings**: tap **5 times in the top-left corner** of the screen (an area of about 1.5 cm)
  within 3 seconds, then enter the PIN.
- **Settings screen**: every setting, plus
  - **Test MQTT connection**,
  - **Exit kiosk**: opens the system launcher and stops the kiosk from coming back to the front. To go back,
    tap the **SP HA Kiosk** icon (or press Home on devices where Home opens the kiosk), or reboot,
  - **Back to dashboard**,
  - **Full reset…** (see [below](#moving-to-another-system-reset)),
  - a **Status** section: device ID, MQTT topics, MQTT connection, device admin, permissions, version.
- **Waking the screen**: move in front of the camera (motion mode), use the power button, or turn on
  the *Screen* switch in Home Assistant. The first touch on a dimmed screen only wakes it, so you never
  press a dashboard button by accident.
- Typing on the on-screen keyboard counts as activity, so the screen does not turn off while you type.

## Screen modes

| Mode | Screen off | Screen on | Camera |
|---|---|---|---|
| `motion` (default) | after *Screen off after* seconds without touches or motion, or from HA | motion in front of the camera, or from HA | on |
| `ha` | after *Screen off after* seconds without touches (`0` = never), or from HA | from HA or the API | off |

Change the mode from the settings, from Home Assistant (*Screen mode* select) or with the API.

Example automation for `ha` mode, turning the panel on when someone enters the room:

```yaml
automation:
  - alias: "Wall panel on with presence"
    triggers:
      - trigger: state
        entity_id: binary_sensor.hallway_presence
        to: "on"
    actions:
      - action: switch.turn_on
        target:
          entity_id: switch.sp_ha_kiosk_tablet_screen
```

(Use the entity IDs shown in your own Home Assistant.)

## MQTT and Home Assistant

The app publishes Home Assistant discovery messages, so the device appears by itself under
**Settings → Devices & services → MQTT** as **SP HA Kiosk &lt;device name&gt;**.

Base topic: `sp-ha-kiosk/<device_id>`. The device ID (e.g. `kiosk_a1b2c3`) is shown in the settings
under *Status*. It is generated at first start and changes only after a full reset.

| Entity | Type | Command topic | State topic (retained) | Values |
|---|---|---|---|---|
| Screen | switch | `…/screen/set` | `…/screen/state` | `ON` / `OFF` |
| Brightness | number | `…/brightness/set` | `…/brightness/state` | 1–255 |
| Screen mode | select | `…/screen_mode/set` | `…/screen_mode/state` | `motion` / `ha` |
| Screen timeout | number (config) | `…/screen_timeout/set` | `…/screen_timeout/state` | seconds, 0 = never |
| Motion sensitivity | number (config) | `…/motion_sensitivity/set` | `…/motion_sensitivity/state` | 0–100 |
| Dashboard URL | text (config) | `…/url/set` | `…/url/state` | `http(s)://…` |
| Reload page | button | `…/reload/set` | – | any payload |
| Restart app | button (config) | `…/restart_app/set` | – | any payload |
| Motion | binary_sensor | – | `…/motion/state` | `ON` until 10 s after the last movement |
| Battery | sensor | – | `…/battery/state` | % |
| Power | binary_sensor | – | `…/charging/state` | `ON` when plugged in |
| Wi‑Fi signal | sensor (diagnostic) | – | `…/wifi_rssi/state` | dBm |
| App version | sensor (diagnostic) | – | `…/app_version/state` | |

- **Availability**: `sp-ha-kiosk/<device_id>/availability` is `online` / `offline` (MQTT last will),
  so the entities become *unavailable* when the tablet is off or unreachable.
- **Discovery topics**: `<prefix>/<component>/<device_id>/<entity>/config`.
- Battery and Wi‑Fi are published when they change and every 5 minutes; everything is republished
  after every (re)connection.

Example from the command line:

```sh
mosquitto_pub -h <broker> -u <user> -P <password> -t sp-ha-kiosk/<device_id>/screen/set -m OFF
mosquitto_pub -h <broker> -u <user> -P <password> -t sp-ha-kiosk/<device_id>/url/set -m "http://192.168.1.10:8123/lovelace/1"
```

### Changing the broker remotely

Send a JSON message to `sp-ha-kiosk/<device_id>/broker/set` on the **current** broker:

```sh
mosquitto_pub -h <old-broker> -u <user> -P <password> -t sp-ha-kiosk/<device_id>/broker/set \
  -m '{"host":"192.168.1.50","port":1883,"user":"kiosk","password":"secret","tls":false,"discovery_prefix":"homeassistant"}'
```

Only `host` is required; missing fields keep their current value. The app saves the new settings,
connects to the new broker and publishes discovery there. You can also change the broker in the settings screen.

## Local HTTP API

Off by default: it starts only when an API password is set in the settings. Default port: `2323`.

Authentication: `?password=<password>` or the header `X-Password: <password>`.

| Request | Action |
|---|---|
| `GET /api/state` | JSON with all values (screen, brightness, mode, motion, battery, Wi‑Fi, MQTT status…) |
| `GET /api/screen?on=1` / `?on=0` | screen on / off |
| `GET /api/brightness?v=1..255` | brightness |
| `GET /api/mode?m=motion` / `?m=ha` | screen mode |
| `GET /api/timeout?v=<seconds>` | screen timeout (0 = never) |
| `GET /api/sensitivity?v=0..100` | motion sensitivity |
| `GET /api/url?u=<url>` | load a new dashboard URL (URL-encode it) |
| `GET /api/reload` | reload the page |
| `GET /api/restart` | restart the app |

```sh
curl "http://<tablet-ip>:2323/api/state?password=<password>"
curl -H "X-Password: <password>" "http://<tablet-ip>:2323/api/screen?on=0"
```

The API is plain HTTP on your local network: use a strong password and do not expose the port to the internet.

## Moving to another system (reset)

- **From the tablet**: Settings → **Full reset…**. If MQTT is connected, the app first removes the
  device from Home Assistant (empty retained discovery messages and states). Then it deletes all settings
  and the dashboard login and opens the first setup again, with a new device ID.
- **Without the PIN** (adb):
  ```sh
  adb shell pm clear com.sp.hakiosk
  ```
  This also deletes everything, but cannot remove the device from Home Assistant: delete it by hand under
  Settings → Devices & services → MQTT. After `pm clear`, run `scripts/install.sh` again to restore the permissions.

## Troubleshooting

| Problem | What to do |
|---|---|
| `adb devices` shows nothing | Use a data cable, connect directly (no hub), enable ADB/USB debugging and accept the prompt on the tablet. |
| The screen does not turn off, or goes black instead of off | Device admin is not active (*Status* says *NO*). Run `adb shell dpm set-active-admin com.sp.hakiosk/.AdminReceiver`. |
| The lock screen appears after wake-up | Disable it: `adb shell locksettings set-disabled true`. |
| The screen wakes up all the time | Lower the motion sensitivity, point the tablet away from moving things (TV, curtains, windows), or use `ha` mode. |
| The screen never wakes up with motion | Check the camera permission in *Status*, raise the sensitivity, check there is enough light. On Android 14+ open the app once after a reboot. |
| The kiosk does not come back after Home (Android 10+) | Grant *Display over other apps* from the settings or with `adb shell appops set com.sp.hakiosk SYSTEM_ALERT_WINDOW allow`. |
| Entities do not appear in Home Assistant | Use *Test MQTT connection*; check the discovery prefix and that the MQTT integration is set up in HA. |
| The dashboard shows an error page | The watchdog reloads it after 30 seconds and when Wi‑Fi comes back; use *Reload page* to retry now. |
| Logs | `adb logcat -s SPKiosk` |

## Uninstall

```sh
adb shell dpm remove-active-admin com.sp.hakiosk/.AdminReceiver
adb uninstall com.sp.hakiosk
```

If you disabled the lock screen and want it back: `adb shell locksettings set-disabled false`.

## Building from source

Requirements: JDK 17 and the Android SDK (platform 34, build-tools 34). On macOS:

```sh
brew install openjdk@17
brew install --cask android-commandlinetools
sdkmanager --sdk_root=$HOME/Library/Android/sdk "platforms;android-34" "build-tools;34.0.0"
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties

export JAVA_HOME=$(brew --prefix openjdk@17)
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

Signed release build: create `keystore.properties` in the repository root (it is git-ignored):

```properties
storeFile=/absolute/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

then run `./gradlew assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).

Note: debug and release builds are signed with different keys. To switch from one to the other you
must uninstall the app first, which deletes its settings and the dashboard login.

## How it works

Kotlin, no AndroidX, two dependencies: [Eclipse Paho](https://github.com/eclipse/paho.mqtt.java) (MQTT)
and [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd) (HTTP API).

| File | Role |
|---|---|
| `KioskActivity` | Full-screen WebView, immersive mode, Home activity, hidden corner gesture, brightness. |
| `KioskService` | Foreground service: keeps CPU and Wi‑Fi awake, runs MQTT, the API and motion detection. |
| `KioskApp` | Tracks whether the kiosk is in front and brings it back. |
| `ScreenManager` | Inactivity timeout; screen off with `DevicePolicyManager.lockNow()`, on with a wake lock. |
| `MotionDetector` | Camera2, front camera, ~2 low-resolution frames per second, luminance compared on a 16×12 grid. |
| `MqttManager` | Connection with last will, Home Assistant discovery, commands and states. |
| `HttpApi` | Local HTTP API. |
| `CommandHandler` | One place for all commands, from MQTT and HTTP. |
| `Watchdog` | Reloads on errors and on network return, recreates a crashed or frozen WebView. |
| `BatteryMonitor` | Battery level and power state. |
| `SettingsActivity` | Settings and first setup, MQTT test, exit, full reset. |
| `Config` | All settings (SharedPreferences). |

## Privacy

- Camera frames are analysed in memory on the tablet only, at very low resolution, and are never saved or sent anywhere.
- The app talks only to your Home Assistant, your MQTT broker and the clients that call its local API.
  It has no analytics and makes no other connections.

## License

[MIT](LICENSE)
