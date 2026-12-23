package com.multivpn.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.multivpn.app.R
import com.multivpn.app.network.ConnectionTrackerHolder
import kotlinx.coroutines.delay
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

private const val MAX_TRAFFIC_SAMPLES = 60
private const val TRAFFIC_REFRESH_MS = 500L

/**
 * Compact live Download/Upload speed graph. Draws smoothed area lines from
 * ConnectionTracker totals, sampled every 500 ms.
 */
@Composable
fun TrafficChart(modifier: Modifier = Modifier) {
    val downSamples = remember { mutableStateListOf<Float>() }
    val upSamples = remember { mutableStateListOf<Float>() }
    var currentDown by remember { mutableStateOf(0f) }
    var currentUp by remember { mutableStateOf(0f) }
    var scaleMax by remember { mutableStateOf(1024f) }

    LaunchedEffect(Unit) {
        var lastTx = -1L
        var lastRx = -1L
        var lastTime = 0L
        while (true) {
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
                currentDown = 0f
                currentUp = 0f
                pushSample(downSamples, 0f)
                pushSample(upSamples, 0f)
            } else {
                val (tx, rx) = totals
                if (lastTx < 0L || lastRx < 0L || tx < lastTx || rx < lastRx || lastTime == 0L) {
                    lastTx = tx
                    lastRx = rx
                    lastTime = now
                    currentDown = 0f
                    currentUp = 0f
                    pushSample(downSamples, 0f)
                    pushSample(upSamples, 0f)
                } else {
                    val dt = ((now - lastTime).coerceAtLeast(100L)) / 1000f
                    currentDown = ((rx - lastRx) / dt).coerceAtLeast(0f)
                    currentUp = ((tx - lastTx) / dt).coerceAtLeast(0f)
                    lastTx = tx
                    lastRx = rx
                    lastTime = now
                    pushSample(downSamples, currentDown)
                    pushSample(upSamples, currentUp)
                }
            }
            val observed = max(
                downSamples.maxOrNull() ?: 0f,
                upSamples.maxOrNull() ?: 0f
            )
            scaleMax = niceCeil(max(observed, 1024f))
            delay(TRAFFIC_REFRESH_MS)
        }
    }

    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val downColor = MaterialTheme.colorScheme.primary
    val upColor = MaterialTheme.colorScheme.tertiary
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val idleLabel = stringResource(R.string.graph_idle)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(156.dp)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        drawRoundRect(
            color = surfaceColor,
            cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
        )

        val padLeft = 14.dp.toPx()
        val padRight = 14.dp.toPx()
        val padTop = 36.dp.toPx()
        val padBottom = 20.dp.toPx()
        val left = padLeft
        val right = w - padRight
        val top = padTop
        val bottom = h - padBottom
        val chartWidth = right - left
        val chartHeight = bottom - top

        for (i in 0..4) {
            val y = top + chartHeight * i / 4f
            drawLine(
                color = gridColor,
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx()
            )
        }
        for (i in 0..6) {
            val x = left + chartWidth * i / 6f
            drawLine(
                color = gridColor,
                start = Offset(x, top),
                end = Offset(x, bottom),
                strokeWidth = 1.dp.toPx()
            )
        }

        val native = drawContext.canvas.nativeCanvas
        val labelSize = 12.sp.toPx()
        val smallSize = 10.5.sp.toPx()
        val downPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = downColor.toArgb()
            textSize = labelSize
        }
        val upPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = upColor.toArgb()
            textSize = labelSize
        }
        val mutedPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor.toArgb()
            textSize = smallSize
        }

        val downText = "↓ ${formatSpeed(currentDown)}"
        val upText = "↑ ${formatSpeed(currentUp)}"
        native.drawText(downText, left, 22.dp.toPx(), downPaint)
        val downWidth = downPaint.measureText(downText)
        native.drawText(upText, left + downWidth + 14.dp.toPx(), 22.dp.toPx(), upPaint)
        val scaleText = formatSpeed(scaleMax)
        native.drawText(scaleText, right - mutedPaint.measureText(scaleText), 22.dp.toPx(), mutedPaint)

        if (downSamples.size < 2) {
            val idleWidth = mutedPaint.measureText(idleLabel)
            native.drawText(idleLabel, (w - idleWidth) / 2f, (top + bottom) / 2f, mutedPaint)
            return@Canvas
        }

        fun valueToY(value: Float): Float =
            bottom - (value / scaleMax).coerceIn(0f, 1f) * chartHeight

        fun buildLine(samples: List<Float>): Path {
            val path = Path()
            val step = chartWidth / (MAX_TRAFFIC_SAMPLES - 1).toFloat()
            val startIndex = MAX_TRAFFIC_SAMPLES - samples.size
            var prevX = left
            var prevY = bottom
            samples.forEachIndexed { index, value ->
                val x = left + (startIndex + index) * step
                val y = valueToY(value)
                if (index == 0) {
                    path.moveTo(x, y)
                } else {
                    val midX = (prevX + x) / 2f
                    path.cubicTo(midX, prevY, midX, y, x, y)
                }
                prevX = x
                prevY = y
            }
            return path
        }

        fun areaPath(line: Path, samples: List<Float>): Path {
            val area = Path()
            area.addPath(line)
            val step = chartWidth / (MAX_TRAFFIC_SAMPLES - 1).toFloat()
            val startIndex = MAX_TRAFFIC_SAMPLES - samples.size
            area.lineTo(left + (startIndex + samples.size - 1) * step, bottom)
            area.lineTo(left + startIndex * step, bottom)
            area.close()
            return area
        }

        val downPath = buildLine(downSamples)
        val upPath = buildLine(upSamples)
        drawPath(
            path = areaPath(upPath, upSamples),
            brush = Brush.verticalGradient(
                colors = listOf(upColor.copy(alpha = 0.28f), Color.Transparent),
                startY = top,
                endY = bottom
            )
        )
        drawPath(
            path = areaPath(downPath, downSamples),
            brush = Brush.verticalGradient(
                colors = listOf(downColor.copy(alpha = 0.32f), Color.Transparent),
                startY = top,
                endY = bottom
            )
        )
        val lineStroke = Stroke(
            width = 2.4.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        drawPath(path = upPath, color = upColor, style = lineStroke)
        drawPath(path = downPath, color = downColor, style = lineStroke)

        drawCircle(
            color = upColor,
            radius = 3.2.dp.toPx(),
            center = Offset(right, valueToY(upSamples.last()))
        )
        drawCircle(
            color = downColor,
            radius = 3.2.dp.toPx(),
            center = Offset(right, valueToY(downSamples.last()))
        )

        val allZero = downSamples.all { it == 0f } && upSamples.all { it == 0f }
        if (allZero) {
            val idleWidth = mutedPaint.measureText(idleLabel)
            native.drawText(idleLabel, (w - idleWidth) / 2f, (top + bottom) / 2f, mutedPaint)
        }
    }
}

private fun pushSample(samples: MutableList<Float>, value: Float) {
    samples.add(value)
    while (samples.size > MAX_TRAFFIC_SAMPLES) samples.removeAt(0)
}

private fun niceCeil(value: Float): Float {
    if (value <= 0f) return 1f
    val exponent = log10(value.toDouble()).toInt()
    val base = 10.0.pow(exponent)
    val fraction = value / base
    val nice = when {
        fraction <= 1.0 -> 1.0
        fraction <= 2.0 -> 2.0
        fraction <= 5.0 -> 5.0
        else -> 10.0
    }
    return (nice * base).toFloat()
}

fun formatSpeed(bytesPerSec: Float): String {
    val value = bytesPerSec.toDouble()
    return when {
        value < 1024 -> "${value.toInt()} B/s"
        value < 1024 * 1024 -> String.format("%.1f KB/s", value / 1024)
        value < 1024 * 1024 * 1024 -> String.format("%.1f MB/s", value / (1024 * 1024))
        else -> String.format("%.1f GB/s", value / (1024 * 1024 * 1024))
    }
}
