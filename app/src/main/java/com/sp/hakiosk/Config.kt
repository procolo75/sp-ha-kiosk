package com.sp.hakiosk

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** All app settings, stored in SharedPreferences. [reset] wipes everything (move to a new system). */
class Config(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)

    var url by str("url", "")
    var deviceName by str("device_name", "Tablet")
    var pin by str("pin", "")

    var mqttHost by str("mqtt_host", "")
    var mqttPort by int("mqtt_port", 1883)
    var mqttUser by str("mqtt_user", "")
    var mqttPassword by str("mqtt_password", "")
    var mqttTls by bool("mqtt_tls", false)
    var discoveryPrefix by str("discovery_prefix", "homeassistant")

    var screenMode by str("screen_mode", MODE_MOTION)
    var screenTimeout by int("screen_timeout", 60)      // seconds, 0 = never
    var motionSensitivity by int("motion_sensitivity", 90) // 0..100
    var brightness by int("brightness", 200)            // 1..255

    var apiPort by int("api_port", 2323)
    var apiPassword by str("api_password", "")          // empty = API disabled

    /** Stable id used in MQTT topics and HA unique_ids. Regenerated after a reset. */
    val deviceId: String
        get() {
            p.getString("device_id", null)?.let { return it }
            val id = "kiosk_" + UUID.randomUUID().toString().replace("-", "").take(6)
            p.edit().putString("device_id", id).apply()
            return id
        }

    val isConfigured: Boolean get() = url.isNotBlank() && pin.length >= 4

    fun reset() {
        p.edit().clear().commit()
    }

    private fun str(key: String, def: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = p.getString(key, def) ?: def
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
            p.edit().putString(key, value).apply()
        }
    }

    private fun int(key: String, def: Int) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = p.getInt(key, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
            p.edit().putInt(key, value).apply()
        }
    }

    private fun bool(key: String, def: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = p.getBoolean(key, def)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            p.edit().putBoolean(key, value).apply()
        }
    }

    companion object {
        const val MODE_MOTION = "motion"
        const val MODE_HA = "ha"
        val MODES = listOf(MODE_MOTION, MODE_HA)
    }
}
