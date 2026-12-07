package com.example.physiolens.safety

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

/**
 * Optional recovery context: body areas, a short condition or surgery label, and whether a
 * clinician has cleared the person (spec FR-004). Editable and deletable, owner only. It is
 * used to suggest programs and is never sent to analytics.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecoveryContextScreen(
    state: RecoveryUiState,
    onToggleArea: (BodyArea) -> Unit,
    onLabel: (String) -> Unit,
    onCleared: (Boolean) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Surface(modifier = modifier.fillMaxSize().testTag("recoveryContext"), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Your recovery", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Optional. This helps suggest suitable programs. Only you can see it, and you can delete it any time.",
                style = MaterialTheme.typography.bodyMedium
            )

            if (state.loading) {
                Text("Loading…", modifier = Modifier.testTag("recoveryLoading"))
            } else {
                Text("Body area", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BodyArea.entries.forEach { area ->
                        FilterChip(
                            selected = area in state.context.bodyAreas,
                            onClick = { onToggleArea(area) },
                            label = { Text(area.label) },
                            leadingIcon = if (area in state.context.bodyAreas) {
                                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                            } else null,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("area_${area.name}")
                        )
                    }
                }

                OutlinedTextField(
                    value = state.context.conditionLabel,
                    onValueChange = onLabel,
                    label = { Text("Condition or surgery (optional)") },
                    supportingText = {
                        Text(
                            if (state.labelTooLong) "Too long: ${RecoveryContext.MAX_LABEL} characters at most"
                            else "${state.context.conditionLabel.length}/${RecoveryContext.MAX_LABEL}"
                        )
                    },
                    isError = state.labelTooLong,
                    modifier = Modifier.fillMaxWidth().testTag("recoveryLabel")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = state.context.clinicianCleared, onValueChange = onCleared, role = Role.Switch)
                        .testTag("recoveryCleared"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("A clinician has cleared me to exercise", modifier = Modifier.weight(1f).padding(end = 16.dp))
                    Switch(checked = state.context.clinicianCleared, onCheckedChange = null)
                }

                state.message?.let {
                    Text(it, modifier = Modifier.testTag("recoveryMessage"), style = MaterialTheme.typography.bodyMedium)
                }

                Button(
                    onClick = onSave,
                    enabled = !state.saving && !state.labelTooLong,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("recoverySave")
                ) { Text(if (state.saving) "Saving…" else "Save") }

                if (state.hasSaved) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recoveryDelete")
                    ) { Text("Delete my recovery details") }
                }
            }

            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().testTag("recoveryClose")) { Text("Close") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete recovery details?") },
            text = { Text("This removes your body areas, condition label and clearance answer. It cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }, modifier = Modifier.testTag("recoveryDeleteConfirm")) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}
