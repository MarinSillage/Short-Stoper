package com.shortstoper.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.util.Calendar

/**
 * Daily time spent in the short-form apps, read from Android's own usage
 * events (the same source as Digital Wellbeing). Everything is computed on the
 * device; nothing is stored or sent.
 */
object UsageStatsRepository {

    data class WatchedApp(val label: String, val packages: Set<String>)

    val WATCHED_APPS = listOf(
        WatchedApp("YouTube", setOf("com.google.android.youtube")),
        WatchedApp("Instagram", setOf("com.instagram.android")),
        WatchedApp("TikTok", setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
        WatchedApp("Snapchat", setOf("com.snapchat.android")),
        WatchedApp("Facebook", setOf("com.facebook.katana", "com.facebook.lite"))
    )

    private val LABEL_BY_PACKAGE: Map<String, String> =
        WATCHED_APPS.flatMap { app -> app.packages.map { it to app.label } }.toMap()

    /** A session longer than this is treated as a missing "paused" event. */
    private const val MAX_SESSION_MS = 8 * 60 * 60 * 1000L

    /** Time per app label (ms) for one calendar day. */
    data class DayUsage(val dayStart: Long, val perApp: Map<String, Long>) {
        val total: Long get() = perApp.values.sum()
    }

    /** True once the user has granted "Usage access" to the app. */
    fun hasAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * The last [days] calendar days, oldest first. The last entry is today,
     * counted until now.
     */
    fun lastDays(context: Context, days: Int): List<DayUsage> {
        val now = System.currentTimeMillis()
        val todayStart = startOfDay(now)
        val dayStarts = LongArray(days) { addDays(todayStart, it - (days - 1)) }
        val totals = Array(days) { HashMap<String, Long>() }

        fun addSpan(label: String, start: Long, end: Long) {
            if (end <= start || end - start > MAX_SESSION_MS) return
            for (i in 0 until days) {
                val dayEnd = if (i + 1 < days) dayStarts[i + 1] else now
                val s = maxOf(start, dayStarts[i])
                val e = minOf(end, dayEnd)
                if (e > s) totals[i][label] = (totals[i][label] ?: 0L) + (e - s)
            }
        }

        try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val events = manager.queryEvents(dayStarts[0], now)
            // Keyed by activity, not by app: switching screens inside an app can
            // report the next "resumed" before the previous "paused".
            val openSince = HashMap<String, Long>()
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                val label = LABEL_BY_PACKAGE[pkg] ?: continue
                val key = pkg + "/" + (event.className ?: "")
                when (event.eventType) {
                    EVENT_RESUMED -> openSince[key] = event.timeStamp
                    EVENT_PAUSED -> {
                        val start = openSince.remove(key) ?: continue
                        addSpan(label, start, event.timeStamp)
                    }
                }
            }
            // Apps still on screen right now.
            for ((key, start) in openSince) {
                val label = LABEL_BY_PACKAGE[key.substringBefore('/')] ?: continue
                addSpan(label, start, now)
            }
        } catch (_: Throwable) {
            // No access or no data: report zeros rather than crash.
        }

        return List(days) { DayUsage(dayStarts[it], totals[it]) }
    }

    // ACTIVITY_RESUMED / ACTIVITY_PAUSED (same values as the older
    // MOVE_TO_FOREGROUND / MOVE_TO_BACKGROUND, which work on every API level).
    private const val EVENT_RESUMED = 1
    private const val EVENT_PAUSED = 2

    private fun startOfDay(time: Long): Long = Calendar.getInstance().run {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        timeInMillis
    }

    private fun addDays(dayStart: Long, days: Int): Long = Calendar.getInstance().run {
        timeInMillis = dayStart
        add(Calendar.DAY_OF_YEAR, days)
        timeInMillis
    }
}
