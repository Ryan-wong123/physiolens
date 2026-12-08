package com.example.physiolens.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.ExerciseSessionRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** T097: past sessions, newest first, with view (expand) and delete (FR-042). */
@Composable
fun SessionHistoryList(sessions: List<ExerciseSessionRecord>, onDelete: (String) -> Unit) {
    val format = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sessions.forEach { session ->
            SessionHistoryRow(session = session, dateLabel = format.format(Date(session.startedAt)), onDelete = { onDelete(session.sessionId) })
        }
    }
}

@Composable
private fun SessionHistoryRow(session: ExerciseSessionRecord, dateLabel: String, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("sessionHistory_${session.sessionId}")
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.weight(1f)
                        .clickable(role = Role.Button, onClickLabel = "Show details") { expanded = !expanded }
                ) {
                    Column {
                        Text(dateLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${session.repsGood}/${session.repsTotal} good reps · ${session.durationMs / 1000}s",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("deleteSession_${session.sessionId}")) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete session from $dateLabel")
                }
            }
            if (expanded) {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Mode: ${session.mode.wire}", style = MaterialTheme.typography.bodySmall)
                    session.romDegrees?.let { Text("Range of motion: ${it.toInt()}°", style = MaterialTheme.typography.bodySmall) }
                    if (session.painEvents.isNotEmpty()) {
                        Text("Pain reported during session: ${session.painEvents.joinToString { "rep ${it.atRep} (${it.level}/10)" }}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
