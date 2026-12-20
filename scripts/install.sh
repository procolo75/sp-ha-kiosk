#!/bin/sh
# Installs SP HA Kiosk on the tablet connected via adb and grants what it needs.
# Usage: scripts/install.sh [path/to.apk]
set -e
PKG=com.sp.hakiosk
APK=${1:-}
if [ -z "$APK" ]; then
  APK=app/build/outputs/apk/release/app-release.apk
  [ -f "$APK" ] || APK=app/build/outputs/apk/debug/app-debug.apk
fi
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
