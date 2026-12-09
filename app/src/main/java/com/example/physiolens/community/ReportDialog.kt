package com.example.physiolens.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * Asks why something is being reported (FR-113). Nothing is sent until a reason is chosen; the note is
 * optional and limited to [ReportRules.NOTE_MAX] characters (`Report.note`).
 */
@Composable
fun ReportDialog(
    title: String = "Report this",
    onSubmit: (ReportReason, String) -> Unit,
    onDismiss: () -> Unit
) {
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("reportDialog")) {
                Text(
                    "Reports are reviewed by a person. Content that several people report is hidden until it is reviewed.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Column(Modifier.selectableGroup().padding(top = 8.dp)) {
                    ReportReason.entries.forEach { r ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected = reason == r, onClick = { reason = r }, role = Role.RadioButton)
                                .testTag("reportReason_${r.key}")
                        ) {
                            RadioButton(selected = reason == r, onClick = null)
                            Text(r.label, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(ReportRules.NOTE_MAX) },
                    label = { Text("Add a note (optional)") },
                    supportingText = { Text("${note.length}/${ReportRules.NOTE_MAX}") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("reportNote")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { reason?.let { onSubmit(it, note) } },
                enabled = reason != null,
                modifier = Modifier.heightIn(min = 48.dp).testTag("reportSubmit")
            ) { Text("Send report") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).testTag("reportCancel")) { Text("Cancel") }
        }
    )
}
