package com.example.physiolens.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * "Your data" in Settings: exports everything the person has in the app to one JSON file they can
 * save or send (FR-061). It asks first, says what it will do, and only the person's share-sheet
 * choice moves the file out of the app.
 */
@Composable
fun DataExportCard(uid: String, cardColor: Color, vm: DataExportViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth().testTag("dataExportCard"),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your data", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "Save a copy of your sessions, pain log, programme and profile as one file.",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(
                onClick = { confirming = true },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("exportData")
            ) {
                if (state.busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Preparing…")
                    }
                } else {
                    Text("Export my data")
                }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("exportError")) }
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            modifier = Modifier.testTag("exportConfirmDialog"),
            title = { Text("Export your data?") },
            text = {
                Text(
                    "This makes one file with your health information, including any pain notes. " +
                        "It stays on this phone until you choose where to send or save it, " +
                        "so only share it with someone you trust."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { confirming = false; vm.export(uid) },
                    modifier = Modifier.testTag("exportConfirm").heightIn(min = 48.dp)
                ) { Text("Make the file") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        )
    }

    state.result?.let { result ->
        AlertDialog(
            onDismissRequest = vm::consume,
            modifier = Modifier.testTag("exportReadyDialog"),
            title = { Text("Your file is ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose Share to save it or send it. Nothing leaves this phone until you do.")
                    if (result.missing.isNotEmpty()) {
                        Text(
                            "No connection for: ${result.missing.joinToString(", ")}. " +
                                "These are missing from the file. Export again when you are online to include them.",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("exportMissing")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { shareExportFile(context, result.file); vm.consume() },
                    modifier = Modifier.testTag("exportShare").heightIn(min = 48.dp)
                ) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = vm::consume, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
            }
        )
    }
}
