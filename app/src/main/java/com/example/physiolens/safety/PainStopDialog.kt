package com.example.physiolens.safety

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** The one-tap "I'm in pain" control for the exercise session screen (spec FR-006). */
@Composable
fun ImInPainButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp).testTag("painButton")
    ) { Text("I'm in pain") }
}

/**
 * Shows the pain stop flow over a session: rate the pain, then stop, rest or continue.
 * Severe pain shows stop-and-get-help advice and no "continue" (spec FR-007).
 */
@Composable
fun PainStopHost(flow: PainStopFlow, onFinished: (PainStopState.Finished) -> Unit) {
    val state by flow.state.collectAsState()
    PainStopDialog(
        state = state,
        onLevel = flow::setLevel,
        onSevereSymptom = flow::flagSevereSymptom,
        onConfirm = flow::confirm,
        onStop = { flow.stop(); (flow.state.value as? PainStopState.Finished)?.let(onFinished) },
        onRest = { flow.rest(); (flow.state.value as? PainStopState.Finished)?.let(onFinished) },
        onContinue = { if (flow.continueSession()) (flow.state.value as? PainStopState.Finished)?.let(onFinished) }
    )
}

/** Stateless dialog for [PainStopState]; nothing is shown when no report is open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PainStopDialog(
    state: PainStopState,
    onLevel: (Int) -> Unit,
    onSevereSymptom: () -> Unit,
    onConfirm: () -> Unit,
    onStop: () -> Unit,
    onRest: () -> Unit,
    onContinue: () -> Unit
) {
    when (state) {
        PainStopState.Inactive, is PainStopState.Finished -> Unit

        is PainStopState.Rating -> AlertDialog(
            onDismissRequest = {},
            // The session stays paused: back and outside taps do not close this step.
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            modifier = Modifier.testTag("painRating"),
            title = { Text(SafetyCopy.PAIN_PAUSED_TITLE) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(SafetyCopy.PAIN_RATE_PROMPT)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (0..10).forEach { n ->
                            val selected = state.level == n && !state.severeSymptom
                            FilterChip(
                                selected = selected,
                                onClick = { onLevel(n) },
                                label = { Text("$n") },
                                // Selection shows a tick as well as a colour, and unselected chips keep a visible edge.
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                                } else null,
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    selectedBorderColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { contentDescription = "Pain level $n" }
                                    .testTag("painLevel_$n")
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onSevereSymptom,
                        border = BorderStroke(1.dp, if (state.severeSymptom) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("painSevereSymptom")
                    ) { Text(if (state.severeSymptom) "Severe pain or warning symptom: selected" else "Severe pain or a warning symptom") }
                }
            },
            confirmButton = {
                Button(onClick = onConfirm, enabled = state.canConfirm, modifier = Modifier.testTag("painConfirm")) { Text("Next") }
            }
        )

        is PainStopState.Advice -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            modifier = Modifier.testTag(if (state.severe) "painAdviceSevere" else "painAdvice"),
            title = { Text(if (state.severe) "Please stop" else "Pain level ${state.level}") },
            text = {
                Text(
                    if (state.severe) SafetyCopy.PAIN_SEVERE_ADVICE else SafetyCopy.PAIN_MILD_ADVICE,
                    color = if (state.severe) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                Button(
                    onClick = onStop,
                    modifier = Modifier.testTag("painStop"),
                    colors = if (state.severe) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()
                ) { Text("Stop for today") }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = onRest, modifier = Modifier.testTag("painRest")) { Text("Rest") }
                    if (!state.severe) {
                        TextButton(onClick = onContinue, modifier = Modifier.testTag("painContinue")) { Text("Continue") }
                    }
                }
            }
        )
    }
}
