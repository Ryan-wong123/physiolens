package com.example.physiolens.therapist

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.community.InviteQr
import java.text.DateFormat
import java.util.Date

private fun sharingText(shared: SharedCategories): String {
    val names = ShareCategory.entries.filter { shared[it] }.map { it.label.lowercase() }
    return if (names.isEmpty()) "Shares nothing yet" else "Shares: ${names.joinToString(", ")}"
}

/**
 * "My Patients" for a therapist (T088; FR-105): the people linked to them, an invitation code (with
 * a QR) to link a new patient, and nothing about anyone who has not accepted.
 */
@Composable
fun MyPatientsScreen(
    state: MyPatientsState,
    onInvite: () -> Unit,
    onCloseInvite: () -> Unit,
    onShareInvite: (String) -> Unit,
    onOpen: (TherapistLink) -> Unit,
    onRetry: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("myPatients"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("My Patients", style = MaterialTheme.typography.headlineSmall)
        LinkMessage(state.message, onClearMessage)

        val invite = state.invite
        if (invite != null) {
            InvitePanel(invite, onCloseInvite, onShareInvite)
        } else {
            Button(
                onClick = onInvite,
                enabled = !state.inviteBusy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("inviteButton")
            ) { Text(if (state.inviteBusy) "Creating a code…" else "Invite a patient") }
        }

        when {
            state.loading -> Column(Modifier.fillMaxWidth().padding(24.dp).testTag("patientsLoading"), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
            state.loadFailed -> Column(Modifier.testTag("patientsError"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your patients could not be loaded. Check your connection and try again.")
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("patientsRetry")) { Text("Try again") }
            }
            state.activePatients.isEmpty() -> Text(
                "No linked patients yet. Invite a patient: they enter the code in the app and choose what you can see.",
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("noPatients")
            )
            else -> state.activePatients.forEach { link ->
                Card(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .clickable(role = Role.Button, onClickLabel = "Open patient") { onOpen(link) }
                        .testTag("patient_${link.id}")
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(link.patientUsername?.let { "@$it" } ?: "Patient", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            link.assignment?.takeIf { it.isOpen }?.let { "Plan: ${it.programTitle}" } ?: "No program assigned",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(sharingText(link.shared), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun InvitePanel(invite: InviteInfo, onClose: () -> Unit, onShare: (String) -> Unit) {
    val qr = remember(invite.code) { InviteQr.bitmap(LinkCodes.qrText(invite.code), 600) }
    val expires = remember(invite.expiresAt) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(invite.expiresAt)) }
    Card(Modifier.fillMaxWidth().testTag("invitePanel")) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Give this code to your patient", style = MaterialTheme.typography.titleMedium)
            Text(
                LinkCodes.display(invite.code),
                style = MaterialTheme.typography.displaySmall, fontFamily = FontFamily.Monospace,
                modifier = Modifier.testTag("inviteCode")
            )
            Image(
                bitmap = qr,
                contentDescription = "QR code for the invitation code ${LinkCodes.display(invite.code).replace("", " ").trim()}",
                modifier = Modifier.size(200.dp).semantics { contentDescription = "Invitation QR code" }.testTag("inviteQr")
            )
            Text("Works once and expires on $expires. The patient chooses what you can see.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onShare(LinkCodes.display(invite.code)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("inviteShare")) { Text("Share code") }
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp).testTag("inviteDone")) { Text("Done") }
            }
        }
    }
}
