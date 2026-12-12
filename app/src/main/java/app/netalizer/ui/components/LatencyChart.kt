package app.netalizer.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.netalizer.R
import app.netalizer.core.Format

/**
 * Line chart of recent latencies. null = lost packet, drawn as a gap with an error tick at the
 * bottom. Y axis starts at 0 so jitter isn't exaggerated.
 */
@Composable
fun LatencyChart(samples: List<Double?>, modifier: Modifier = Modifier, maxPoints: Int = 60) {
    val points = samples.takeLast(maxPoints)
    val received = points.filterNotNull()
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val lossColor = MaterialTheme.colorScheme.error
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val description = stringResource(
        R.string.latency_chart_desc,
        points.size,
        Format.ms(received.minOrNull()) + " ms",
        Format.ms(received.maxOrNull()) + " ms",
    )

    Canvas(modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = description }) {
        val maxY = (received.maxOrNull() ?: 1.0).let { niceCeil(it * 1.15) }
        val left = 0f
        val bottom = size.height - 4.dp.toPx()
        val top = 8.dp.toPx()
        val h = bottom - top
        val stepX = if (maxPoints > 1) size.width / (maxPoints - 1) else size.width

        // Grid: 0, half, max.
        listOf(0.0, maxY / 2, maxY).forEach { v ->
            val y = bottom - (v / maxY * h).toFloat()
            drawLine(gridColor, Offset(left, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            if (v > 0) drawText(measurer, "${Format.ms(v)} ms", Offset(4.dp.toPx(), y + 2.dp.toPx()), labelStyle)
        }

        val line = Path()
        val fill = Path()
        var segmentStart: Float? = null
        var lastX = 0f
        fun closeFill() {
            segmentStart?.let { sx ->
                fill.lineTo(lastX, bottom); fill.lineTo(sx, bottom); fill.close()
            }
            segmentStart = null
        }
        points.forEachIndexed { i, v ->
            val x = left + i * stepX
            if (v == null) {
                closeFill()
                drawLine(lossColor, Offset(x, bottom), Offset(x, bottom - 10.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            } else {
                val y = bottom - (v / maxY * h).toFloat()
                if (segmentStart == null) {
                    line.moveTo(x, y); fill.moveTo(x, bottom); fill.lineTo(x, y); segmentStart = x
                } else {
                    line.lineTo(x, y); fill.lineTo(x, y)
                }
                lastX = x
                if (points.getOrNull(i - 1) == null && points.getOrNull(i + 1) == null) {
                    drawCircle(lineColor, 2.5.dp.toPx(), Offset(x, y))
                }
            }
        }
        closeFill()
        drawPath(fill, fillColor)
        drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

private fun niceCeil(v: Double): Double {
    if (v <= 0) return 1.0
    val magnitude = Math.pow(10.0, Math.floor(Math.log10(v)))
    val n = v / magnitude
    val nice = when {
        n <= 1 -> 1.0
        n <= 2 -> 2.0
        n <= 5 -> 5.0
        else -> 10.0
    }
    return nice * magnitude
}
