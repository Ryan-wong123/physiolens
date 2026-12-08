package com.example.physiolens.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.core.AnimatedEmptyState
import kotlin.math.max

/**
 * The patient Progress tab (T096, T097, T098): period trends, a pain chart, session history and a
 * gentle clinician-contact suggestion. No diagnostic wording anywhere (constitution I): the banner
 * only ever suggests reaching out, never asserts what is happening.
 */
@Composable
fun ProgressRoute(
    uid: String,
    vm: ProgressViewModel = hiltViewModel(),
    painLogVm: PainLogViewModel = hiltViewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(uid) { vm.start(uid) }
    var showManualLog by remember { mutableStateOf(false) }
    ProgressScreen(
        state = state,
        onPeriodChange = vm::setPeriod,
        onDeleteSession = { sessionId -> vm.deleteSession(uid, sessionId) },
        onLogPain = { showManualLog = true }
    )
    // T095: manual pain logging, separate from the post-session prompt in ExercisesRoute.
    if (showManualLog) {
        PainLogSheet(
            sessionId = null,
            onSave = { level, note ->
                painLogVm.save(uid, level, note, sessionId = null)
                showManualLog = false
            },
            onSkip = { showManualLog = false }
        )
    }
}

@Composable
fun ProgressScreen(
    state: ProgressUiState,
    onPeriodChange: (TrendPeriod) -> Unit,
    onDeleteSession: (String) -> Unit,
    onLogPain: () -> Unit = {}
) {
    Scaffold(
        modifier = Modifier.testTag("progressScreen"),
        floatingActionButton = {
            FloatingActionButton(onClick = onLogPain, modifier = Modifier.testTag("logPainFab")) {
                Icon(Icons.Outlined.Add, contentDescription = "Log pain")
            }
        }
    ) { innerPadding ->
        Surface(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.sessions.isEmpty() && state.trends.painTrend.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center
            ) {
                AnimatedEmptyState(
                    icon = Icons.Outlined.Insights,
                    title = "No progress yet",
                    message = "Do an exercise or log your pain to start seeing trends here."
                )
            }
            else -> Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Progress", style = MaterialTheme.typography.headlineSmall)

                PeriodSelector(selected = state.period, onSelect = onPeriodChange)

                // T098: a gentle, non-diagnostic suggestion, never phrased as a finding.
                if (state.trends.suggestClinicianContact) {
                    ClinicianContactBanner()
                }

                StatRow(state.trends)

                if (state.trends.painTrend.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth().testTag("painTrendChart")) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Pain over time", style = MaterialTheme.typography.titleMedium)
                            TrendLineChart(
                                points = state.trends.painTrend.map { it.averageLevel },
                                maxValue = 10.0,
                                modifier = Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp)
                            )
                        }
                    }
                }

                Text("Session history", style = MaterialTheme.typography.titleMedium)
                SessionHistoryList(sessions = state.sessions, onDelete = onDeleteSession)
            }
            }
        }
    }
}

@Composable
private fun PeriodSelector(selected: TrendPeriod, onSelect: (TrendPeriod) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("periodSelector")) {
        val options = listOf(TrendPeriod.WEEK to "Week", TrendPeriod.MONTH to "Month", TrendPeriod.ALL_TIME to "All time")
        options.forEach { (period, label) ->
            FilterChip(
                selected = selected == period,
                onClick = { onSelect(period) },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 40.dp).testTag("period_${period.name}")
            )
        }
    }
}

@Composable
private fun StatRow(trends: ProgressTrends) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatCard(label = "Sessions", value = trends.sessionCount.toString(), modifier = Modifier.weight(1f))
        StatCard(
            label = "Good-form reps",
            value = trends.goodFormRate?.let { "${(it * 100).toInt()}%" } ?: "—",
            modifier = Modifier.weight(1f)
        )
        StatCard(
            label = "Practice time",
            value = formatPracticeTime(trends.totalPracticeMs),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.testTag("stat_$label")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatPracticeTime(ms: Long): String {
    val totalMinutes = ms / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

/**
 * A small, dependency-free trend line (T096). New code scoped to `progress/`, not moved out of
 * `analytics/`: the dance analytics screens there still use `TimelineChart` and are not retired
 * until Phase 13, so cutting it out now would break a currently-working feature. See progress.md
 * for this recorded decision.
 */
@Composable
private fun TrendLineChart(points: List<Double>, maxValue: Double, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val stepX = size.width / (points.size - 1)
        val safeMax = max(maxValue, 0.0001)
        val path = points.mapIndexed { i, v ->
            Offset(x = i * stepX, y = size.height - (v / safeMax * size.height).toFloat())
        }
        for (i in 0 until path.size - 1) {
            drawLine(color = color, start = path[i], end = path[i + 1], strokeWidth = 6f, cap = StrokeCap.Round)
        }
    }
}

/** T098: suggests reaching out, with no claim about cause or severity (constitution I). */
@Composable
private fun ClinicianContactBanner() {
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return
    Card(modifier = Modifier.fillMaxWidth().testTag("clinicianContactBanner")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your reported pain has been trending up recently.", style = MaterialTheme.typography.bodyLarge)
            Text(
                "This is not a diagnosis. If you're concerned, consider checking in with your " +
                    "physiotherapist or another clinician.",
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { dismissed = true }, modifier = Modifier.testTag("dismissClinicianBanner")) {
                    Text("Dismiss")
                }
            }
        }
    }
}
