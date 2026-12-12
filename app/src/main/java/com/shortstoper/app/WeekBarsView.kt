package com.shortstoper.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Seven vertical bars, one per day, today last and highlighted with the brand
 * gradient. Values are durations in milliseconds; only today's value is
 * written above its bar, to keep the chart quiet.
 */
class WeekBarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var values: List<Long> = emptyList()
    private var labels: List<String> = emptyList()
    private var todayText: String = ""

    private val density = resources.displayMetrics.density
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.surface_stroke)
    }
    private val todayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_muted)
        textSize = 12f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.text_primary)
        textSize = 12f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val rect = RectF()

    fun setData(values: List<Long>, labels: List<String>, todayText: String) {
        this.values = values
        this.labels = labels
        this.todayText = todayText
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return

        val labelSpace = 22f * density
        val valueSpace = 20f * density
        val chartTop = valueSpace
        val chartBottom = height - labelSpace
        val chartHeight = chartBottom - chartTop
        val slot = width.toFloat() / values.size
        val barWidth = minOf(slot * 0.46f, 26f * density)
        val radius = 6f * density
        val minBar = 4f * density
        val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1L

        todayPaint.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            context.getColor(R.color.accent), context.getColor(R.color.primary),
            Shader.TileMode.CLAMP
        )

        values.forEachIndexed { i, value ->
            val cx = slot * i + slot / 2
            val h = maxOf(chartHeight * value / max, minBar)
            rect.set(cx - barWidth / 2, chartBottom - h, cx + barWidth / 2, chartBottom)
            val isToday = i == values.lastIndex
            canvas.drawRoundRect(rect, radius, radius, if (isToday) todayPaint else barPaint)
            labels.getOrNull(i)?.let {
                canvas.drawText(it, cx, height - 4f * density, labelPaint)
            }
            if (isToday && todayText.isNotEmpty()) {
                canvas.drawText(todayText, cx, rect.top - 6f * density, valuePaint)
            }
        }
    }
}
