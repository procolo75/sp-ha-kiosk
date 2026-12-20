package com.sp.hakiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Configuration from a computer, without typing on the tablet:
 *
 *   adb shell "am broadcast -n com.sp.hakiosk/.ProvisionReceiver -a com.sp.hakiosk.PROVISION \
 *     --es url 'http://192.168.1.10:8123/lovelace/0' --es pin 1234 --es mqtt_host 192.168.1.10 ..."
 *
 * Protected by android.permission.DUMP, which the adb shell has and normal apps cannot get.
 * Every extra is optional; only the ones given are changed. Values are read as strings.
 */
class ProvisionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val extras = intent.extras ?: return
        val c = Kiosk.config
        fun s(key: String): String? = extras.get(key)?.toString()
        fun i(key: String): Int? = s(key)?.trim()?.toIntOrNull()
        fun b(key: String): Boolean? = s(key)?.trim()?.lowercase()?.let { it == "true" || it == "1" || it == "yes" }

        val changed = mutableListOf<String>()
        s("url")?.let { c.url = it.trim(); changed += "url" }
        s("pin")?.let { c.pin = it.trim(); changed += "pin" }
        s("device_name")?.let { c.deviceName = it.trim(); changed += "device_name" }
        s("mqtt_host")?.let { c.mqttHost = it.trim(); changed += "mqtt_host" }
        i("mqtt_port")?.let { c.mqttPort = it; changed += "mqtt_port" }
        s("mqtt_user")?.let { c.mqttUser = it; changed += "mqtt_user" }
        s("mqtt_password")?.let { c.mqttPassword = it; changed += "mqtt_password" }
        b("mqtt_tls")?.let { c.mqttTls = it; changed += "mqtt_tls" }
        s("discovery_prefix")?.let { c.discoveryPrefix = it.trim(); changed += "discovery_prefix" }
        s("screen_mode")?.trim()?.takeIf { it in Config.MODES }?.let { c.screenMode = it; changed += "screen_mode" }
        i("screen_timeout")?.let { c.screenTimeout = it.coerceIn(0, 86_400); changed += "screen_timeout" }
        i("motion_sensitivity")?.let { c.motionSensitivity = it.coerceIn(0, 100); changed += "motion_sensitivity" }
        i("brightness")?.let { c.brightness = it.coerceIn(1, 255); changed += "brightness" }
        i("api_port")?.let { c.apiPort = it; changed += "api_port" }
        s("api_password")?.let { c.apiPassword = it; changed += "api_password" }

        Log.i(Kiosk.TAG, "provisioned: ${changed.joinToString()}")
        resultData = "OK: ${changed.joinToString()}"
        Kiosk.main.post {
            Kiosk.applyConfig()
            // singleTask: closes the first-setup screen if it is open
            if (c.isConfigured) Kiosk.bringToFront()
        }
    }
}
