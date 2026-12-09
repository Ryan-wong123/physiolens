package com.example.physiolens.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.SeedExerciseIndex
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.exercise.SessionResult
import com.example.physiolens.exercise.SessionResultView
import com.example.physiolens.exercise.TimerSession
import kotlin.math.roundToInt

/** One row of the history: a session or a pain log, newest first. */
private sealed interface HistoryItem {
    val at: Long
    val key: String
    data class Session(val record: ExerciseSessionRecord) : HistoryItem {
        override val at get() = record.startedAt
        override val key get() = "s_${record.sessionId}"
    }
    data class Pain(val record: PainLogRecord) : HistoryItem {
        override val at get() = record.createdAt
        override val key get() = "p_${record.painId}"
    }
}

/** Every session and pain log, with the details of each and a way to delete it (FR-042). */
@Composable
fun SessionHistoryScreen(
    state: ProgressState,
    onBack: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onDeleteLog: (String) -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier,
    /** Exercise titles by id, for the summary of a past session. */
    exerciseNames: Map<String, String> = emptyMap()
) {
    val items = (state.sessions.map(HistoryItem::Session) + state.logs.map(HistoryItem::Pain)).sortedByDescending { it.at }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }

    Surface(modifier = modifier.fillMaxSize().testTag("historyScreen")) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("historyBack")) { Text("Back to progress") }
            Text("History", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            state.message?.let {
                Card(Modifier.fillMaxWidth().testTag("historyMessage")) {
                    Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(it, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearMessage, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
                    }
                }
            }
            if (items.isEmpty()) {
                Text("No sessions or pain entries yet.", modifier = Modifier.testTag("historyEmpty"))
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("historyList")) {
                    items(items, key = { it.key }) { item ->
                        HistoryRow(
                            item = item,
                            open = expanded == item.key,
                            onToggle = { expanded = if (expanded == item.key) null else item.key },
                            onDelete = { confirm = item.key },
                            onView = { viewing = item.key }
                        )
                    }
                }
            }
        }
    }

    state.sessions.firstOrNull { "s_${it.sessionId}" == viewing }?.let { r ->
        Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().testTag("pastSummary")) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SessionResultView(SessionResult.fromRecord(r, exerciseNames[r.exerciseId] ?: "Exercise", whenLabel(r.startedAt, r.tzOffsetMinutes)))
                    Button(onClick = { viewing = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("pastSummaryClose")) { Text("Close") }
                }
            }
        }
    }

    confirm?.let { key ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            modifier = Modifier.testTag("confirmDelete"),
            title = { Text("Delete this entry?") },
            text = { Text("It is removed from this phone and from your account. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (key.startsWith("s_")) onDeleteSession(key.removePrefix("s_")) else onDeleteLog(key.removePrefix("p_"))
                        if (expanded == key) expanded = null
                        confirm = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirmDeleteYes")
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }, modifier = Modifier.heightIn(min = 48.dp).testTag("confirmDeleteNo")) { Text("Keep it") }
            }
        )
    }
}

@Composable
private fun HistoryRow(item: HistoryItem, open: Boolean, onToggle: () -> Unit, onDelete: () -> Unit, onView: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("history_${item.key}")) {
        Column(Modifier.clickable(onClick = onToggle).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (item) {
                is HistoryItem.Session -> {
                    val r = item.record
                    Text("${whenLabel(r.startedAt, r.tzOffsetMinutes)} · Exercise session", fontWeight = FontWeight.SemiBold)
                    Text(sessionLine(r), style = MaterialTheme.typography.bodyMedium)
                    if (open) {
                        Text("Mode: ${modeLabel(r.mode)}", style = MaterialTheme.typography.bodyMedium)
                        Text("Time: ${TimerSession.format(r.durationMs)}", style = MaterialTheme.typography.bodyMedium)
                        r.romDegrees?.let { Text("Range of motion: ${it.roundToInt()}°", style = MaterialTheme.typography.bodyMedium) }
                        if (r.painEvents.isNotEmpty()) {
                            Text("Pain reported: " + r.painEvents.joinToString { "level ${it.level} at rep ${it.atRep}" }, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = onView, modifier = Modifier.heightIn(min = 48.dp).testTag("view_${item.key}")) { Text("View summary") }
                        if (!r.synced) {
                            val note = if (SeedExerciseIndex.isDemoId(r.exerciseId)) "Demo exercise: kept on this phone only."
                            else "Saved on this phone, not uploaded yet."
                            Text(note, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                is HistoryItem.Pain -> {
                    val r = item.record
                    Text("${whenLabel(r.createdAt, Trends.deviceOffsetMinutes(r.createdAt))} · Pain ${r.level} out of 10", fontWeight = FontWeight.SemiBold)
                    if (open) {
                        r.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        if (r.sessionId != null) Text("Logged after a session.", style = MaterialTheme.typography.bodySmall)
                        if (!r.synced) Text("Saved on this phone, not uploaded yet.", style = MaterialTheme.typography.bodySmall)
                    } else if (r.note != null) {
                        Text(r.note, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    }
                }
            }
            if (open) {
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp).testTag("delete_${item.key}")) { Text("Delete") }
            }
        }
    }
}

private fun sessionLine(r: ExerciseSessionRecord): String = when {
    r.mode == SessionMode.LIVE -> "${r.repsGood} of ${r.repsTotal} reps with good form"
    r.repsTotal > 0 -> "${r.repsTotal} reps"
    else -> "Time only"
}

private fun modeLabel(mode: SessionMode) = when (mode) {
    SessionMode.LIVE -> "Camera"
    SessionMode.TIMER -> "Timer"
    SessionMode.MANUAL -> "Logged afterwards"
}

/** "Mon 9 Dec, 14:05" in the zone the entry was made in. */
private fun whenLabel(timestamp: Long, tzOffsetMinutes: Int): String {
    val minuteOfDay = Math.floorMod(timestamp + tzOffsetMinutes * 60_000L, 24L * 60 * 60 * 1000) / 60_000
    return "%s, %02d:%02d".format(Trends.dayLabel(Trends.epochDay(timestamp, tzOffsetMinutes)), minuteOfDay / 60, minuteOfDay % 60)
}
