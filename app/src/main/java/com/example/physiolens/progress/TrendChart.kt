package com.example.physiolens.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A small line chart of [points] between 0 and [yMax]. The line alone is not the information: the
 * caller shows the figures in text next to it, and [description] is what a screen reader reads.
 * One point is drawn as a dot so a single entry is still visible.
 */
@Composable
fun TrendChart(
    points: List<TrendPoint>,
    yMax: Double,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = description }) {
        val pad = 8.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        // Baseline and top line.
        drawLine(grid, Offset(pad, pad + h), Offset(pad + w, pad + h), strokeWidth = 1.dp.toPx())
        drawLine(grid, Offset(pad, pad), Offset(pad + w, pad), strokeWidth = 1.dp.toPx())
        if (points.isEmpty() || yMax <= 0.0) return@Canvas
        val first = points.first().day
        val span = (points.last().day - first).coerceAtLeast(1L)
        fun at(p: TrendPoint): Offset {
            val x = if (points.size == 1) pad + w / 2 else pad + w * ((p.day - first).toFloat() / span)
            val y = pad + h * (1f - (p.value / yMax).coerceIn(0.0, 1.0).toFloat())
            return Offset(x, y)
        }
        val coords = points.map(::at)
        coords.zipWithNext().forEach { (a, b) ->
            drawLine(color, a, b, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
        coords.forEach { drawCircle(color, radius = 4.dp.toPx(), center = it) }
    }
}
