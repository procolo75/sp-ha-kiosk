package com.sp.hakiosk

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONArray
import org.json.JSONObject

/**
 * MQTT connection, Home Assistant discovery, commands (`<base>/<entity>/set`)
 * and states (`<base>/<entity>/state`, retained). Base topic: `sp-ha-kiosk/<device_id>`.
 */
class MqttManager(private val config: Config) {
    private val h = Handler(Looper.getMainLooper())
    private val retry = Runnable { connect() }
    @Volatile private var client: MqttAsyncClient? = null

    @Volatile var connected = false
        private set

    val base: String get() = "sp-ha-kiosk/${config.deviceId}"

    /** (Re)connects with the current config. Safe to call repeatedly. */
    fun start() {
        stop()
        if (config.mqttHost.isBlank()) return
        connect()
    }

    fun stop() {
        h.removeCallbacks(retry)
        val c = client ?: return
        client = null
        connected = false
        val topic = "$base/availability"
        Thread {
            try {
                if (c.isConnected) {
                    c.publish(topic, "offline".toByteArray(), 1, true).waitForCompletion(2000)
                    c.disconnect().waitForCompletion(2000)
                }
            } catch (e: Exception) {
                Log.w(Kiosk.TAG, "mqtt disconnect", e)
            }
            try { c.close(true) } catch (_: Exception) {}
        }.start()
    }

    private fun uri() = (if (config.mqttTls) "ssl://" else "tcp://") + config.mqttHost + ":" + config.mqttPort

    private fun options() = MqttConnectOptions().apply {
        isAutomaticReconnect = true
        isCleanSession = true
        keepAliveInterval = 30
        connectionTimeout = 10
        maxInflight = 50
        if (config.mqttUser.isNotBlank()) {
            userName = config.mqttUser
            password = config.mqttPassword.toCharArray()
        }
        setWill("$base/availability", "offline".toByteArray(), 1, true)
    }

