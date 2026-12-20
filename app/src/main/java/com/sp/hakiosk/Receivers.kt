package com.sp.hakiosk

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the service and the kiosk at boot (and after an app update). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        KioskService.start(ctx)
        ctx.startActivity(Intent(ctx, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Device admin, used only for DevicePolicyManager.lockNow() (screen off). */
class AdminReceiver : DeviceAdminReceiver()
