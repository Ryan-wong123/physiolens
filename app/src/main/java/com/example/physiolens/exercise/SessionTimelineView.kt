package com.example.physiolens.exercise

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.ui.theme.PhysioLensTheme
import kotlin.math.roundToInt

private val GoodColor = Color(0xFF4CC38A)
private val OkColor = Color(0xFFF2B84B)
private val BadColor = Color(0xFFE5645C)
private val PainColor = Color(0xFFB04AD8)

private fun SegmentLabel.color(): Color = when (this) {
    SegmentLabel.GOOD -> GoodColor
    SegmentLabel.OK -> OkColor
    SegmentLabel.BAD -> BadColor
}

private fun SegmentLabel.text(): String = when (this) {
    SegmentLabel.GOOD -> "Good"
    SegmentLabel.OK -> "OK"
    SegmentLabel.BAD -> "Needs work"
}

/**
 * The breakdown of a camera session over time, in the shape of the old dance summary (T197): the segments as a
 * donut, the timeline bars with the cues that were shown, and a line of the form score through the session.
 * A segment is a few reps in a row, coloured by the share of them with good form.
 */
@Composable
fun SessionTimelineView(timeline: SessionTimeline, modifier: Modifier = Modifier, pain: List<PainMark> = emptyList()) {
    if (timeline.isEmpty) return
    Column(modifier.fillMaxWidth().testTag("timelineBreakdown"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SegmentsCard(timeline)
        BreakdownCard(timeline, pain)
        FormLineCard(timeline)
        if (pain.isNotEmpty()) PainCard(pain)
        if (timeline.cues.isNotEmpty()) CuesCard(timeline)
    }
}

@Composable
private fun SectionCard(title: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun SegmentsCard(t: SessionTimeline) {
    val counts = SegmentLabel.entries.map { it to t.segments.count { s -> s.label == it } }
    val total = t.segments.size
    val description = "Performance segments: " + counts.joinToString(", ") { (l, n) -> "$n ${l.text()}" }
    SectionCard("Performance segments", "segmentsCard") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.size(112.dp).semantics { contentDescription = description }.testTag("segmentDonut"), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 16.dp.toPx())
                    val inset = stroke.width / 2
                    val arc = Size(size.width - stroke.width, size.height - stroke.width)
                    var start = -90f
                    counts.forEach { (label, n) ->
                        if (n > 0) {
                            val sweep = 360f * n / total
                            drawArc(
                                color = label.color(), startAngle = start, sweepAngle = (sweep - 2f).coerceAtLeast(1f), useCenter = false,
                                topLeft = Offset(inset, inset), size = arc, style = stroke
                            )
                            start += sweep
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$total", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(if (total == 1) "segment" else "segments", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                counts.forEach { (label, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(label.color()))
                        Text("${label.text()}: $n (${(n * 100f / total).roundToInt()}%)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("legend_${label.name}"))
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakdownCard(t: SessionTimeline, pain: List<PainMark>) {
    val span = t.spanMs
    val tick = MaterialTheme.colorScheme.onSurfaceVariant
    SectionCard("Timeline breakdown", "breakdownCard") {
        Row(Modifier.fillMaxWidth().height(28.dp).testTag("timelineGantt"), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            t.segments.forEach { s ->
                Box(
                    Modifier.weight((s.endMs - s.startMs).coerceAtLeast(1L).toFloat()).fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp)).background(s.label.color())
                )
            }
        }
        if (t.cues.isNotEmpty() && span > 0) {
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                t.cues.forEach { c ->
                    val x = size.width * (c.tMs.toFloat() / span).coerceIn(0f, 1f)
                    drawLine(tick, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                }
            }
        }
        if (pain.isNotEmpty() && span > 0) {
            Canvas(Modifier.fillMaxWidth().height(16.dp).testTag("painMarks")) {
                pain.forEach { p ->
                    val x = size.width * (p.tMs.toFloat() / span).coerceIn(0f, 1f)
                    drawCircle(PainColor, radius = 6.dp.toPx(), center = Offset(x.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), size.height / 2))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(TimerSession.format(span), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        t.segments.forEachIndexed { i, s ->
            Row(
                Modifier.fillMaxWidth().testTag("segmentRow_$i"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(s.label.color()))
                Text("${i + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(20.dp))
                Text(
                    "${TimerSession.format(s.startMs)} → ${TimerSession.format(s.endMs)}",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                )
                Text("${s.goodReps} of ${s.reps} · ${(s.share * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
                Text(s.label.text(), style = MaterialTheme.typography.labelMedium, color = s.label.color(), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FormLineCard(t: SessionTimeline) {
    val line = PhysioLensTheme.colors.accent
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val span = t.spanMs
    val n = t.segments.size
    SectionCard("Form timeline", "formCard") {
        Row(Modifier.fillMaxWidth().height(150.dp)) {
            Column(Modifier.fillMaxHeight().padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf("100%", "50%", "0%").forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().testTag("formTimeline")) {
                val w = size.width
                val h = size.height
                drawRect(GoodColor.copy(alpha = 0.07f), Offset(0f, 0f), Size(w, h * (1f - TimelineSegment.GOOD_AT.toFloat())))
                drawRect(BadColor.copy(alpha = 0.07f), Offset(0f, h * (1f - TimelineSegment.OK_AT.toFloat())), Size(w, h * TimelineSegment.OK_AT.toFloat()))
                listOf(0f, 0.5f, 1f).forEach { drawLine(grid, Offset(0f, h * it), Offset(w, h * it), strokeWidth = 1.dp.toPx()) }
                val points = t.segments.mapIndexed { i, s ->
                    val x = when {
                        span > 0 -> w * (((s.startMs + s.endMs) / 2f) / span).coerceIn(0f, 1f)
                        n == 1 -> w / 2f
                        else -> w * i / (n - 1)
                    }
                    Offset(x, h * (1f - s.share.toFloat())) to s.label
                }
                if (points.size > 1) {
                    val path = Path().apply {
                        moveTo(points.first().first.x, points.first().first.y)
                        points.drop(1).forEach { lineTo(it.first.x, it.first.y) }
                    }
                    drawPath(path, line, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                points.forEach { (p, label) -> drawCircle(label.color(), radius = 5.dp.toPx(), center = p) }
            }
        }
        Text(
            "Each point is one segment: the share of its reps with good form.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CuesCard(t: SessionTimeline) {
    SectionCard("Feedback during the session", "cuesCard") {
        t.cues.forEachIndexed { i, c ->
            Row(Modifier.fillMaxWidth().testTag("cueRow_$i"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(TimerSession.format(c.tMs), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
                Text(c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PainCard(pain: List<PainMark>) {
    SectionCard("Pain logged", "painCard") {
        pain.forEachIndexed { i, p ->
            Row(Modifier.fillMaxWidth().testTag("painRow_$i"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(PainColor))
                Text(TimerSession.format(p.tMs), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
                Text("Pain ${p.level}/10", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(if (p.atRep <= 0) "before the first rep" else "after rep ${p.atRep}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
