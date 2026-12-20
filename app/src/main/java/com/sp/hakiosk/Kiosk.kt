package com.sp.hakiosk

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Log
import org.json.JSONObject

/** What the activity exposes to the rest of the app. All calls happen on the main thread. */
interface KioskUi {
    fun loadUrl(url: String)
    fun reload()
    fun applyBrightness()
    fun setBlackout(on: Boolean)
}

/** Central hub: holds the components and the shared state. */
object Kiosk {
    const val TAG = "SPKiosk"

    lateinit var app: KioskApp
    lateinit var config: Config
    lateinit var screen: ScreenManager
    lateinit var mqtt: MqttManager
    lateinit var http: HttpApi
    lateinit var motion: MotionDetector
    lateinit var battery: BatteryMonitor

    val main = Handler(Looper.getMainLooper())

    @Volatile var ui: KioskUi? = null

    /** True after "Esci dal kiosk": no bounce back, no screen-off, until KioskActivity resumes. */
    @Volatile var paused = false

    @Volatile var motionDetected = false
        private set

    private val motionOff = Runnable {
        motionDetected = false
        mqtt.publishState("motion", "OFF")
    }

    fun init(a: KioskApp) {
        app = a
        config = Config(a)
        screen = ScreenManager(a, config)
        mqtt = MqttManager(config)
        http = HttpApi(config)
        motion = MotionDetector(a, config) { onMotion() }
        battery = BatteryMonitor(a)
    }

    fun startAll() {
        mqtt.start()
        http.start()
        battery.start()
        applyMode()
    }

    fun stopAll() {
        mqtt.stop()
        http.stop()
        motion.stop()
        battery.stop()
    }

    /** Called after the settings screen saves or after a reset. */
    fun applyConfig() {
        mqtt.start()
        http.start()
        applyMode()
        ui?.applyBrightness()
        ui?.loadUrl(config.url)
    }

    fun applyMode() {
        if (config.screenMode == Config.MODE_MOTION) motion.start() else motion.stop()
        screen.reschedule()
    }

    private fun onMotion() = main.post {
        if (android.os.SystemClock.elapsedRealtime() - screen.lastOffAt < 4000) return@post
        if (!motionDetected) {
            motionDetected = true
            mqtt.publishState("motion", "ON")
        }
        main.removeCallbacks(motionOff)
        main.postDelayed(motionOff, 10_000)
        if (config.screenMode == Config.MODE_MOTION) screen.userActivity()
    }

    fun bringToFront() {
        val i = Intent(app, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            app.startActivity(i)
        } catch (e: Exception) {
            Log.w(TAG, "bringToFront failed", e)
        }
    }

    /** Return to the kiosk if something else took the foreground (e.g. the stock launcher). */
    fun bringToFrontIfNeeded() {
        val pm = app.getSystemService(PowerManager::class.java)
        if (!paused && config.isConfigured && pm.isInteractive && !app.inForeground) {
            Log.i(TAG, "kiosk lost foreground, relaunching")
            bringToFront()
        }
    }

    fun restartApp() {
        val i = Intent(app, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(
            app, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT
        )
        app.getSystemService(AlarmManager::class.java)
            .set(AlarmManager.RTC, System.currentTimeMillis() + 1500, pi)
        mqtt.stop()
        main.postDelayed({ Process.killProcess(Process.myPid()) }, 800)
    }

    @Suppress("DEPRECATION")
    fun wifiRssi(): Int? = try {
        val wm = app.applicationContext.getSystemService(WifiManager::class.java)
        wm.connectionInfo?.rssi?.takeIf { it > -127 && it < 0 }
    } catch (e: Exception) {
        null
    }

    fun publishAll() {
        val c = config
        mqtt.publishState("screen", if (screen.isOn) "ON" else "OFF")
        mqtt.publishState("brightness", c.brightness.toString())
        mqtt.publishState("screen_mode", c.screenMode)
        mqtt.publishState("screen_timeout", c.screenTimeout.toString())
        mqtt.publishState("motion_sensitivity", c.motionSensitivity.toString())
        mqtt.publishState("url", c.url)
        mqtt.publishState("motion", if (motionDetected) "ON" else "OFF")
        mqtt.publishState("app_version", BuildConfig.VERSION_NAME)
        battery.publish()
        publishRssi()
    }

    fun publishRssi() {
        wifiRssi()?.let { mqtt.publishState("wifi_rssi", it.toString()) }
    }

    fun stateJson(): JSONObject = JSONObject().apply {
        put("device_id", config.deviceId)
        put("device_name", config.deviceName)
        put("version", BuildConfig.VERSION_NAME)
        put("screen", screen.isOn)
        put("brightness", config.brightness)
        put("screen_mode", config.screenMode)
        put("screen_timeout", config.screenTimeout)
        put("motion_sensitivity", config.motionSensitivity)
        put("motion", motionDetected)
        put("url", config.url)
        put("battery", battery.level)
        put("plugged", battery.plugged)
        put("wifi_rssi", wifiRssi() ?: JSONObject.NULL)
        put("mqtt_connected", mqtt.connected)
        put("device_admin", screen.hasAdmin)
        put("paused", paused)
    }
}
