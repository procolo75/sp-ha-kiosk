#!/bin/sh
# Installs (or updates) SP HA Kiosk on the device connected via adb and grants what it needs.
# macOS / Linux. Usage: scripts/install.sh [path/to.apk]
set -e
PKG=com.sp.hakiosk
APK=${1:-}
command -v adb >/dev/null || { echo "adb not found: install the Android platform tools"; exit 1; }
if [ -z "$APK" ]; then
  for f in app/build/outputs/apk/release/app-release.apk app/build/outputs/apk/debug/app-debug.apk $(ls -t sp-ha-kiosk-*.apk 2>/dev/null); do
    [ -f "$f" ] && { APK=$f; break; }
  done
fi
[ -n "$APK" ] && [ -f "$APK" ] || { echo "APK not found. Usage: scripts/install.sh path/to/app.apk"; exit 1; }
echo "Installing $APK"
adb install -r "$APK"
adb shell pm grant $PKG android.permission.CAMERA
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true                      # Android 10+: return to front
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true # Android 13+
adb shell dpm set-active-admin $PKG/.AdminReceiver || echo "device admin: already active or refused"
adb shell dumpsys deviceidle whitelist +$PKG
adb shell cmd package set-home-activity $PKG/.KioskActivity || echo "set-home-activity not supported: choose the app when pressing Home"
adb shell am start -n $PKG/.KioskActivity
echo "Done."
