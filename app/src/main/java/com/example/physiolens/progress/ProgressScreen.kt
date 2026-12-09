package com.example.physiolens.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The patient Progress tab (US4, FR-041, FR-043): pain, adherence and form quality for a week, a
 * month or all time, a way to log pain, and the history. Stateless; [ProgressRoute] feeds it.
 *
 * The clinician suggestion is gentle and makes no diagnosis (constitution: no medical claims).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgressScreen(
    state: ProgressState,
    consistency: ConsistencyRecord? = null,
    onPeriod: (TrendPeriod) -> Unit,
    onLogPain: () -> Unit,
    onOpenHistory: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier,
    onShareSummary: () -> Unit = {}
) {
    Surface(modifier = modifier.fillMaxSize().testTag("progressScreen")) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Progress", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })

            state.message?.let {
                Card(modifier = Modifier.fillMaxWidth().testTag("progressMessage")) {
                    Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(it, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearMessage, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TrendPeriod.entries.forEach { p ->
                    FilterChip(
                        selected = state.period == p,
                        onClick = { onPeriod(p) },
                        label = { Text(p.label) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("period_${p.name.lowercase()}")
                    )
                }
            }

            if (state.painRising) {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("painRisingBanner"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Your pain has gone up over your last few sessions.", fontWeight = FontWeight.SemiBold)
                        Text("It may help to talk to your physiotherapist or doctor about it. This app cannot tell you why.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (state.loading) {
                Text("Loading...", modifier = Modifier.testTag("progressLoading"))
            } else if (state.isEmpty) {
                Card(modifier = Modifier.fillMaxWidth().testTag("progressEmpty")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Nothing to show yet", style = MaterialTheme.typography.titleMedium)
                        Text("Do an exercise or log how your pain feels, and your progress will appear here.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            ConsistencyCard(consistency)
            AdherenceCard(state)
            PainCard(state)
            FormCard(state)

            Button(onClick = onLogPain, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("logPain")) { Text("Log pain") }
            OutlinedButton(onClick = onOpenHistory, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("openHistory")) { Text("History") }
            if (!state.isEmpty) {
                OutlinedButton(onClick = onShareSummary, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("shareSummary")) { Text("Share a summary") }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, tag: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun AdherenceCard(state: ProgressState) = SectionCard("Adherence", "adherenceCard") {
    val a = state.adherence
    if (a.periodDays == 0) {
        Text("No sessions yet.", modifier = Modifier.testTag("adherenceEmpty"))
    } else {
        Text("Active on ${a.activeDays} of ${a.periodDays} days", modifier = Modifier.testTag("adherenceText"))
        LinearProgressIndicator(progress = { (a.activeDays.toFloat() / a.periodDays).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun PainCard(state: ProgressState) = SectionCard("Pain", "painCard") {
    val pts = state.pain
    if (pts.isEmpty()) {
        Text("No pain entries in this period. Log one after a session or any time.", modifier = Modifier.testTag("painEmpty"))
    } else {
        val latest = pts.last().value
        val lo = pts.minOf { it.value }
        val hi = pts.maxOf { it.value }
        Text("Latest ${fmt(latest)} out of 10 on ${Trends.dayLabel(pts.last().day)}. Range ${fmt(lo)} to ${fmt(hi)}.", modifier = Modifier.testTag("painSummary"))
        TrendChart(pts, yMax = 10.0, description = "Pain by day, 0 to 10. Latest ${fmt(latest)}, range ${fmt(lo)} to ${fmt(hi)}.", modifier = Modifier.testTag("painChart"))
    }
}

@Composable
private fun FormCard(state: ProgressState) = SectionCard("Form quality", "formCard") {
    val pts = state.form
    if (pts.isEmpty()) {
        Text("Form quality appears after sessions that count your reps with the camera.", modifier = Modifier.testTag("formEmpty"))
    } else {
        val latest = (pts.last().value * 100).roundToInt()
        Text("Latest $latest% of reps with good form on ${Trends.dayLabel(pts.last().day)}.", modifier = Modifier.testTag("formSummary"))
        TrendChart(pts, yMax = 1.0, description = "Share of reps with good form by day. Latest $latest percent.", modifier = Modifier.testTag("formChart"))
    }
}

private fun fmt(v: Double): String = if (v == v.toInt().toDouble()) v.toInt().toString() else "%.1f".format(v)
