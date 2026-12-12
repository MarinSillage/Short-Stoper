package com.shortstoper.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The statistics page (second page of the main screen): today's time in the
 * short-form apps, a per-app breakdown and the last seven days.
 */
class StatsPage(private val activity: Activity) {

    private val total: TextView = activity.findViewById(R.id.txt_stats_total)
    private val average: TextView = activity.findViewById(R.id.txt_stats_average)
    private val accessCard: View = activity.findViewById(R.id.stats_access_card)
    private val content: View = activity.findViewById(R.id.stats_content)
    private val appList: LinearLayout = activity.findViewById(R.id.stats_app_list)
    private val weekBars: WeekBarsView = activity.findViewById(R.id.week_bars)

    @Volatile
    private var loading = false

    init {
        activity.findViewById<Button>(R.id.btn_usage_access).setOnClickListener {
            openUsageAccessSettings()
        }
    }

    /** Reloads the numbers off the main thread, then redraws the page. */
    fun refresh() {
        if (!UsageStatsRepository.hasAccess(activity)) {
            accessCard.visibility = View.VISIBLE
            content.visibility = View.GONE
            total.text = formatDuration(0L)
            average.text = ""
            return
        }
        accessCard.visibility = View.GONE
        content.visibility = View.VISIBLE
        if (loading) return
        loading = true
        Thread {
            val days = UsageStatsRepository.lastDays(activity, DAYS)
            activity.runOnUiThread {
                loading = false
                if (!activity.isFinishing) render(days)
            }
        }.start()
    }

    private fun render(days: List<UsageStatsRepository.DayUsage>) {
        val today = days.last()
        total.text = formatDuration(today.total)
        val avg = days.map { it.total }.average().toLong()
        average.text = activity.getString(R.string.stats_average, formatDuration(avg))

        appList.removeAllViews()
        val rows = UsageStatsRepository.WATCHED_APPS
            .map { it.label to (today.perApp[it.label] ?: 0L) }
            .sortedByDescending { it.second }
        val max = rows.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1L
        rows.forEach { (label, ms) -> appList.addView(appRow(label, ms, max)) }

        val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val labels = days.map { day ->
            dayFormat.format(Date(day.dayStart)).take(1).uppercase(Locale.getDefault())
        }
        weekBars.setData(days.map { it.total }, labels, formatDuration(today.total))
    }

    private fun appRow(label: String, ms: Long, max: Long): View {
        val density = activity.resources.displayMetrics.density
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
        }
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line.addView(TextView(activity).apply {
            text = label
            textSize = 15f
            setTextColor(activity.getColor(R.color.text_primary))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        line.addView(TextView(activity).apply {
            text = formatDuration(ms)
            textSize = 15f
            setTextColor(activity.getColor(if (ms > 0) R.color.text_primary else R.color.text_muted))
        })
        row.addView(line)

        // Bar: a rounded track with a gradient fill, proportional to the
        // busiest app of the day.
        val track = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.stats_bar_track)
        }
        val filled = (ms.toFloat() / max).coerceIn(0f, 1f)
        track.addView(View(activity).apply {
            setBackgroundResource(R.drawable.stats_bar_fill)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, filled))
        track.addView(View(activity), LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1f - filled
        ))
        row.addView(track, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, (6 * density).toInt()
        ).apply { topMargin = (8 * density).toInt() })
        return row
    }

    private fun formatDuration(ms: Long): String {
        val minutes = ms / 60_000L
        val hours = minutes / 60
        return if (hours > 0) {
            activity.getString(R.string.duration_hm, hours, minutes % 60)
        } else {
            activity.getString(R.string.duration_m, minutes)
        }
    }

    private fun openUsageAccessSettings() {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .setData(Uri.parse("package:" + activity.packageName))
        try {
            activity.startActivity(direct)
            return
        } catch (_: Exception) {
            // Some devices only open the full list.
        }
        try {
            activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } catch (_: Exception) {
            // No usage-access screen on this device.
        }
    }

    private companion object {
        const val DAYS = 7
    }
}
