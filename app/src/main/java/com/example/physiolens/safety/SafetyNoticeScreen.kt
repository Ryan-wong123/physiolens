package com.example.physiolens.safety

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The not-medical-advice notice and readiness check (spec FR-002, FR-008).
 *
 * Gate mode ([onClose] is null) shows the check and the acknowledge button and cannot be
 * skipped. Review mode ([onClose] set, from Settings, FR-003) shows the same text read-only.
 */
@Composable
fun SafetyNoticeScreen(
    state: SafetyUiState,
    onUnderstood: (Boolean) -> Unit,
    onReadiness: (Readiness) -> Unit,
    onAcknowledge: () -> Unit,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null
) {
    val review = onClose != null
    Surface(modifier = modifier.fillMaxSize().testTag("safetyNotice"), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(SafetyCopy.TITLE, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

            SafetyCopy.noticePoints(state.role).forEach { point ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("•", modifier = Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyLarge)
                    Text(point, style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (!review) {
                Spacer(Modifier.height(4.dp))
                if (state.asksReadiness) Text(SafetyCopy.READINESS_QUESTION, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (state.asksReadiness) Column(Modifier.selectableGroup()) {
                    Readiness.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = state.readiness == option,
                                    onClick = { onReadiness(option) },
                                    role = Role.RadioButton
                                )
                                .testTag("readiness_${option.name}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = state.readiness == option, onClick = null)
                            Text(option.label, modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                if (state.asksReadiness && state.showClearanceAdvice) {
                    Text(
                        SafetyCopy.NOT_CLEARED_ADVICE,
                        modifier = Modifier.testTag("clearanceAdvice"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = state.understood, onValueChange = onUnderstood, role = Role.Checkbox)
                        .testTag("safetyUnderstood"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = state.understood, onCheckedChange = null)
                    Text(SafetyCopy.understandLabel(state.role), modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }

                Button(
                    onClick = onAcknowledge,
                    enabled = state.canAcknowledge,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("safetyAcknowledge")
                ) { Text("Continue") }
            } else {
                TextButton(onClick = { onClose?.invoke() }, modifier = Modifier.fillMaxWidth().testTag("safetyClose")) {
                    Text("Close")
                }
            }
        }
    }
}
