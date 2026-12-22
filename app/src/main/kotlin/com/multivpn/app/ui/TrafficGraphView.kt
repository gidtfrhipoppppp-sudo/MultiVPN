package com.multivpn.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import com.multivpn.app.R
import com.multivpn.app.network.ConnectionTrackerHolder
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Live tunnel throughput chart (download / upload) based on real byte
 * counters from [ConnectionTrackerHolder]. Shows a rolling 30-second window
 * with grid, area fills and current speed readout; stays flat with a hint
 * when no traffic is flowing.
 */
class TrafficGraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val handler = Handler(Looper.getMainLooper())
    private val sampleIntervalMs = 500L
    private val maxSamples = 60

    private val downSamples = ArrayDeque<Float>()
    private val upSamples = ArrayDeque<Float>()
    private var lastTx: Long = -1L
    private var lastRx: Long = -1L
    private var lastTime: Long = 0L
    private var currentDown: Float = 0f
    private var currentUp: Float = 0f
    private var scaleMax: Float = 1024f

    private val density = resources.displayMetrics.density
    private val cornerRadius = 16f * density
    private val clipRect = RectF()
    private val clipPath = Path()
    private val pathDown = Path()
    private val pathUp = Path()
    private val areaDown = Path()
    private val areaUp = Path()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E2B40")
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val downPaint = strokePaint("#38BDF8", 2.4f)
    private val upPaint = strokePaint("#34D399", 2.4f)
    private val downFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val upFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = 12f * resources.displayMetrics.scaledDensity
    }
    private val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 10.5f * resources.displayMetrics.scaledDensity
    }
    private val downLegendPaint = Paint(labelPaint).apply { color = Color.parseColor("#38BDF8") }
    private val upLegendPaint = Paint(labelPaint).apply { color = Color.parseColor("#34D399") }
    private val dotDown = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val dotUp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#34D399")
        style = Paint.Style.FILL
    }

    private fun strokePaint(colorHex: String, widthDp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor(colorHex)
        style = Paint.Style.STROKE
        strokeWidth = widthDp * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val ticker = object : Runnable {
        override fun run() {
            sample()
            invalidate()
            if (isAttachedToWindow) handler.postDelayed(this, sampleIntervalMs)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private fun sample() {
        val now = System.currentTimeMillis()
        val totals = try {
            ConnectionTrackerHolder.tracker.currentTotals()
        } catch (e: Exception) {
            null
        }
        if (totals == null) {
            lastTx = -1L
            lastRx = -1L
            lastTime = now
            pushSample(0f, 0f)
            return
        }
        val (tx, rx) = totals
        if (lastTx < 0L || lastRx < 0L || tx < lastTx || rx < lastRx || lastTime == 0L) {
            lastTx = tx
            lastRx = rx
            lastTime = now
            pushSample(0f, 0f)
            return
        }
        val dt = ((now - lastTime).coerceAtLeast(100L)) / 1000f
        currentDown = ((rx - lastTx) / dt).coerceAtLeast(0f)
        currentUp = ((tx - lastTx) / dt).coerceAtLeast(0f)
        lastTx = tx
        lastRx = rx
        lastTime = now
        pushSample(currentDown, currentUp)
    }

    private fun pushSample(down: Float, up: Float) {
        downSamples.addLast(down)
        upSamples.addLast(up)
        while (downSamples.size > maxSamples) downSamples.removeFirst()
        while (upSamples.size > maxSamples) upSamples.removeFirst()
        val observed = max(
            downSamples.maxOrNull() ?: 0f,
            upSamples.maxOrNull() ?: 0f
        )
        scaleMax = niceCeil(max(observed, 1024f))
    }

    private fun niceCeil(value: Float): Float {
        if (value <= 0f) return 1f
        val exp = log10(value.toDouble()).toInt()
        val base = 10.0.pow(exp)
        val fraction = value / base
        val nice = when {
            fraction <= 1.0 -> 1.0
            fraction <= 2.0 -> 2.0
            fraction <= 5.0 -> 5.0
            else -> 10.0
        }
        return (nice * base).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val w = width.toFloat()
        val h = height.toFloat()
        clipRect.set(0f, 0f, w, h)
        clipPath.reset()
        clipPath.addRoundRect(clipRect, cornerRadius, cornerRadius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        // Background
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#0B1426"), Color.parseColor("#101D33")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val padLeft = 14f * density
        val padRight = 14f * density
        val padTop = 40f * density
        val padBottom = 22f * density
        val chartLeft = padLeft
        val chartRight = w - padRight
        val chartTop = padTop
        val chartBottom = h - padBottom
        val chartWidth = chartRight - chartLeft
        val chartHeight = chartBottom - chartTop

        // Grid: 4 horizontal, 6 vertical
        for (i in 0..4) {
            val y = chartTop + chartHeight * i / 4f
            canvas.drawLine(chartLeft, y, chartRight, y, gridPaint)
        }
        for (i in 0..6) {
            val x = chartLeft + chartWidth * i / 6f
            canvas.drawLine(x, chartTop, x, chartBottom, gridPaint)
        }

        // Legend and current speed
        val downLabel = "↓ ${formatSpeed(currentDown)}"
        val upLabel = "↑ ${formatSpeed(currentUp)}"
        canvas.drawText(downLabel, padLeft, 20f * density, downLegendPaint)
        val downWidth = downLegendPaint.measureText(downLabel)
        canvas.drawText(upLabel, padLeft + downWidth + 14f * density, 20f * density, upLegendPaint)
        val scaleText = formatSpeed(scaleMax)
        val scaleWidth = mutedPaint.measureText(scaleText)
        canvas.drawText(scaleText, w - padRight - scaleWidth, 20f * density, mutedPaint)
        canvas.drawText("0", w - padRight - mutedPaint.measureText("0"), chartBottom + 14f * density, mutedPaint)

        if (downSamples.size < 2) {
            val idle = context.getString(R.string.graph_idle)
            val idleWidth = mutedPaint.measureText(idle)
            canvas.drawText(idle, (w - idleWidth) / 2f, (chartTop + chartBottom) / 2f, mutedPaint)
            canvas.restore()
            return
        }

        buildSeriesPath(downSamples, chartLeft, chartTop, chartBottom, chartWidth, chartHeight, pathDown, areaDown)
        buildSeriesPath(upSamples, chartLeft, chartTop, chartBottom, chartWidth, chartHeight, pathUp, areaUp)

        downFill.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            intArrayOf(Color.parseColor("#6638BDF8"), Color.parseColor("#0038BDF8")),
            null,
            Shader.TileMode.CLAMP
        )
        upFill.shader = LinearGradient(
            0f, chartTop, 0f, chartBottom,
            intArrayOf(Color.parseColor("#5534D399"), Color.parseColor("#0034D399")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(areaUp, upFill)
        canvas.drawPath(areaDown, downFill)
        canvas.drawPath(pathUp, upPaint)
        canvas.drawPath(pathDown, downPaint)

        // Rolling "now" markers on the right edge
        val lastX = chartRight
        val lastDownY = valueToY(downSamples.last(), chartBottom, chartHeight)
        val lastUpY = valueToY(upSamples.last(), chartBottom, chartHeight)
        canvas.drawCircle(lastX, lastUpY, 3.2f * density, dotUp)
        canvas.drawCircle(lastX, lastDownY, 3.2f * density, dotDown)

        // Idle hint when everything is zero while tunnel is tracked
        val allZero = downSamples.all { it == 0f } && upSamples.all { it == 0f }
        if (allZero) {
            val idle = context.getString(R.string.graph_idle)
            val idleWidth = mutedPaint.measureText(idle)
            canvas.drawText(idle, (w - idleWidth) / 2f, chartTop + chartHeight / 2f, mutedPaint)
        }

        canvas.restore()
    }

    private fun buildSeriesPath(
        samples: ArrayDeque<Float>,
        left: Float,
        top: Float,
        bottom: Float,
        width: Float,
        height: Float,
        linePath: Path,
        areaPath: Path
    ) {
        val list = samples.toList()
        val step = width / (maxSamples - 1).toFloat()
        val startIndex = maxSamples - list.size
        linePath.reset()
        var prevX = 0f
        var prevY = bottom
        var first = true
        for ((i, value) in list.withIndex()) {
            val x = left + (startIndex + i) * step
            val y = valueToY(value, bottom, height)
            if (first) {
                linePath.moveTo(x, y)
                first = false
            } else {
                val midX = (prevX + x) / 2f
                linePath.cubicTo(midX, prevY, midX, y, x, y)
            }
            prevX = x
            prevY = y
        }
        areaPath.reset()
        areaPath.addPath(linePath)
        areaPath.lineTo(prevX, bottom)
        areaPath.lineTo(left + startIndex * step, bottom)
        areaPath.close()
    }

    private fun valueToY(value: Float, bottom: Float, height: Float): Float {
        val fraction = (value / scaleMax).coerceIn(0f, 1f)
        return bottom - fraction * height
    }

    private fun formatSpeed(bytesPerSec: Float): String {
        val v = bytesPerSec.toDouble()
        return when {
            v < 1024 -> "${v.toInt()} B/s"
            v < 1024 * 1024 -> String.format("%.1f KB/s", v / 1024)
            v < 1024 * 1024 * 1024 -> String.format("%.1f MB/s", v / (1024 * 1024))
            else -> String.format("%.1f GB/s", v / (1024 * 1024 * 1024))
        }
    }
}
