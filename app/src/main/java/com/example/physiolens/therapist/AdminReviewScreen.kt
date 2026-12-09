package com.example.physiolens.therapist

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

/**
 * The entry in Settings: shown only to an administrator, with the number of waiting requests.
 * Everyone else sees nothing, and the server refuses their calls anyway.
 */
@Composable
fun AdminReviewEntry(
    cardColor: androidx.compose.ui.graphics.Color,
    vm: AdminReviewViewModel = hiltViewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.start() }
    var open by rememberSaveable { mutableStateOf(false) }
    if (state.isAdmin != true) return

    Card(
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("adminReviewCard"),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Administrator", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedButton(
                onClick = { open = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("openAdminReview")
            ) {
                val n = state.requests.size
                Text(if (n == 0) "Review physiotherapist requests" else "Review physiotherapist requests ($n waiting)")
            }
        }
    }
    if (open) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { open = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            val context = LocalContext.current
            AdminReviewScreen(
                state = state,
                onRefresh = vm::refresh,
                onOpenDocument = { uid ->
                    vm.openDocument(uid) { url ->
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }
                },
                onDecide = vm::decide,
                onClose = { open = false }
            )
        }
    }
}

@Composable
fun AdminReviewScreen(
    state: AdminReviewState,
    onRefresh: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onDecide: (uid: String, decision: ReviewDecision, note: String?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    // The request a decision is being confirmed for, and which decision.
    var confirming by remember { mutableStateOf<Pair<PendingRequest, ReviewDecision>?>(null) }
    var note by rememberSaveable { mutableStateOf("") }

    Surface(modifier = modifier.fillMaxSize().testTag("adminReview"), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    "Physiotherapist requests",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRefresh, enabled = !state.loading, modifier = Modifier.testTag("adminRefresh")) { Text("Reload") }
                TextButton(onClick = onClose, modifier = Modifier.testTag("adminClose")) { Text("Close") }
            }
            Text(
                "Check each licence against the registration body's public register before verifying. " +
                    "Verifying lets the person publish exercises and assign programs. The document is deleted after you decide.",
                style = MaterialTheme.typography.bodyMedium
            )
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("adminMessage")) }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("adminError")) }

            when {
                state.loading && state.requests.isEmpty() -> CircularProgressIndicator(Modifier.testTag("adminLoading"))
                state.requests.isEmpty() -> Text("No requests are waiting.", modifier = Modifier.testTag("adminEmpty"))
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.requests, key = { it.uid }) { r ->
                        RequestCard(
                            r = r,
                            busy = state.busyUid == r.uid,
                            anyBusy = state.busyUid != null,
                            onOpenDocument = { onOpenDocument(r.uid) },
                            onApprove = { note = ""; confirming = r to ReviewDecision.VERIFY },
                            onReject = { note = ""; confirming = r to ReviewDecision.REJECT }
                        )
                    }
                }
            }
        }
    }

    confirming?.let { (r, decision) ->
        val verify = decision == ReviewDecision.VERIFY
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(if (verify) "Verify ${r.who}?" else "Reject ${r.who}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (verify) "${r.body}, licence ${r.licenceRef}. They will be able to publish exercises and assign programs."
                        else "They are told it was rejected and can send a new request.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(NOTE_MAX) },
                        label = { Text(if (verify) "Note (optional)" else "Reason shown to them (optional)") },
                        modifier = Modifier.fillMaxWidth().testTag("adminNote")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onDecide(r.uid, decision, note.ifBlank { null }); confirming = null },
                    modifier = Modifier.testTag("adminConfirm")
                ) { Text(if (verify) "Verify" else "Reject") }
            },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RequestCard(
    r: PendingRequest,
    busy: Boolean,
    anyBusy: Boolean,
    onOpenDocument: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("request_${r.uid}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(r.who, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            r.username?.let { Text("@$it", style = MaterialTheme.typography.bodySmall) }
            Text("Registration body: ${r.body}", style = MaterialTheme.typography.bodyMedium)
            Text("Licence number: ${r.licenceRef}", style = MaterialTheme.typography.bodyMedium)
            r.submittedAt?.let {
                Text("Sent ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))}", style = MaterialTheme.typography.bodySmall)
            }
            if (r.hasDocument) {
                OutlinedButton(
                    onClick = onOpenDocument,
                    enabled = !anyBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("viewDocument_${r.uid}")
                ) { Text("View document") }
            } else {
                Text("No document attached.", style = MaterialTheme.typography.bodySmall)
            }
            if (busy) {
                CircularProgressIndicator(Modifier.testTag("busy_${r.uid}"))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onApprove,
                        enabled = !anyBusy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("verify_${r.uid}")
                    ) { Text("Verify") }
                    OutlinedButton(
                        onClick = onReject,
                        enabled = !anyBusy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("reject_${r.uid}")
                    ) { Text("Reject") }
                }
            }
        }
    }
}

private const val NOTE_MAX = 300
