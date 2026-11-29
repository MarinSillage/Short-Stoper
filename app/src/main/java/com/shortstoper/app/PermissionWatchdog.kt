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
import android.os.SystemClock
import android.util.Log

/**
 * Periodically verifies the settings the blocker depends on and posts one
 * high-priority notification when any of them is missing. The check is
 * driven by AlarmManager through [BootReceiver] every 15 minutes, so it also
 * runs when the app is not open — including when the accessibility service
 * itself has been disabled and can no longer react on its own. The service
 * additionally triggers an immediate check when Android unbinds it.
 */
object PermissionWatchdog {

    /** Broadcast action handled by BootReceiver to run a permission check. */
    const val ACTION_CHECK = "com.shortstoper.app.action.CHECK_PERMISSIONS"

    private const val TAG = "ShortStoper"
    private const val PREFS_NAME = "short_stoper_prefs"
    private const val KEY_LAST_MISSING = "watchdog_last_missing"
    private const val KEY_LAST_POSTED_AT = "watchdog_last_posted_at"
    private const val CHANNEL_ID = "warnings"
    private const val NOTIFICATION_ID = 2

    /**
     * How often the background check runs. A lost permission silently turns
     * the blocker off, so the user must hear about it within minutes, not hours.
     * The check itself is a few cheap system lookups.
     */
    private const val CHECK_INTERVAL_MS = AlarmManager.INTERVAL_FIFTEEN_MINUTES

    /** A dismissed alert comes back at most this often while the problem stays. */
    private const val REMIND_INTERVAL_MS = 60 * 60 * 1000L

    private const val REQUEST_REPEATING = 0
    private const val REQUEST_ONE_SHOT = 1

    private data class Missing(val label: String, val fix: String)

    private fun checkIntent(context: Context, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, BootReceiver::class.java).setAction(ACTION_CHECK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /**
     * Schedules the repeating background check (idempotent). Uses a wakeup
     * alarm so the check also runs while the screen is off; Doze still batches
     * it into maintenance windows, which keeps the battery cost negligible.
     */
    fun schedule(context: Context) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + CHECK_INTERVAL_MS,
                CHECK_INTERVAL_MS,
                checkIntent(context, REQUEST_REPEATING)
            )
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog schedule failed", t)
        }
    }

    /**
     * Runs one extra check shortly from now, even if this process dies in the
     * meantime. Used when the accessibility service is being torn down: at that
     * moment Android may not have updated the setting yet, and the process is
     * often killed right after.
     */
    fun scheduleSoonCheck(context: Context, delayMs: Long) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            val pending = checkIntent(context, REQUEST_ONE_SHOT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending
                )
            } else {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog one-shot schedule failed", t)
        }
    }

    /**
     * Posts or removes the warning notification. The alert is posted when the
     * set of missing permissions changes, and posted again (at most once per
     * [REMIND_INTERVAL_MS]) if the user dismissed it without fixing anything.
     * [force] reposts unconditionally (used after boot, when Android has
     * dropped the previous notification).
     */
    fun runCheck(context: Context, force: Boolean) {
        val missing = collectMissing(context)
        val key = missing.joinToString("|") { it.label }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val changed = prefs.getString(KEY_LAST_MISSING, "").orEmpty() != key
        val remindDue = missing.isNotEmpty() &&
            !isAlertShowing(manager) &&
            now - prefs.getLong(KEY_LAST_POSTED_AT, 0L) >= REMIND_INTERVAL_MS
        if (!force && !changed && !remindDue) return
        prefs.edit().putString(KEY_LAST_MISSING, key).apply()

        if (missing.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        prefs.edit().putLong(KEY_LAST_POSTED_AT, now).apply()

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

    private fun isAlertShowing(manager: NotificationManager): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return try {
            manager.activeNotifications.any { it.id == NOTIFICATION_ID }
        } catch (_: Throwable) {
            false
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
