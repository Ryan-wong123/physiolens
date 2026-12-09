package com.example.physiolens.therapist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One point of a trend: its [date] (ISO, as in the summary) and [value] within the chart's 0..[TrendChartSpec.max] range. */
data class TrendPoint(val date: String, val value: Double)

/** What a trend chart measures: its [max], the labels beside the axis and how a value reads in words. */
data class TrendChartSpec(val max: Double, val axisLabels: List<String>, val describe: (Double) -> String)

/**
 * A line graph of one measure over days (the pain trend and the form quality a physiotherapist sees). The first and last
 * dates sit under the line; the picture carries a spoken summary because the numbers are not otherwise on the screen.
 */
@Composable
fun TrendChart(points: List<TrendPoint>, spec: TrendChartSpec, color: Color, tag: String, modifier: Modifier = Modifier) {
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val summary = if (points.isEmpty()) "No data"
    else "From ${shortDate(points.first().date)} to ${shortDate(points.last().date)}: " +
        "first ${spec.describe(points.first().value)}, latest ${spec.describe(points.last().value)}"
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().height(120.dp)) {
            Column(Modifier.fillMaxHeight().padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                spec.axisLabels.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = summary }.testTag(tag)) {
                val w = size.width
                val h = size.height
                listOf(0f, 0.5f, 1f).forEach { drawLine(grid, Offset(0f, h * it), Offset(w, h * it), strokeWidth = 1.dp.toPx()) }
                val n = points.size
                val xy = points.mapIndexed { i, p ->
                    Offset(if (n == 1) w / 2f else w * i / (n - 1), h * (1f - (p.value / spec.max).coerceIn(0.0, 1.0).toFloat()))
                }
                if (xy.size > 1) {
                    val path = Path().apply {
                        moveTo(xy.first().x, xy.first().y)
                        xy.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                xy.forEach { drawCircle(color, radius = 4.dp.toPx(), center = it) }
            }
        }
        if (points.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(shortDate(points.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (points.size > 1) Text(shortDate(points.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