    private fun connect() {
        try {
            val c = client ?: MqttAsyncClient(uri(), "sp-ha-kiosk-${config.deviceId}", MemoryPersistence())
                .also { it.setCallback(callbackFor(it)); client = it }
            c.connect(options(), null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {}
                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    Log.w(Kiosk.TAG, "mqtt connect failed: ${exception?.message}")
                    scheduleRetry()
                }
            })
        } catch (e: Exception) {
            Log.w(Kiosk.TAG, "mqtt connect error: ${e.message}")
            scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        h.removeCallbacks(retry)
        if (client != null) h.postDelayed(retry, 15_000)
    }

    /** One callback per client, so events from a replaced client (broker change) are ignored. */
    private fun callbackFor(c: MqttAsyncClient) = object : MqttCallbackExtended {
        override fun connectComplete(reconnect: Boolean, serverURI: String?) {
            if (c !== client) return
            Log.i(Kiosk.TAG, "mqtt connected to $serverURI (reconnect=$reconnect)")
            connected = true
            try {
                c.publish("$base/availability", "online".toByteArray(), 1, true)
                publishDiscovery(c)
                c.subscribe("$base/+/set", 1)
            } catch (e: Exception) {
                Log.w(Kiosk.TAG, "mqtt setup failed", e)
            }
            Kiosk.main.post { Kiosk.publishAll() }
        }

        override fun connectionLost(cause: Throwable?) {
            if (c !== client) return
            Log.w(Kiosk.TAG, "mqtt connection lost: ${cause?.message}")
            connected = false
        }

        override fun messageArrived(topic: String, message: MqttMessage) {
            if (c !== client) return
            val cmd = topic.removePrefix("$base/").removeSuffix("/set")
            val payload = String(message.payload)
            val err = CommandHandler.handle(cmd, payload)
            if (err != null) Log.w(Kiosk.TAG, "mqtt command $cmd='$payload': $err")
        }

        override fun deliveryComplete(token: IMqttDeliveryToken?) {}
    }

    fun publishState(obj: String, value: String) {
        val c = client ?: return
        if (!connected) return
        try {
            c.publish("$base/$obj/state", value.toByteArray(), 1, true)
        } catch (e: Exception) {
            Log.w(Kiosk.TAG, "publish $obj failed: ${e.message}")
        }
    }

    // ---- Home Assistant discovery ----

    private class Entity(val component: String, val obj: String, val json: JSONObject)

    private fun entities(): List<Entity> {
        val dev = JSONObject().apply {
            put("identifiers", JSONArray().put(config.deviceId))
            put("name", "SP HA Kiosk ${config.deviceName}")
            put("manufacturer", "SP")
            put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("sw_version", BuildConfig.VERSION_NAME)
        }
        val origin = JSONObject().apply {
            put("name", "SP Home Assistant Kiosk")
            put("sw_version", BuildConfig.VERSION_NAME)
        }
        val list = mutableListOf<Entity>()
        fun add(component: String, obj: String, name: String, block: JSONObject.() -> Unit = {}) {
            val j = JSONObject().apply {
                put("name", name)
                put("unique_id", "${config.deviceId}_$obj")
                put("availability_topic", "$base/availability")
                put("device", dev)
                put("origin", origin)
                put("state_topic", "$base/$obj/state")
                block()
            }
            list += Entity(component, obj, j)
        }
        fun JSONObject.cmd(obj: String) = put("command_topic", "$base/$obj/set")

        add("switch", "screen", "Screen") { cmd("screen"); put("icon", "mdi:tablet-dashboard") }
        add("number", "brightness", "Brightness") {
            cmd("brightness"); put("min", 1); put("max", 255); put("step", 1); put("icon", "mdi:brightness-6")
        }
        add("select", "screen_mode", "Screen mode") {
            cmd("screen_mode"); put("options", JSONArray(Config.MODES)); put("icon", "mdi:motion-sensor")
        }
        add("number", "screen_timeout", "Screen timeout") {
            cmd("screen_timeout"); put("min", 0); put("max", 3600); put("step", 5)
            put("unit_of_measurement", "s"); put("mode", "box"); put("entity_category", "config")
        }
        add("number", "motion_sensitivity", "Motion sensitivity") {
            cmd("motion_sensitivity"); put("min", 0); put("max", 100); put("step", 1)
            put("unit_of_measurement", "%"); put("entity_category", "config")
        }
        add("text", "url", "Dashboard URL") { cmd("url"); put("max", 255); put("entity_category", "config") }
        add("button", "reload", "Reload page") {
            remove("state_topic"); cmd("reload"); put("payload_press", "PRESS"); put("icon", "mdi:reload")
        }
        add("button", "restart_app", "Restart app") {
            remove("state_topic"); cmd("restart_app"); put("payload_press", "PRESS")
            put("device_class", "restart"); put("entity_category", "config")
        }
        add("binary_sensor", "motion", "Motion") { put("device_class", "motion") }
        add("sensor", "battery", "Battery") {
            put("device_class", "battery"); put("unit_of_measurement", "%"); put("state_class", "measurement")
        }
        add("binary_sensor", "charging", "Power") { put("device_class", "plug") }
        add("sensor", "wifi_rssi", "Wi-Fi signal") {
            put("device_class", "signal_strength"); put("unit_of_measurement", "dBm")
            put("state_class", "measurement"); put("entity_category", "diagnostic")
        }
        add("sensor", "app_version", "App version") { put("entity_category", "diagnostic") }
        return list
    }

    private fun discoveryTopic(e: Entity) =
        "${config.discoveryPrefix}/${e.component}/${config.deviceId}/${e.obj}/config"

    private fun publishDiscovery(c: MqttAsyncClient) {
        for (e in entities()) c.publish(discoveryTopic(e), e.json.toString().toByteArray(), 1, true)
    }

    /**
     * Removes the device from Home Assistant: empty retained discovery configs and states.
     * Blocking: call from a background thread. Returns false if not connected.
     */
    fun removeDiscoveryBlocking(): Boolean {
        val c = client ?: return false
        if (!connected) return false
        return try {
            val tokens = mutableListOf<IMqttToken>()
            for (e in entities()) {
                tokens += c.publish(discoveryTopic(e), ByteArray(0), 1, true)
                tokens += c.publish("$base/${e.obj}/state", ByteArray(0), 1, true)
            }
            tokens += c.publish("$base/availability", ByteArray(0), 1, true)
            tokens.forEach { it.waitForCompletion(3000) }
            true
        } catch (e: Exception) {
            Log.w(Kiosk.TAG, "remove discovery failed", e)
            false
        }
    }

    companion object {
        /** Blocking connection test for the settings screen. Returns null if OK, else the error. */
        fun test(host: String, port: Int, user: String, pass: String, tls: Boolean): String? {
            val uri = (if (tls) "ssl://" else "tcp://") + "$host:$port"
            return try {
                val c = MqttClient(uri, "sp-ha-kiosk-test-${System.currentTimeMillis()}", MemoryPersistence())
                val o = MqttConnectOptions().apply {
                    connectionTimeout = 5
                    isCleanSession = true
                    if (user.isNotBlank()) {
                        userName = user
                        password = pass.toCharArray()
                    }
                }
                c.connect(o)
                c.disconnect()
                c.close()
                null
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
        }
    }
}
