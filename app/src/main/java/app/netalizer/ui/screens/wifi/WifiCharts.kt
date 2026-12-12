package app.netalizer.ui.screens.wifi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.netalizer.tools.wifi.WifiBand
import app.netalizer.tools.wifi.WifiChannels
import app.netalizer.tools.wifi.WifiNetwork

private const val RSSI_FLOOR = -100
private const val RSSI_CEIL = -20

/**
 * A fixed palette for series. Chosen to stay distinguishable on light and dark surfaces;
 * dynamic color would give every series the same hue family.
 */
val SeriesColors = listOf(
    Color(0xFF1E88E5), Color(0xFFE53935), Color(0xFF43A047), Color(0xFFFB8C00),
    Color(0xFF8E24AA), Color(0xFF00ACC1), Color(0xFFD81B60), Color(0xFF7CB342),
    Color(0xFF5E35B1), Color(0xFFFFB300), Color(0xFF6D4C41), Color(0xFF546E7A),
)

/** Stable color per BSSID so a network keeps its color across scans and charts. */
fun colorFor(bssid: String): Color = SeriesColors[(bssid.hashCode() and 0x7fffffff) % SeriesColors.size]

private data class BandAxis(val minMhz: Int, val maxMhz: Int, val labels: List<Int>)

private fun axisFor(band: WifiBand): BandAxis = when (band) {
    WifiBand.GHZ_2_4 -> BandAxis(2397, 2497, (1..14).toList())
    WifiBand.GHZ_5 -> BandAxis(5160, 5905, listOf(36, 52, 68, 84, 100, 116, 132, 149, 165, 177))
    WifiBand.GHZ_6 -> BandAxis(5945, 7125, listOf(1, 33, 65, 97, 129, 161, 193, 225))
    else -> BandAxis(0, 1, emptyList())
}

/**
 * Networks drawn as curves over the channels they occupy: the shape spans the channel width
 * and its height is the signal strength. Overlapping shapes = co-channel interference.
 */
@Composable
fun ChannelGraph(networks: List<WifiNetwork>, band: WifiBand, description: String, modifier: Modifier = Modifier, height: Dp = 260.dp) {
    val axis = axisFor(band)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val inBand = networks.filter { it.band == band }.sortedBy { it.rssi }

    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        val left = 36.dp.toPx(); val right = size.width - 8.dp.toPx()
        val top = 8.dp.toPx(); val bottom = size.height - 20.dp.toPx()
        fun x(mhz: Double) = (left + (mhz - axis.minMhz) / (axis.maxMhz - axis.minMhz) * (right - left)).toFloat()
        fun y(rssi: Int) = bottom - (rssi.coerceIn(RSSI_FLOOR, RSSI_CEIL) - RSSI_FLOOR).toFloat() / (RSSI_CEIL - RSSI_FLOOR) * (bottom - top)

        drawRssiGrid(measurer, labelStyle, grid, left, right, ::y)
        axis.labels.forEach { ch ->
            val f = WifiChannels.frequencyOf(ch, band) ?: return@forEach
            val px = x(f.toDouble())
            drawLine(grid, Offset(px, bottom), Offset(px, bottom + 4.dp.toPx()))
            val layout = measurer.measure(ch.toString(), labelStyle)
            drawText(layout, topLeft = Offset(px - layout.size.width / 2f, bottom + 5.dp.toPx()))
        }

        clipRect(left, 0f, right, bottom) {
            inBand.forEach { n ->
                val color = colorFor(n.bssid)
                val half = n.channelWidthMhz / 2.0
                val c = n.centerFrequencyMhz.toDouble()
                val x0 = x(c - half); val x1 = x(c + half)
                val peak = y(n.rssi)
                // Rounded trapezoid, like a spectrum mask.
                val shoulder = (x1 - x0) * 0.18f
                val path = Path().apply {
                    moveTo(x0, bottom)
                    cubicTo(x0 + shoulder * 0.6f, bottom, x0 + shoulder * 0.4f, peak, x0 + shoulder, peak)
                    lineTo(x1 - shoulder, peak)
                    cubicTo(x1 - shoulder * 0.4f, peak, x1 - shoulder * 0.6f, bottom, x1, bottom)
                }
                drawPath(path, color.copy(alpha = 0.14f))
                drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                val label = n.ssid ?: n.bssid
                val layout = measurer.measure(
                    label, labelStyle.copy(color = color), overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = (x1 - x0).toInt().coerceAtLeast(40.dp.roundToPx())),
                )
                drawText(layout, topLeft = Offset(((x0 + x1) / 2 - layout.size.width / 2), (peak - layout.size.height - 2.dp.toPx()).coerceAtLeast(0f)))
            }
        }
    }
}

data class RssiSeries(val label: String, val color: Color, val points: List<Pair<Long, Int>>)

/** RSSI over time for one or more series. X axis spans [windowMs] ending at [now]. */
@Composable
fun RssiTimeChart(series: List<RssiSeries>, now: Long, windowMs: Long, description: String, modifier: Modifier = Modifier, height: Dp = 200.dp) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        val left = 36.dp.toPx(); val right = size.width - 8.dp.toPx()
        val top = 8.dp.toPx(); val bottom = size.height - 8.dp.toPx()
        fun x(t: Long) = left + (1f - (now - t).toFloat() / windowMs) * (right - left)
        fun y(rssi: Int) = bottom - (rssi.coerceIn(RSSI_FLOOR, RSSI_CEIL) - RSSI_FLOOR).toFloat() / (RSSI_CEIL - RSSI_FLOOR) * (bottom - top)
        drawRssiGrid(measurer, labelStyle, grid, left, right, ::y)
        clipRect(left, 0f, right, size.height) {
            series.forEach { s ->
                val pts = s.points.filter { now - it.first <= windowMs }
                if (pts.isEmpty()) return@forEach
                val path = Path()
                pts.forEachIndexed { i, (t, r) -> if (i == 0) path.moveTo(x(t), y(r)) else path.lineTo(x(t), y(r)) }
                drawPath(path, s.color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                val (lt, lr) = pts.last()
                drawCircle(s.color, 3.dp.toPx(), Offset(x(lt), y(lr)))
            }
        }
    }
}

private fun DrawScope.drawRssiGrid(
    measurer: TextMeasurer, style: TextStyle, grid: Color, left: Float, right: Float, y: (Int) -> Float,
) {
    for (level in RSSI_CEIL downTo RSSI_FLOOR step 20) {
        val py = y(level)
        drawLine(grid, Offset(left, py), Offset(right, py), strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        val layout = measurer.measure(level.toString(), style)
        drawText(layout, topLeft = Offset(left - layout.size.width - 4.dp.toPx(), py - layout.size.height / 2f))
    }
}
