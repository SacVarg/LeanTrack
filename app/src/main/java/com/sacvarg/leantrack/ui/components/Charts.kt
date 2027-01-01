package com.sacvarg.leantrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ChartSeries(
    val label: String,
    val color: Color,
    val points: List<Pair<Float, Float>>,
    val showDots: Boolean = false,
    val dashed: Boolean = false,
    val fill: Boolean = false,
)

/**
 * Lightweight Canvas line chart (no chart library): grid, optional target line, multiple series,
 * optional gradient fill and a composable legend. Axis labels are plain composables so they scale
 * with the user's font size.
 */
@Composable
fun LineChart(
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp,
    yMin: Float? = null,
    yMax: Float? = null,
    yTarget: Float? = null,
    yTargetLabel: String? = null,
    yFormat: (Float) -> String = { it.roundToInt().toString() },
    xLabels: List<String> = emptyList(),
    legend: Boolean = series.size > 1,
) {
    val allPoints = series.flatMap { it.points }
    val dataMinY = allPoints.minOfOrNull { it.second } ?: 0f
    val dataMaxY = allPoints.maxOfOrNull { it.second } ?: 1f
    var lo = yMin ?: (dataMinY - (dataMaxY - dataMinY).coerceAtLeast(1f) * 0.15f)
    var hi = yMax ?: (dataMaxY + (dataMaxY - dataMinY).coerceAtLeast(1f) * 0.15f)
    if (yTarget != null) {
        if (yMin == null) lo = min(lo, yTarget - (dataMaxY - dataMinY).coerceAtLeast(1f) * 0.1f)
        if (yMax == null) hi = max(hi, yTarget + (dataMaxY - dataMinY).coerceAtLeast(1f) * 0.1f)
    }
    if (hi - lo < 0.001f) {
        hi += 1f
        lo -= 1f
    }
    val span = hi - lo
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val dataMinX = allPoints.minOfOrNull { it.first } ?: 0f
    val dataMaxX = allPoints.maxOfOrNull { it.first } ?: 1f
    val xSpan = (dataMaxX - dataMinX).takeIf { it > 0.0001f } ?: 1f

    Column(modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .width(46.dp)
                    .height(height),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(yFormat(hi), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(yFormat((hi + lo) / 2f), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(yFormat(lo), style = MaterialTheme.typography.labelSmall, color = labelColor)
            }
            Spacer(Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f).height(height)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val pad = 8.dp.toPx()
                    // Horizontal grid
                    for (i in 0..3) {
                        val y = pad + (h - 2 * pad) * i / 3f
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                    }
                    fun yOf(v: Float): Float = pad + (1f - (v - lo) / span) * (h - 2 * pad)
                    fun xOf(v: Float): Float = if (dataMaxX == dataMinX) w / 2f else (v - dataMinX) / xSpan * w

                    if (yTarget != null) {
                        val ty = yOf(yTarget)
                        drawLine(
                            color = labelColor.copy(alpha = 0.75f),
                            start = Offset(0f, ty),
                            end = Offset(w, ty),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                        )
                    }

                    series.forEach { s ->
                        if (s.points.isEmpty()) return@forEach
                        val pts = s.points.sortedBy { it.first }.map { Offset(xOf(it.first), yOf(it.second)) }
                        if (pts.size > 1) {
                            val path = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) {
                                    // Smooth curve using mid-point quadratic beziers.
                                    val prev = pts[i - 1]
                                    val cur = pts[i]
                                    val mid = Offset((prev.x + cur.x) / 2f, (prev.y + cur.y) / 2f)
                                    quadraticTo(prev.x, prev.y, mid.x, mid.y)
                                }
                                lineTo(pts.last().x, pts.last().y)
                            }
                            if (s.fill) {
                                val fillPath = Path().apply {
                                    addPath(path)
                                    lineTo(pts.last().x, size.height)
                                    lineTo(pts.first().x, size.height)
                                    close()
                                }
                                drawPath(
                                    fillPath,
                                    brush = Brush.verticalGradient(
                                        listOf(s.color.copy(alpha = 0.28f), s.color.copy(alpha = 0.02f)),
                                        startY = pad,
                                        endY = size.height,
                                    ),
                                )
                            }
                            drawPath(
                                path = path,
                                color = s.color,
                                style = Stroke(
                                    width = 2.6.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null,
                                ),
                            )
                        }
                        if (s.showDots || pts.size <= 14) {
                            pts.forEach { p ->
                                drawCircle(Color.White, radius = 4.2.dp.toPx(), center = p)
                                drawCircle(s.color, radius = 3.0.dp.toPx(), center = p)
                            }
                        }
                    }
                }
                if (!yTargetLabel.isNullOrBlank()) {
                    Text(
                        text = yTargetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp),
                    )
                }
            }
        }
        if (xLabels.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 52.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                xLabels.forEach { label ->
                    Text(label, style = MaterialTheme.typography.labelSmall, color = labelColor, textAlign = TextAlign.Center)
                }
            }
        }
        if (legend) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                series.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(s.color)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(s.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Simple 7-day bar chart with a dashed target line. */
@Composable
fun BarChart(
    values: List<Float>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    target: Float? = null,
    barColor: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 130.dp,
) {
    val maxValue = max(values.maxOrNull() ?: 0f, target ?: 0f).coerceAtLeast(1f) * 1.15f
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth().height(height)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val n = values.size.coerceAtLeast(1)
                val slot = w / n
                val barW = slot * 0.52f
                if (target != null && target > 0f) {
                    val ty = h - (target / maxValue) * h
                    drawLine(grid, Offset(0f, ty), Offset(w, ty), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                }
                values.forEachIndexed { i, v ->
                    val bh = (v / maxValue).coerceIn(0f, 1f) * h
                    val left = slot * i + (slot - barW) / 2f
                    drawRoundRect(
                        color = if (v <= 0f) grid else barColor,
                        topLeft = Offset(left, h - bh),
                        size = androidx.compose.ui.geometry.Size(barW, bh.coerceAtLeast(if (v > 0f) 3.dp.toPx() else 0f)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            labels.forEach { label ->
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Tiny sparkline used inside stat cards. */
@Composable
fun Sparkline(values: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).takeIf { it > 0.0001f } ?: 1f
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i / (values.size - 1f) * size.width
            val y = size.height - (v - lo) / span * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun ChartPlaceholder(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
