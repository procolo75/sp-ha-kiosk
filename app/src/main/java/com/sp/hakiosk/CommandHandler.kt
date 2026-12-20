package com.sp.hakiosk

import org.json.JSONObject

/** Single entry point for commands coming from MQTT and the HTTP API. Callable from any thread. */
object CommandHandler {

    /** Returns null if the command was accepted, otherwise an error message. */
    fun handle(cmd: String, raw: String): String? {
        val v = raw.trim()
        val k = Kiosk
        val c = k.config
        when (cmd) {
            "screen" -> {
                val on = v.equals("ON", true) || v == "1" || v.equals("true", true)
                k.main.post { if (on) k.screen.turnOn() else k.screen.turnOff() }
            }
            "brightness" -> {
                val n = num(v) ?: return "invalid value"
                c.brightness = n.coerceIn(1, 255)
                k.main.post {
                    k.ui?.applyBrightness()
                    k.mqtt.publishState("brightness", c.brightness.toString())
                }
            }
            "screen_mode" -> {
                if (v !in Config.MODES) return "invalid mode (${Config.MODES.joinToString()})"
                c.screenMode = v
                k.main.post {
                    k.applyMode()
                    k.mqtt.publishState("screen_mode", v)
                }
            }
            "screen_timeout" -> {
                val n = num(v) ?: return "invalid value"
                c.screenTimeout = n.coerceIn(0, 86_400)
                k.main.post {
                    k.screen.reschedule()
                    k.mqtt.publishState("screen_timeout", c.screenTimeout.toString())
                }
            }
            "motion_sensitivity" -> {
                val n = num(v) ?: return "invalid value"
                c.motionSensitivity = n.coerceIn(0, 100)
                k.main.post { k.mqtt.publishState("motion_sensitivity", c.motionSensitivity.toString()) }
            }
            "url" -> {
                if (!v.startsWith("http://") && !v.startsWith("https://")) return "invalid URL"
                c.url = v
                k.main.post {
                    k.ui?.loadUrl(v)
                    k.mqtt.publishState("url", v)
                }
            }
            "reload" -> k.main.post { k.ui?.reload() }
            "restart_app" -> k.main.post { k.restartApp() }
            "broker" -> {
                // {"host":"...","port":1883,"user":"...","password":"...","tls":false,"discovery_prefix":"homeassistant"}
                val j = try { JSONObject(v) } catch (e: Exception) { return "invalid JSON" }
                val host = j.optString("host", c.mqttHost)
                if (host.isBlank()) return "missing host"
                c.mqttHost = host
                c.mqttPort = j.optInt("port", c.mqttPort)
                if (j.has("user")) c.mqttUser = j.optString("user")
                if (j.has("password")) c.mqttPassword = j.optString("password")
                if (j.has("tls")) c.mqttTls = j.optBoolean("tls")
                if (j.has("discovery_prefix")) c.discoveryPrefix = j.optString("discovery_prefix")
                k.main.post { k.mqtt.start() }
            }
            else -> return "unknown command: $cmd"
        }
        return null
    }

    private fun num(v: String): Int? = v.toDoubleOrNull()?.toInt()
}
