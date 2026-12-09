package com.example.physiolens.exercise

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.physiolens.ui.theme.PhysioLensTheme
import com.example.physiolens.ui.theme.PillShape
import kotlin.math.roundToInt

/**
 * The session summary in the look of the old dance results screen (a score ring that counts up, a
 * rating, tiles for the numbers and a personal-best banner), changed for exercise: the ring is the form
 * score (good-form reps out of counted reps), the rating is a phrase rather than a letter grade, and
 * there are no points, levels or share card. Camera sessions are scored; timer and logged sessions show
 * their reps instead, because nothing judged those reps.
 */
@Composable
fun SessionResultView(result: SessionResult, modifier: Modifier = Modifier) {
    val colors = PhysioLensTheme.colors
    val percent = result.formPercent
    val countUp = remember(result.title, result.repsTotal, result.repsGood, percent) { Animatable(0f) }
    LaunchedEffect(percent) {
        if (percent != null) countUp.animateTo(percent.toFloat(), tween(1000, easing = FastOutSlowInEasing))
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("sessionResult"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        result.headline?.let {
            Text(it, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        if (result.isPersonalBest) {
            Text(
                "New personal best!",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.like,
                modifier = Modifier.testTag("personalBest")
            )
        }
        Text(result.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        result.whenLabel?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        val ringDescription = if (percent != null) "Form score $percent out of 100, ${result.rating}"
        else "${result.repsTotal} reps"
        Box(
            modifier = Modifier.size(200.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                val inset = stroke.width / 2
                val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
                drawArc(
                    color = Color.Gray.copy(alpha = 0.2f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    topLeft = Offset(inset, inset), size = arcSize, style = stroke
                )
                if (percent != null) {
                    drawArc(
                        brush = colors.brandGradient, startAngle = -90f, sweepAngle = 360f * (countUp.value / 100f),
                        useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (percent != null) {
                    Text(
                        "${countUp.value.toInt()}", style = MaterialTheme.typography.displayLarge,
                        modifier = Modifier.testTag("resultScore").semantics { contentDescription = ringDescription }
                    )
                    Text("FORM SCORE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        "${result.repsTotal}", style = MaterialTheme.typography.displayLarge,
                        modifier = Modifier.testTag("resultReps").semantics { contentDescription = ringDescription }
                    )
                    Text("REPS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        result.rating?.let {
            Box(
                modifier = Modifier.clip(PillShape).background(colors.brandGradient).padding(horizontal = 20.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) { Text(it, style = MaterialTheme.typography.titleMedium, color = colors.onGradient, modifier = Modifier.testTag("resultLabel")) }
        }
        if (percent != null) {
            Text(
                "The form score is the share of your counted reps that the camera judged to have good form.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else if (result.mode == SessionMode.TIMER || result.mode == SessionMode.MANUAL) {
            Text(
                "Form is only scored when the camera counts your reps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("resultNotScored")
            )
        }

        val stats = buildList {
            if (result.repsTotal > 0 || result.mode == SessionMode.LIVE) add("Reps" to "${result.repsTotal}")
            if (percent != null) add("Good form" to "${result.repsGood} of ${result.repsTotal}")
            result.durationMs?.let { add("Time" to TimerSession.format(it)) }
            result.romDegrees?.let { add("Range of motion" to "${it.roundToInt()}°") }
            when (result.mode) {
                SessionMode.TIMER -> add("Mode" to "Timer")
                SessionMode.MANUAL -> add("Mode" to "Logged afterwards")
                else -> Unit
            }
        }
        if (stats.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                stats.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        SessionTimelineView(result.timeline, pain = result.pain)

        result.painNote?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("summaryPainNote"))
        }
        result.extraNote?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        result.savedNote?.let { note ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("summarySaved").semantics { contentDescription = note }
            ) {
                Icon(if (note.startsWith("Saved to your account")) Icons.Outlined.CloudDone else Icons.Outlined.PhoneAndroid, contentDescription = null)
                Text(note, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.semantics(mergeDescendants = true) {}.testTag("summary_$label")) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
