package com.shortstoper.app

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

/**
 * Verifies the settings the blocker depends on and posts one high-priority
 * notification when any of them is missing.
 *
 * The check must also run while the app is closed, which is exactly when OEM
 * ROMs (EMUI/HarmonyOS, MIUI) are most aggressive. It is therefore driven by
 * three independent triggers, so that one of them still gets through when the
 * others are suppressed:
 *  1. The accessibility service posts the alert itself, at once, when Android
 *     unbinds it ([BlockerService.onUnbind]), without waiting for the setting
 *     to be updated.
 *  2. A persisted JobScheduler job every 15 minutes ([WatchdogJobService]).
 *  3. A chain of one-shot `setAndAllowWhileIdle` alarms handled by
 *     [BootReceiver], re-armed after every check.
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
    private const val JOB_ID = 4242

    /**
     * How often the background check runs. A lost permission silently turns
     * the blocker off, so the user must hear about it within minutes, not hours.
     * 15 minutes is also the shortest period JobScheduler accepts.
     */
    private const val CHECK_INTERVAL_MS = 15 * 60 * 1000L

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
     * Arms the background checks (idempotent): the periodic JobScheduler job
     * and the next alarm of the chain.
     */
    fun schedule(context: Context) {
        scheduleJob(context)
        scheduleNextAlarm(context, CHECK_INTERVAL_MS, REQUEST_REPEATING)
    }

    /**
     * Persisted periodic job. JobScheduler is run by the system, not by this
     * process, and survives reboots (setPersisted), so it fires even when the
     * app has been closed for hours.
     */
    private fun scheduleJob(context: Context) {
        try {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (scheduler.allPendingJobs.any { it.id == JOB_ID }) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, WatchdogJobService::class.java))
                .setPeriodic(CHECK_INTERVAL_MS)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog job schedule failed", t)
        }
    }

    /**
     * One alarm of the chain. A one-shot `setAndAllowWhileIdle` is delivered
     * during Doze, unlike `setInexactRepeating`, which EMUI and Doze can defer
     * for hours. The chain is re-armed by [onAlarm].
     */
    private fun scheduleNextAlarm(context: Context, delayMs: Long, requestCode: Int) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            val pending = checkIntent(context, requestCode)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending
                )
            } else {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "watchdog alarm schedule failed", t)
        }
    }

    /**
     * Runs one extra check shortly from now, even if this process dies in the
     * meantime. Used when the accessibility service is being torn down.
     */
    fun scheduleSoonCheck(context: Context, delayMs: Long) {
        scheduleNextAlarm(context, delayMs, REQUEST_ONE_SHOT)
    }

    /** Called by [BootReceiver] when an alarm of the chain fires. */
    fun onAlarm(context: Context) {
        runCheck(context, force = false)
        scheduleNextAlarm(context, CHECK_INTERVAL_MS, REQUEST_REPEATING)
        scheduleJob(context)
    }

    /**
     * Posts or removes the warning notification. The alert is posted when the
     * set of missing permissions changes, and posted again (at most once per
     * [REMIND_INTERVAL_MS]) if the user dismissed it without fixing anything.
     *
     * [force] reposts unconditionally (used after boot, when Android has
     * dropped the previous notification).
     *
     * [assumeAccessibilityOff] is set by the accessibility service while it is
     * being unbound: at that moment Android has not always updated the
     * setting yet, so reading it would wrongly report the service as enabled
     * and no alert would be shown until the app is opened again.
     */
    fun runCheck(context: Context, force: Boolean, assumeAccessibilityOff: Boolean = false) {
        val missing = collectMissing(context, assumeAccessibilityOff)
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

    private fun collectMissing(context: Context, assumeAccessibilityOff: Boolean): List<Missing> {
        // Protection OFF is an intentional user choice, not a lost permission.
        if (!BlockerService.isProtectionEnabled(context)) return emptyList()

        val out = mutableListOf<Missing>()

        if (assumeAccessibilityOff || !BlockerService.isAccessibilityServiceEnabled(context)) {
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
