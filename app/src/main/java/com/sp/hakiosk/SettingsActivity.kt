package com.sp.hakiosk

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Settings behind the PIN. With an empty config it works as the first-run wizard. */
class SettingsActivity : Activity() {
    private val c get() = Kiosk.config
    private lateinit var list: LinearLayout
    private var wizard = false

    private lateinit var fUrl: EditText
    private lateinit var fName: EditText
    private lateinit var fPin: EditText
    private lateinit var fHost: EditText
    private lateinit var fPort: EditText
    private lateinit var fUser: EditText
    private lateinit var fPass: EditText
    private lateinit var cbTls: CheckBox
    private lateinit var fPrefix: EditText
    private lateinit var rgMode: RadioGroup
    private lateinit var fTimeout: EditText
    private lateinit var fSens: EditText
    private lateinit var fBright: EditText
    private lateinit var fApiPort: EditText
    private lateinit var fApiPass: EditText

    private var built = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
        built = true
    }

    override fun onRestart() {
        super.onRestart()
        if (built) build() // refresh the status after returning from a system permission screen
    }

    private fun build() {
        wizard = !c.isConfigured
        title = if (wizard) "SP HA Kiosk – First setup" else getString(R.string.settings_title)
        val pad = dp(20)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        section("Home Assistant")
        fUrl = field("Dashboard URL (e.g. http://192.168.1.10:8123/lovelace/0)", c.url,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        fName = field("Device name", c.deviceName)
        fPin = field("Settings PIN (at least 4 digits)", c.pin,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        section("MQTT")
        fHost = field("Broker (host or IP, empty = MQTT off)", c.mqttHost)
        fPort = field("Port", c.mqttPort.toString(), InputType.TYPE_CLASS_NUMBER)
        fUser = field("Username", c.mqttUser)
        fPass = field("Password", c.mqttPassword,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        cbTls = CheckBox(this).apply { text = "TLS (ssl://)"; isChecked = c.mqttTls }
        list.addView(cbTls)
        fPrefix = field("Discovery prefix", c.discoveryPrefix)

        section("Screen")
        rgMode = RadioGroup(this)
        val rbMotion = RadioButton(this).apply { id = View.generateViewId(); text = "Motion (front camera)" }
        val rbHa = RadioButton(this).apply { id = View.generateViewId(); text = "Controlled by Home Assistant" }
        rgMode.addView(rbMotion)
        rgMode.addView(rbHa)
        rgMode.check(if (c.screenMode == Config.MODE_HA) rbHa.id else rbMotion.id)
        rbMotion.tag = Config.MODE_MOTION
        rbHa.tag = Config.MODE_HA
        list.addView(rgMode)
        fTimeout = field("Screen off after (seconds, 0 = never)", c.screenTimeout.toString(), InputType.TYPE_CLASS_NUMBER)
        fSens = field("Motion sensitivity (0–100)", c.motionSensitivity.toString(), InputType.TYPE_CLASS_NUMBER)
        fBright = field("Brightness (1–255)", c.brightness.toString(), InputType.TYPE_CLASS_NUMBER)

        section("Local HTTP API")
        fApiPort = field("Port", c.apiPort.toString(), InputType.TYPE_CLASS_NUMBER)
        fApiPass = field("Password (empty = API off)", c.apiPassword,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

        section("Status")
        val cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val overlayNeeded = Build.VERSION.SDK_INT >= 29
        val overlay = !overlayNeeded || Settings.canDrawOverlays(this)
        info(
            "Device ID: ${c.deviceId}\n" +
                "MQTT topics: ${Kiosk.mqtt.base}/…\n" +
                "MQTT: ${if (Kiosk.mqtt.connected) "connected" else "not connected"}\n" +
                "Device admin (screen off): ${if (Kiosk.screen.hasAdmin) "yes" else "NO – black overlay instead of screen off"}\n" +
                "Camera permission: ${if (cam) "yes" else "NO"}\n" +
                (if (overlayNeeded) "Display over other apps: ${if (overlay) "yes" else "NO – kiosk can't return to front"}\n" else "") +
                "Version: ${BuildConfig.VERSION_NAME}"
        )

        if (!overlay) {
            button("Allow display over other apps") {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        button("Save") { save() }
        button("Test MQTT connection") { testMqtt() }
        button("Exit kiosk") { exitKiosk() }
        if (!wizard) {
            button("Back to dashboard") { finish() }
            button("Full reset…") { confirmReset() }
        }

        setContentView(ScrollView(this).apply { addView(list) })
    }

    private fun save() {
        val url = fUrl.text.toString().trim()
        val pin = fPin.text.toString().trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return toast("Invalid URL")
        if (pin.length < 4 || !pin.all { it.isDigit() }) return toast("The PIN must have at least 4 digits")
        val port = fPort.text.toString().toIntOrNull() ?: return toast("Invalid MQTT port")
        val apiPort = fApiPort.text.toString().toIntOrNull() ?: return toast("Invalid API port")

        c.url = url
        c.pin = pin
        c.deviceName = fName.text.toString().trim().ifBlank { "Tablet" }
        c.mqttHost = fHost.text.toString().trim()
        c.mqttPort = port
        c.mqttUser = fUser.text.toString().trim()
        c.mqttPassword = fPass.text.toString()
        c.mqttTls = cbTls.isChecked
        c.discoveryPrefix = fPrefix.text.toString().trim().ifBlank { "homeassistant" }
        c.screenMode = (findViewById<RadioButton>(rgMode.checkedRadioButtonId)?.tag as? String) ?: Config.MODE_MOTION
        c.screenTimeout = (fTimeout.text.toString().toIntOrNull() ?: 60).coerceIn(0, 86_400)
        c.motionSensitivity = (fSens.text.toString().toIntOrNull() ?: 90).coerceIn(0, 100)
        c.brightness = (fBright.text.toString().toIntOrNull() ?: 200).coerceIn(1, 255)
        c.apiPort = apiPort
        c.apiPassword = fApiPass.text.toString()

        Kiosk.applyConfig()
        toast("Saved")
        finish()
    }

    private fun testMqtt() {
        val host = fHost.text.toString().trim()
        if (host.isBlank()) return toast("Enter the broker")
        val port = fPort.text.toString().toIntOrNull() ?: return toast("Invalid port")
        val user = fUser.text.toString().trim()
        val pass = fPass.text.toString()
        val tls = cbTls.isChecked
        toast("Connecting…")
        Thread {
            val err = MqttManager.test(host, port, user, pass, tls)
            runOnUiThread { toast(if (err == null) "MQTT OK" else "MQTT error: $err") }
        }.start()
    }

    /** Leaves the kiosk until the Home button (or the app icon) brings it back. */
    private fun exitKiosk() {
        Kiosk.paused = true
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val other = packageManager.queryIntentActivities(home, 0)
            .firstOrNull { it.activityInfo.packageName != packageName }
        val i = if (other != null) {
            Intent(home).setClassName(other.activityInfo.packageName, other.activityInfo.name)
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Full reset")
            .setMessage(
                "Removes the device from Home Assistant (if MQTT is connected), deletes all settings " +
                    "and the dashboard login, then reopens the first setup. Continue?"
            )
            .setPositiveButton("Reset") { _, _ -> doReset() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun doReset() {
        toast("Resetting…")
        Thread {
            val removed = Kiosk.mqtt.removeDiscoveryBlocking()
            runOnUiThread {
                Kiosk.mqtt.stop()
                Kiosk.http.stop()
                c.reset()
                WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                Kiosk.applyConfig()
                toast(if (removed) "Reset done, device removed from HA" else "Reset done (MQTT not connected: entities not removed from HA)")
                build()
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (wizard) return toast("Complete the setup and tap Save")
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    // ---- UI helpers ----

    private fun section(text: String) {
        list.addView(TextView(this).apply {
            this.text = text
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(20), 0, dp(6))
        })
    }

    private fun field(label: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
        list.addView(TextView(this).apply { text = label; setPadding(0, dp(8), 0, 0) })
        return EditText(this).apply {
            setText(value)
            inputType = type
            isSingleLine = true
            list.addView(this)
        }
    }

    private fun info(text: String) {
        list.addView(TextView(this).apply { this.text = text; setTextIsSelectable(true) })
    }

    private fun button(text: String, onClick: () -> Unit) {
        list.addView(Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) })
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
