package com.example.physiolens.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Asks how the person's pain is, 0 to 10, with an optional note (FR-040). It is quick: one tap on
 * a number and Save. [onSkip] closes it without saving anything, so it can always be skipped.
 * [sessionNote] says which session it belongs to, or is null when logged on its own.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PainLogSheet(
    onSave: (level: Int, note: String?) -> Unit,
    onSkip: () -> Unit,
    sessionNote: String? = null
) {
    var level by rememberSaveable { mutableStateOf<Int?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onSkip,
        modifier = Modifier.testTag("painSheet"),
        title = { Text("How is your pain?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                sessionNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text("0 is no pain, 10 is the worst pain.", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..10).forEach { n ->
                        FilterChip(
                            selected = level == n,
                            onClick = { level = n },
                            label = { Text("$n") },
                            // Without an outline the unselected numbers read as plain text on the dark dialog.
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true, selected = level == n, borderColor = MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).testTag("painLevel_$n")
                                .semantics { contentDescription = "Pain level $n" }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(PainLogRecord.MAX_NOTE) },
                    label = { Text("Note (optional)") },
                    supportingText = { Text("${note.length}/${PainLogRecord.MAX_NOTE}. Only you can see this unless you share pain trends with a therapist.") },
                    modifier = Modifier.fillMaxWidth().testTag("painNote")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { level?.let { onSave(it, note) } },
                enabled = level != null,
                modifier = Modifier.heightIn(min = 48.dp).testTag("painSave")
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = 48.dp).testTag("painSkip")) { Text("Skip") }
        }
    )
}
