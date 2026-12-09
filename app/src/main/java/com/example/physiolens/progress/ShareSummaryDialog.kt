package com.example.physiolens.progress

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding

/**
 * Lets the person choose what a clinician summary holds, read it and then share it (FR-060).
 *
 * Nothing leaves the phone until they press Share: that opens the system share sheet, where they pick
 * the app and the person to send it to. Cancel (or tapping outside) shares nothing.
 */
@Composable
fun ShareSummaryDialog(
    state: ProgressState,
    exerciseNames: Map<String, String>,
    now: Long,
    onShare: (summary: String) -> Unit,
    onDismiss: () -> Unit
) {
    var period by rememberSaveable { mutableStateOf(TrendPeriod.MONTH) }
    var includeNotes by rememberSaveable { mutableStateOf(false) }
    val text = remember(state.sessions, state.logs, exerciseNames, period, includeNotes, now) {
        val tz = Trends.deviceOffsetMinutes(now)
        RecoverySummary.build(
            sessions = state.sessions,
            logs = state.logs,
            exerciseNames = exerciseNames,
            range = RecoverySummary.rangeFor(period, now, state.sessions, state.logs, tz),
            includeNotes = includeNotes,
            now = now,
            tzOffsetMinutes = tz
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("shareSummaryDialog"),
        title = { Text("Share a recovery summary") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Choose the period, check what it says, then share it with your physiotherapist or doctor. " +
                        "Nothing is sent until you press Share, and you pick who receives it.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrendPeriod.entries.forEach { p ->
                        FilterChip(
                            selected = p == period,
                            onClick = { period = p },
                            label = { Text(p.label) },
                            modifier = Modifier.testTag("summaryPeriod_${p.name}")
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("summaryIncludeNotes")
                        .clickable(role = Role.Checkbox) { includeNotes = !includeNotes },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = includeNotes, onCheckedChange = null)
                    Text(
                        "Include my pain notes",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().testTag("summaryPreview")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onShare(text) }, modifier = Modifier.testTag("summaryShare").heightIn(min = 48.dp)) {
                Text("Share")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("summaryCancel").heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        }
    )
}

/** Opens the system share sheet with [text]. The person chooses the app; the app sends nothing itself. */
fun shareSummaryText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Recovery summary")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "Share recovery summary").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
