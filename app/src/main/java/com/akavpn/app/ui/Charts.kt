package com.akavpn.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.Formatter
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.akavpn.app.R
import com.akavpn.app.data.DayUsage
import com.akavpn.app.vpn.Speed
import com.akavpn.app.vpn.VpnController
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle

/** What both charts share: received is always blue and sent always amber, whatever the app's color theme. */
abstract class ChartView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    protected val density = resources.displayMetrics.density
    protected val rxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.chart_received) }
    protected val txPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.chart_sent) }
    protected val grid = Paint().apply { color = ContextCompat.getColor(context, R.color.divider); strokeWidth = density }
    @Suppress("DEPRECATION")
    protected val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        textSize = 11 * resources.displayMetrics.scaledDensity
        typeface = ResourcesCompat.getFont(context, R.font.lexend_regular)
    }
    protected val top get() = label.textSize + 6 * density
    protected fun size(bytes: Long): String = Formatter.formatShortFileSize(context, bytes)
}

/** Download and upload speed over the last minute, newest at the right. */
class SpeedGraphView(context: Context, attrs: AttributeSet? = null) : ChartView(context, attrs) {
    private var speeds: List<Speed> = emptyList()
    private val path = Path()

    init {
        for (p in listOf(rxPaint, txPaint)) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2 * density
            p.strokeJoin = Paint.Join.ROUND
        }
    }

    fun show(values: List<Speed>) {
        if (values == speeds) return
        speeds = values
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bottom = height - 2 * density
        val max = speeds.maxOfOrNull { maxOf(it.rx, it.tx) } ?: 0
        val scale = max.coerceAtLeast(1024)
        canvas.drawLine(0f, top, width.toFloat(), top, grid)
        canvas.drawLine(0f, bottom, width.toFloat(), bottom, grid)
        canvas.drawText(context.getString(R.string.speed_value, size(scale)), 0f, top - 4 * density, label)
        if (speeds.size < 2) return
        val step = width.toFloat() / (VpnController.SPEED_SAMPLES - 1)
        fun line(paint: Paint, value: (Speed) -> Long) {
            path.rewind()
            speeds.forEachIndexed { i, s ->
                val x = width - (speeds.lastIndex - i) * step
                val y = bottom - (bottom - top) * value(s) / scale
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, paint)
        }
        line(txPaint) { it.tx }
        line(rxPaint) { it.rx }
    }
}

/** One bar per day: received at the bottom, sent on top. Touch a bar to pick that day. */
class UsageChartView(context: Context, attrs: AttributeSet? = null) : ChartView(context, attrs) {
    private var days: List<DayUsage> = emptyList()
    private var selected = -1
    private val clip = Path()
    private val rect = RectF()
    private val dim = Paint().apply { color = ContextCompat.getColor(context, R.color.surface_chip) }
    var onPick: ((DayUsage) -> Unit)? = null

    fun show(values: List<DayUsage>, pick: Int) {
        days = values
        selected = pick
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (days.isEmpty()) return
        val bottom = height - label.textSize - 8 * density
        val max = days.maxOf { it.total }.coerceAtLeast(1)
        val slot = width.toFloat() / days.size
        val bar = (slot - 2 * density).coerceIn(2 * density, 24 * density)
        if (selected in days.indices) canvas.drawRect(selected * slot, top, (selected + 1) * slot, bottom, dim)
        canvas.drawLine(0f, top, width.toFloat(), top, grid)
        canvas.drawLine(0f, bottom, width.toFloat(), bottom, grid)
        if (days.any { it.total > 0 }) canvas.drawText(size(max), 0f, top - 4 * density, label)
        days.forEachIndexed { i, d ->
            if (d.total <= 0) return@forEachIndexed
            val left = i * slot + (slot - bar) / 2
            val full = ((bottom - top) * d.total / max).coerceAtLeast(2 * density)
            val rx = full * d.rx / d.total
            // Rounded at the top only; a small gap separates the two parts.
            val r = minOf(4 * density, bar / 2, full)
            rect.set(left, bottom - full, left + bar, bottom + r)
            clip.rewind()
            clip.addRoundRect(rect, r, r, Path.Direction.CW)
            canvas.save()
            canvas.clipRect(left, bottom - full, left + bar, bottom)
            canvas.clipPath(clip)
            canvas.drawRect(left, bottom - rx, left + bar, bottom, rxPaint)
            val gap = if (rx > 3 * density && full - rx > 3 * density) 2 * density else 0f
            canvas.drawRect(left, bottom - full, left + bar, bottom - rx - gap, txPaint)
            canvas.restore()
        }
        val format = DateTimeFormatter.ofPattern("d MMM", resources.configuration.locales[0]).withDecimalStyle(DecimalStyle.of(resources.configuration.locales[0]))
        label.textAlign = Paint.Align.LEFT
        canvas.drawText(days.first().day.format(format), 0f, height - 4 * density, label)
        label.textAlign = Paint.Align.RIGHT
        canvas.drawText(days.last().day.format(format), width.toFloat(), height - 4 * density, label)
        label.textAlign = Paint.Align.LEFT
    }

    @SuppressLint("ClickableViewAccessibility") // The same numbers are in the list below the chart.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (days.isEmpty()) return false
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            selected = (event.x / width * days.size).toInt().coerceIn(days.indices)
            invalidate()
            onPick?.invoke(days[selected])
        }
        return true
    }
}
