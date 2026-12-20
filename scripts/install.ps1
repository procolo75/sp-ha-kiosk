# Installs (or updates) SP HA Kiosk on the device connected via adb and grants what it needs.
# Usage (PowerShell):
#   powershell -ExecutionPolicy Bypass -File scripts\install.ps1 path\to\sp-ha-kiosk-<version>.apk
param([string]$Apk)

$Pkg = "com.sp.hakiosk"

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    Write-Error "adb not found. Install it with: winget install Google.PlatformTools (then open a new terminal)"
    exit 1
}

if (-not $Apk) {
    $candidates = @(
        "app\build\outputs\apk\release\app-release.apk",
        "app\build\outputs\apk\debug\app-debug.apk"
    ) + (Get-ChildItem -Filter "sp-ha-kiosk-*.apk" -ErrorAction SilentlyContinue |
         Sort-Object LastWriteTime -Descending | ForEach-Object { $_.FullName })
    $Apk = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1
}
if (-not $Apk -or -not (Test-Path $Apk)) {
    Write-Error "APK not found. Pass its path: scripts\install.ps1 path\to\app.apk"
    exit 1
}

Write-Host "Installing $Apk"
adb install -r "$Apk"
if ($LASTEXITCODE -ne 0) { Write-Error "adb install failed"; exit 1 }

adb shell pm grant $Pkg android.permission.CAMERA
adb shell appops set $Pkg SYSTEM_ALERT_WINDOW allow                    # Android 10+: return to front
adb shell pm grant $Pkg android.permission.POST_NOTIFICATIONS 2>$null    # Android 13+
adb shell dpm set-active-admin "$Pkg/.AdminReceiver"
if ($LASTEXITCODE -ne 0) { Write-Host "device admin: already active or refused" }
adb shell dumpsys deviceidle whitelist +$Pkg
adb shell cmd package set-home-activity "$Pkg/.KioskActivity"
if ($LASTEXITCODE -ne 0) { Write-Host "set-home-activity not supported: choose the app when pressing Home" }
adb shell am start -n "$Pkg/.KioskActivity"
Write-Host "Done."
$global:LASTEXITCODE = 0
