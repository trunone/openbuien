package app.openbuien.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import app.openbuien.R
import app.openbuien.data.Format
import app.openbuien.data.HourlyPoint
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/** 24 hourly precipitation bars with hour labels and a highlighted current hour. */
class HourlyPrecipChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var hours: List<HourlyPoint> = emptyList()
    private val zone: ZoneId = ZoneId.systemDefault()
    private val density = resources.displayMetrics.density

    private val unitLabel: String = context.getString(R.string.chart_unit_mm_h)
    private val noDataLabel: String = context.getString(R.string.chart_no_hourly_data)

    private fun dp(v: Float): Float = v * density

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5B9BF0")
        style = Paint.Style.FILL
    }
    private val barHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B4DA2")
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E3EAF3")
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
    private val rect = RectF()

    fun setData(hours: List<HourlyPoint>) {
        this.hours = hours
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val left = dp(32f)
        val right = w - dp(8f)
        val top = dp(18f)
        val bottom = h - dp(24f)
        val chartW = right - left
        val chartH = bottom - top
        val n = hours.size

        if (n == 0) {
            canvas.drawText(noDataLabel, w / 2f, h / 2f, emptyPaint)
            return
        }

        val peak = hours.maxOfOrNull { it.precipitationMm } ?: 0.0
        val yMax = max(2.0, ceil(peak * 1.2 * 2.0) / 2.0)

        // Grid and y labels (0, half, max).
        textPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..2) {
            val value = yMax * i / 2.0
            val y = bottom - (value / yMax * chartH).toFloat()
            canvas.drawLine(left, y, right, y, gridPaint)
            val label = if (value == value.toInt().toDouble()) value.toInt().toString()
            else String.format(Locale.getDefault(), "%.1f", value)
            canvas.drawText(label, left - dp(6f), y + dp(4f), textPaint)
        }
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(unitLabel, left, dp(11f), textPaint)

        val slot = chartW / n
        val barWidth = slot * 0.58f

        for (i in hours.indices) {
            val p = hours[i]
            val value = p.precipitationMm.coerceAtLeast(0.0)
            val barH = ((value / yMax) * chartH).toFloat()
            val cx = left + slot * (i + 0.5f)
            val barLeft = cx - barWidth / 2f
            val barRight = cx + barWidth / 2f
            val barTop = bottom - barH
            if (barH > dp(1.2f)) {
                rect.set(barLeft, barTop, barRight, bottom)
                canvas.drawRoundRect(rect, dp(3f), dp(3f), if (i == 0) barHighlightPaint else barPaint)
            }
            // Hour label every 3 hours.
            if (i % 3 == 0) {
                textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(Format.hourLabel(p.time, zone), cx, h - dp(6f), textPaint)
            }
        }
    }
}
