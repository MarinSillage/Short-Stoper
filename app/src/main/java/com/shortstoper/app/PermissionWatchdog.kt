package com.shortstoper.app

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * Periodically verifies the settings the blocker depends on and posts one
 * high-priority notification when any of them is missing. The check is
 * driven by AlarmManager through [BootReceiver], so it also runs when the app
 * is not open — including when the accessibility service itself has been
 * disabled and can no longer react on its own.
 */
object PermissionWatchdog {

    /** Broadcast action handled by BootReceiver to run a permission check. */
    const val ACTION_CHECK = "com.shortstoper.app.action.CHECK_PERMISSIONS"

    private const val TAG = "ShortStoper"
    private const val PREFS_NAME = "short_stoper_prefs"
    private const val KEY_LAST_MISSING = "watchdog_last_missing"
    private const val CHANNEL_ID = "warnings"
    private const val NOTIFICATION_ID = 2
    private const val CHECK_INTERVAL_MS = 4 * 60 * 60 * 1000L

    private data class Missing(val label: String, val fix: String)

    /** Schedules the repeating background check (idempotent). */
    fun schedule(context: Context) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pending = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, BootReceiver::class.java).setAction(ACTION_CHECK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                CHECK_INTERVAL_MS,
                CHECK_INTERVAL_MS,
                pending
            )
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog schedule failed", t)
        }
    }

    /**
     * Posts or removes the warning notification. [force] reposts even when the
     * missing-permissions set did not change (used after boot, when Android has
     * dropped the previous notification).
     */
    fun runCheck(context: Context, force: Boolean) {
        val missing = collectMissing(context)
        val key = missing.joinToString("|") { it.label }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!force && prefs.getString(KEY_LAST_MISSING, "").orEmpty() == key) return
        prefs.edit().putString(KEY_LAST_MISSING, key).apply()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (missing.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }

        createChannel(context, manager)
        val lines = missing.joinToString("\n") { "• ${it.label}: ${it.fix}" }
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_stat_protect)
            .setContentTitle(context.getString(R.string.watchdog_title))
            .setContentText(missing.joinToString(", ") { it.label })
            .setStyle(Notification.BigTextStyle().bigText(lines))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_ERROR)
            .setPriority(Notification.PRIORITY_HIGH)
            .setContentIntent(contentIntent)
            .build()

        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog notification failed", t)
        }
    }

    private fun collectMissing(context: Context): List<Missing> {
        // Protection OFF is an intentional user choice, not a lost permission.
        if (!BlockerService.isProtectionEnabled(context)) return emptyList()

        val out = mutableListOf<Missing>()

        if (!BlockerService.isAccessibilityServiceEnabled(context)) {
            out += Missing(
                context.getString(R.string.wd_accessibility),
                context.getString(R.string.wd_fix_accessibility)
            )
        }

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
            out += Missing(
                context.getString(R.string.wd_battery),
                context.getString(R.string.wd_fix_battery)
            )
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!notificationManager.areNotificationsEnabled()) {
            out += Missing(
                context.getString(R.string.wd_notifications),
                context.getString(R.string.wd_fix_notifications)
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            out += Missing(
                context.getString(R.string.wd_post_notifications),
                context.getString(R.string.wd_fix_notifications)
            )
        }

        return out
    }

    private fun createChannel(context: Context, manager: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.watchdog_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.watchdog_channel_name)
        }
        manager.createNotificationChannel(channel)
    }
}
