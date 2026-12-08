package com.example.physiolens.therapist

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** T056: the therapist's verification request and its status (FR-090, research R1). */
@Composable
fun VerificationRoute(uid: String, onBack: () -> Unit, vm: VerificationViewModel = hiltViewModel()) {
    LaunchedEffect(uid) { vm.bind(uid) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.setDocument(describe(context, uri))
    }
    VerificationScreen(
        state = state,
        onBody = vm::setBody,
        onLicence = vm::setLicence,
        onPickDocument = { picker.launch(arrayOf("image/*", "application/pdf")) },
        onRemoveDocument = { vm.setDocument(null) },
        onSubmit = vm::submit,
        onRefresh = vm::refresh,
        onBack = onBack
    )
}

private fun describe(context: android.content.Context, uri: Uri): VerificationDocument {
    var name = "document"
    var size = Long.MAX_VALUE
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getString(0)?.let { name = it }
            if (!c.isNull(1)) size = c.getLong(1)
        }
    }
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    return VerificationDocument(uri, name, mime, size)
}

@Composable
fun VerificationScreen(
    state: VerificationUiState,
    onBody: (String) -> Unit,
    onLicence: (String) -> Unit,
    onPickDocument: () -> Unit,
    onRemoveDocument: () -> Unit,
    onSubmit: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).testTag("verificationScreen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Physiotherapist verification", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            "Patients can only see exercises and programs from verified physiotherapists. " +
                "An administrator checks your registration by hand. Until then you can prepare private drafts.",
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.loading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                Text("Checking your status…")
            }
        } else {
            StatusCard(state)
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("verificationError"))
        }

        if (!state.loading && state.canSubmit) {
            OutlinedTextField(
                value = state.body,
                onValueChange = onBody,
                label = { Text("Registration body") },
                supportingText = { Text("${state.body.trim().length}/${VerificationForm.BODY_MAX}") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().testTag("verificationBody")
            )
            OutlinedTextField(
                value = state.licenceRef,
                onValueChange = onLicence,
                label = { Text("Licence or registration number") },
                supportingText = { Text("${state.licenceRef.trim().length}/${VerificationForm.LICENCE_MAX}") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("verificationLicence")
            )
            Text("Supporting document (optional)", style = MaterialTheme.typography.titleSmall)
            Text(
                "An image or PDF of your registration, 10 MB at most. Only you and the administrators can open it, " +
                    "and it is deleted once a decision is made.",
                style = MaterialTheme.typography.bodySmall
            )
            val doc = state.document
            if (doc == null) {
                OutlinedButton(onClick = onPickDocument, modifier = Modifier.heightIn(min = 48.dp).testTag("verificationPick")) {
                    Text("Choose a document")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(doc.fileName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onRemoveDocument, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
                }
            }
            if (state.problems.isNotEmpty()) {
                Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("verificationProblems")) {
                    state.problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
            Button(
                onClick = onSubmit,
                enabled = !state.submitting,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("verificationSubmit")
            ) {
                Text(if (state.submitting) "Sending…" else "Send for review")
            }
        }
        OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Check status again") }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
    }
}

@Composable
private fun StatusCard(state: VerificationUiState) {
    val (title, body) = when (state.record.status) {
        VerificationStatus.NONE -> "Not verified yet" to "Send your registration details below."
        VerificationStatus.PENDING -> "Waiting for review" to "We will check your registration. You can keep preparing private drafts."
        VerificationStatus.VERIFIED ->
            if (state.verifiedClaim) "Verified" to "You can publish exercises and programs for patients."
            else "Verified" to "Sign out and in again if publishing is not available yet."
        VerificationStatus.REJECTED -> "Not approved" to (state.record.reviewNote?.let { "Reason: $it. You can send a new request." }
            ?: "You can correct your details and send a new request.")
        VerificationStatus.SUSPENDED -> "Suspended" to "Your public content is hidden and you cannot publish. Contact support."
    }
    Card(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("verificationStatus"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
