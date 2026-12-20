package com.sp.hakiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

class BatteryMonitor(private val ctx: Context) {
    @Volatile var level = -1
        private set
    @Volatile var plugged = false
        private set
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
            val p = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (l != level || p != plugged) {
                level = l
                plugged = p
                publish()
            }
        }
    }

    fun start() {
        if (registered) return
        ctx.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        registered = true
    }

    fun stop() {
        if (!registered) return
        try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {}
        registered = false
    }

    fun publish() {
        if (level < 0) return
        Kiosk.mqtt.publishState("battery", level.toString())
        Kiosk.mqtt.publishState("charging", if (plugged) "ON" else "OFF")
    }
}
