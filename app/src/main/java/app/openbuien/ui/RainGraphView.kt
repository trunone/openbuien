package app.openbuien.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import app.openbuien.R
import app.openbuien.data.NowcastPoint
import java.time.Instant
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Filled line chart for the 2 hour precipitation nowcast (mm/hour). */
class RainGraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var points: List<NowcastPoint> = emptyList()
    private var now: Instant = Instant.now()
    private val density = resources.displayMetrics.density

    private val unitLabel: String = context.getString(R.string.chart_unit_mm_h)
    private val noDataLabel: String = context.getString(R.string.chart_no_data)
    private val nowLabel: String = context.getString(R.string.chart_now)
    private val plus2hLabel: String = context.getString(R.string.chart_plus_2h)

    private fun dp(v: Float): Float = v * density

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1565C0")
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E3EAF3")
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }
    private val nowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C9D8EA")
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5A6B82")
        textSize = dp(11f)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5A6B82")
        textSize = dp(13f)
        textAlign = Paint.Align.CENTER
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1565C0")
        style = Paint.Style.FILL
    }

    fun setData(points: List<NowcastPoint>, now: Instant) {
        this.points = points
        this.now = now
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val left = dp(34f)
        val right = w - dp(12f)
        val top = dp(18f)
        val bottom = h - dp(24f)
        val chartW = right - left
        val chartH = bottom - top

        if (points.size < 2) {
            canvas.drawText(noDataLabel, w / 2f, h / 2f, emptyPaint)
            return
        }

        val nowMs = now.toEpochMilli()
        val offsets = points.map { (it.time.toEpochMilli() - nowMs) / 60_000.0 }
        val minOffset = max(-10.0, min(0.0, offsets.minOrNull() ?: 0.0))
        val maxOffset = 120.0
        val span = maxOffset - minOffset

        fun xFor(minute: Double): Float =
            left + (((minute - minOffset) / span) * chartW).toFloat()

        val peak = points.maxOf { it.rate }
        val yMax = max(4.0, ceil(peak * 1.2 / 2.0) * 2.0)
        fun yFor(rate: Double): Float =
            bottom - ((rate / yMax) * chartH).toFloat().coerceIn(0f, chartH)

        // Horizontal grid and y axis labels (0, 25%, 50%, 75%, 100% of yMax).
        textPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..4) {
            val value = yMax * i / 4.0
            val y = yFor(value)
            canvas.drawLine(left, y, right, y, gridPaint)
            val label = when {
                value == value.toInt().toDouble() -> value.toInt().toString()
                else -> String.format(Locale.getDefault(), "%.1f", value)
            }
            canvas.drawText(label, left - dp(6f), y + dp(4f), textPaint)
        }
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(unitLabel, left, dp(11f), textPaint)

        // Subtle vertical line at "now".
        canvas.drawLine(xFor(0.0), top, xFor(0.0), bottom, nowLinePaint)

        // X labels.
        val xLabels = listOf(0.0 to nowLabel, 30.0 to "+30", 60.0 to "+60", 90.0 to "+90", 120.0 to plus2hLabel)
        for ((minute, label) in xLabels) {
            val x = xFor(minute)
            textPaint.textAlign = when (minute) {
                0.0 -> Paint.Align.LEFT
                120.0 -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            val drawX = when (minute) {
                0.0 -> max(left, x - dp(2f))
                120.0 -> min(right + dp(10f), x)
                else -> x
            }
            canvas.drawText(label, drawX, h - dp(6f), textPaint)
        }

        // Clip the series to the chart rectangle (except the line caps slightly outside).
        canvas.save()
        canvas.clipRect(left - dp(2f), top - dp(2f), right + dp(2f), bottom + dp(3f))

        // Filled area.
        val fill = Path()
        val firstX = xFor(offsets.first())
        fill.moveTo(firstX, bottom)
        for (i in points.indices) {
            fill.lineTo(xFor(offsets[i]), yFor(points[i].rate))
        }
        fill.lineTo(xFor(offsets.last()), bottom)
        fill.close()
        fillPaint.shader = LinearGradient(
            0f, top, 0f, bottom,
            Color.argb(170, 111, 177, 247),
            Color.argb(16, 21, 101, 192),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fill, fillPaint)

        // Line.
        val line = Path()
        for (i in points.indices) {
            val x = xFor(offsets[i])
            val y = yFor(points[i].rate)
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        canvas.drawPath(line, linePaint)

        // Small dots on the data points.
        val radius = dp(2.1f)
        for (i in points.indices) {
            canvas.drawCircle(xFor(offsets[i]), yFor(points[i].rate), radius, dotPaint)
        }
        canvas.restore()
    }
}
