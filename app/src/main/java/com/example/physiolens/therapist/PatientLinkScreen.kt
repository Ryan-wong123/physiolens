package com.example.physiolens.therapist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/**
 * "My therapist" for a patient (T087; spec FR-100, FR-102, FR-104): link with a code, decide what
 * the therapist can see (everything is off until the patient turns it on), choose whether severe
 * pain alerts them, and end the link at any time.
 */
@Composable
fun PatientLinkScreen(
    state: PatientLinkState,
    onStartAccepting: () -> Unit,
    onCancelAccepting: () -> Unit,
    onCodeChange: (String) -> Unit,
    onLookUp: () -> Unit,
    onScan: () -> Unit,
    onChoice: (ShareCategory, Boolean) -> Unit,
    onAlertsChoice: (Boolean) -> Unit,
    onAccept: () -> Unit,
    onShared: (TherapistLink, ShareCategory, Boolean) -> Unit,
    onAlerts: (TherapistLink, Boolean) -> Unit,
    onAskEnd: (TherapistLink) -> Unit,
    onCancelEnd: () -> Unit,
    onConfirmEnd: () -> Unit,
    onRetry: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier,
    /** Inside the profile's Therapist tab: the profile scrolls, so no own scroll and no heading. */
    embedded: Boolean = false,
    /** Spec 002 FR-026: AI-assisted notes, when accepting and on an active link. */
    onAiChoice: (Boolean) -> Unit = {},
    onAiNotes: (TherapistLink, Boolean) -> Unit = { _, _ -> }
) {
    Column(
        modifier = (if (embedded) modifier.fillMaxWidth() else modifier.fillMaxSize().verticalScroll(rememberScrollState()))
            .padding(16.dp).testTag("patientLink"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!embedded) Text("My therapist", style = MaterialTheme.typography.headlineSmall)
        LinkMessage(state.message, onClearMessage)
        when {
            state.loading -> Column(Modifier.fillMaxWidth().padding(24.dp).testTag("linksLoading"), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
            state.loadFailed -> Column(Modifier.testTag("linksError"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your links could not be loaded. Check your connection and try again.")
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("linksRetry")) { Text("Try again") }
            }
            state.accepting -> AcceptPane(state, onCancelAccepting, onCodeChange, onLookUp, onScan, onChoice, onAlertsChoice, onAiChoice, onAccept)
            else -> {
                Text(
                    "Link with your physiotherapist so they can set your plan. You decide what they can see, and you can end the link at any time.",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (state.activeLinks.isEmpty()) {
                    Text("You are not linked with a physiotherapist.", modifier = Modifier.testTag("noLinks"))
                }
                state.activeLinks.forEach { LinkCard(it, state.busy, onShared, onAlerts, onAiNotes, onAskEnd) }
                Button(
                    onClick = onStartAccepting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("linkWithTherapist")
                ) { Text("Link with a physiotherapist") }
            }
        }
    }

    val ending = state.confirmEnd
    if (ending != null) {
        AlertDialog(
            onDismissRequest = onCancelEnd,
            title = { Text("End this link?") },
            text = {
                Text(
                    "${ending.therapistUsername?.let { "@$it" } ?: "Your physiotherapist"} will stop seeing your data straight away. " +
                        "Programs they assigned stay in your plan."
                )
            },
            confirmButton = { TextButton(onClick = onConfirmEnd, modifier = Modifier.testTag("confirmEndLink")) { Text("End link") } },
            dismissButton = { TextButton(onClick = onCancelEnd, modifier = Modifier.testTag("cancelEndLink")) { Text("Keep link") } }
        )
    }
}

@Composable
private fun AcceptPane(
    state: PatientLinkState,
    onCancel: () -> Unit,
    onCodeChange: (String) -> Unit,
    onLookUp: () -> Unit,
    onScan: () -> Unit,
    onChoice: (ShareCategory, Boolean) -> Unit,
    onAlertsChoice: (Boolean) -> Unit,
    onAiChoice: (Boolean) -> Unit,
    onAccept: () -> Unit
) {
    val preview = state.preview
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("acceptPane")) {
        if (preview == null) {
            Text("Enter the code your physiotherapist gave you.", style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = state.code,
                onValueChange = onCodeChange,
                label = { Text("Invitation code") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth().testTag("linkCodeField")
            )
            Button(
                onClick = onLookUp,
                enabled = !state.busy && state.code.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("linkLookUp")
            ) { Text(if (state.busy) "Checking…" else "Check code") }
            OutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("linkScan")) { Text("Scan a QR code") }
        } else {
            val who = preview.therapistUsername?.let { "@$it" } ?: "this physiotherapist"
            Text("Link with $who?", style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("previewTherapist"))
            Text(
                "Choose what $who can see. Everything is off until you turn it on. You can change this or end the link whenever you like.",
                style = MaterialTheme.typography.bodyMedium
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    ShareCategory.entries.forEach { c ->
                        SwitchRow(c.label, c.explanation, state.choices[c], !state.busy, { onChoice(c, it) }, "choice_${c.wire}")
                    }
                    SwitchRow(
                        "Severe pain alerts", "Tell them if I report severe pain. The alert never says how bad or where.",
                        state.alertsChoice, !state.busy, onAlertsChoice, "choice_alerts"
                    )
                    AiNotesSwitch(state.aiChoice && state.choices.any, state.choices.any, !state.busy, onAiChoice, "choice_ai")
                }
            }
            Text(
                "They will never see your notes, your profile or anything you do not turn on.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = onAccept,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("linkAccept")
            ) { Text(if (state.busy) "Linking…" else "Accept and link") }
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("linkCancel")) { Text("Cancel") }
    }
}

@Composable
private fun LinkCard(
    link: TherapistLink,
    busy: Boolean,
    onShared: (TherapistLink, ShareCategory, Boolean) -> Unit,
    onAlerts: (TherapistLink, Boolean) -> Unit,
    onAiNotes: (TherapistLink, Boolean) -> Unit,
    onAskEnd: (TherapistLink) -> Unit
) {
    Card(Modifier.fillMaxWidth().testTag("link_${link.id}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                link.therapistUsername?.let { "@$it" } ?: "Your physiotherapist",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
            )
            link.assignment?.takeIf { it.isOpen }?.let {
                Text("Plan set by them: ${it.programTitle}", style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                if (link.shared.any) "They can see only what is switched on below." else "They can see none of your data.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("sharingSummary_${link.id}")
            )
            ShareCategory.entries.forEach { c ->
                SwitchRow(c.label, c.explanation, link.shared[c], !busy, { onShared(link, c, it) }, "share_${c.wire}_${link.id}")
            }
            SwitchRow(
                "Severe pain alerts", "Tell them if I report severe pain.",
                link.alertsOptIn, !busy, { onAlerts(link, it) }, "alerts_${link.id}"
            )
            AiNotesSwitch(link.aiNotesAllowed, link.shared.any, !busy, { onAiNotes(link, it) }, "ai_${link.id}")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = { onAskEnd(link) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).testTag("endLink_${link.id}")) {
                    Text("End link")
                }
            }
        }
    }
}

/**
 * "AI-assisted notes" with its explanation (spec 002 FR-026, FR-027). Off by default; it cannot be
 * turned on until the patient shares something, and the reason is said under it.
 */
@Composable
private fun AiNotesSwitch(checked: Boolean, anyShared: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    SwitchRow(AiNotesConsent.LABEL, AiNotesConsent.EXPLANATION, checked, enabled && anyShared, onChange, tag)
    if (!anyShared) {
        Text(AiNotesConsent.NEEDS_SHARING, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("${tag}_hint"))
    }
}
