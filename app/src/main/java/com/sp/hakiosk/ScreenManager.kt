package com.sp.hakiosk

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

/**
 * Screen on/off and the inactivity timeout.
 * Off: DevicePolicyManager.lockNow() (needs device admin; the keyguard is disabled on the tablet).
 * Without device admin it falls back to a black overlay at minimum backlight.
 * All methods must be called on the main thread.
 */
class ScreenManager(ctx: Context, private val config: Config) {
    private val pm = ctx.getSystemService(PowerManager::class.java)
    private val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(ctx, AdminReceiver::class.java)
    private val h = Handler(Looper.getMainLooper())
    private val offRunnable = Runnable { turnOff() }
    private var blackout = false

    /** When the screen last went off: the camera sees the room light change, so motion is ignored briefly. */
    var lastOffAt = 0L
        private set

    val hasAdmin: Boolean get() = dpm.isAdminActive(admin)
    val isOn: Boolean get() = pm.isInteractive && !blackout

    /** A touch or a motion event. */
    fun userActivity() {
        if (!isOn) turnOn() else reschedule()
    }

    fun reschedule() {
        h.removeCallbacks(offRunnable)
        val t = config.screenTimeout
        if (t > 0) h.postDelayed(offRunnable, t * 1000L)
    }

    fun turnOn() {
        if (blackout) {
            blackout = false
            Kiosk.ui?.setBlackout(false)
        }
        if (!pm.isInteractive) {
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "spkiosk:wake"
            )
            wl.acquire(5000)
            Kiosk.bringToFront()
        }
        reschedule()
        notifyChanged()
    }

    fun turnOff() {
        h.removeCallbacks(offRunnable)
        if (Kiosk.paused) return
        lastOffAt = SystemClock.elapsedRealtime()
        if (hasAdmin) {
            try {
                dpm.lockNow()
            } catch (e: SecurityException) {
                Log.w(Kiosk.TAG, "lockNow failed, using blackout", e)
                setBlackout()
            }
        } else {
            setBlackout()
        }
        notifyChanged()
    }

    private fun setBlackout() {
        blackout = true
        Kiosk.ui?.setBlackout(true)
    }

    /** System broadcasts (power button, our own lockNow/wakelock). */
    fun onScreenOn() {
        reschedule()
        notifyChanged()
        Kiosk.app.scheduleForegroundCheck(1500)
    }

    fun onScreenOff() {
        h.removeCallbacks(offRunnable)
        notifyChanged()
    }

    private fun notifyChanged() {
        h.postDelayed({ Kiosk.mqtt.publishState("screen", if (isOn) "ON" else "OFF") }, 300)
    }
}
