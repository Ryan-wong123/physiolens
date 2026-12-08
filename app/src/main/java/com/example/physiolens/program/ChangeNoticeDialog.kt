package com.example.physiolens.program

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * "What changed" before the next session (FR-034, T075): the author's note and each changed target in
 * plain words. The person chooses to use the new plan now or later; nothing changes under them.
 */
@Composable
fun ChangeNoticeDialog(
    update: ProgramUpdate,
    busy: Boolean,
    onAccept: () -> Unit,
    onLater: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Your program was updated") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).testTag("changeNotice"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!update.changeNote.isNullOrBlank()) {
                    Text("From the author: ${update.changeNote}", style = MaterialTheme.typography.bodyMedium)
                }
                update.lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                Text("You keep your place in the program. Use the new plan from your next session, or keep the current one for now.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept, enabled = !busy, modifier = Modifier.testTag("changeAccept")) { Text("Use the new plan") }
        },
        dismissButton = {
            TextButton(onClick = onLater, modifier = Modifier.testTag("changeLater")) { Text("Later") }
        }
    )
}
