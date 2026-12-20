package com.sp.hakiosk

import android.app.Activity
import android.app.Application
import android.os.Bundle

class KioskApp : Application(), Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val foregroundCheck = Runnable { Kiosk.bringToFrontIfNeeded() }

    val inForeground: Boolean get() = started > 0

    override fun onCreate() {
        super.onCreate()
        Kiosk.init(this)
        registerActivityLifecycleCallbacks(this)
    }

    /** Re-check in a moment whether the kiosk is still in front. */
    fun scheduleForegroundCheck(delayMs: Long = 2000) {
        Kiosk.main.removeCallbacks(foregroundCheck)
        Kiosk.main.postDelayed(foregroundCheck, delayMs)
    }

    override fun onActivityStarted(activity: Activity) {
        started++
    }

    override fun onActivityStopped(activity: Activity) {
        started--
        if (started <= 0) {
            started = 0
            scheduleForegroundCheck()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
