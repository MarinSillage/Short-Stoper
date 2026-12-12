package com.shortstoper.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Wakes the process after boot, quick boot (Xiaomi MIUI/HyperOS) or an app
 * update so the accessibility service re-connects on OEM ROMs that do not
 * reliably rebind it on their own. Starting the foreground service also
 * restores the persistent notification that keeps the OEM process killer at
 * bay.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        if (action == PermissionWatchdog.ACTION_CHECK) {
            // Runs the check and re-arms the next alarm of the chain.
            PermissionWatchdog.onAlarm(context)
            return
        }

        val relevant = action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!relevant) return

        // Re-arm the watchdog and re-check immediately: notifications do not
        // survive a reboot, so repost regardless of the previous state.
        PermissionWatchdog.schedule(context)
        PermissionWatchdog.runCheck(context, force = true)

        if (!BlockerService.isProtectionEnabled(context) ||
            !BlockerService.isAccessibilityServiceEnabled(context)
        ) return

        try {
            val service = Intent(context, BlockerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(service)
            } else {
                context.startService(service)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "boot receiver failed to start service", t)
        }
    }

    private companion object {
        const val TAG = "ShortStoper"
    }
}
