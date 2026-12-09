package com.example.physiolens.therapist

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.Program

/** Status words for one item, shown as text (never colour alone). */
internal fun contentStatusLabels(
    status: PublishStatus,
    visibility: Visibility,
    hidden: Boolean,
    hiddenReason: String?,
    version: Int
): List<String> = buildList {
    add(if (status == PublishStatus.PUBLISHED) "Published" else "Draft")
    add(if (visibility == Visibility.PUBLIC) "Public" else "Private (your patients)")
    if (version > 1) add("Version $version")
    if (hidden) add(
        when (hiddenReason) {
            "suspension" -> "Hidden: account suspended"
            "unverified" -> "Hidden: verify your account"
            "invalid" -> "Hidden: needs fixing"
            "report" -> "Hidden after reports"
            else -> "Hidden"
        }
    )
}

private sealed interface PendingDelete {
    data class Ex(val e: Exercise) : PendingDelete
    data class Prog(val p: Program) : PendingDelete
}

/** T065: the therapist's exercises and programs with their status. */
@Composable
fun MyContentScreen(
    state: MyContentState,
    onVerify: () -> Unit,
    onNewExercise: () -> Unit,
    onOpenExercise: (Exercise) -> Unit,
    onReviewReference: (Exercise) -> Unit,
    onPublishExercise: (Exercise, Boolean) -> Unit,
    onDeleteExercise: (Exercise) -> Unit,
    onNewProgram: () -> Unit,
    onOpenProgram: (Program) -> Unit,
    onPublishProgram: (Program, Boolean) -> Unit,
    onDeleteProgram: (Program) -> Unit,
    onRetry: () -> Unit,
    onDismissMessage: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<PendingDelete?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("myContent"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("My Content", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        // Once verified, the tick beside the username in the profile says so; the banner is for the other states.
        if (!state.verifiedClaim) item { VerificationBanner(state, onVerify) }
        state.message?.let { msg ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("myContentMessage"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onDismissMessage, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
                }
            }
        }
        if (state.loading) {
            item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        } else if (state.error != null) {
            item {
                Column(Modifier.testTag("myContentError"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.error)
                    OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Exercises", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                Button(onClick = onNewExercise, modifier = Modifier.heightIn(min = 48.dp).testTag("newExercise")) { Text("New exercise") }
            }
        }
        if (!state.loading && state.exercises.isEmpty()) {
            item { Text("No exercises yet. Create one with a demo video, steps and precautions.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(state.exercises, key = { "e_" + it.id }) { e ->
            ContentCard(
                title = e.title.ifBlank { "Untitled exercise" },
                subtitle = if (e.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Timer only",
                labels = contentStatusLabels(e.status, e.visibility, e.hidden, e.hiddenReason, e.version),
                published = e.status == PublishStatus.PUBLISHED,
                busy = state.busy,
                testTag = "exerciseCard_${e.id}",
                onOpen = { onOpenExercise(e) },
                onPublish = { onPublishExercise(e, it) },
                onDelete = { pendingDelete = PendingDelete.Ex(e) },
                extra = {
                    TextButton(onClick = { onReviewReference(e) }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (e.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Set up live feedback")
                    }
                }
            )
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Programs", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                Button(
                    onClick = onNewProgram,
                    enabled = state.verifiedClaim,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("newProgram")
                ) { Text("New program") }
            }
        }
        if (!state.verifiedClaim) {
            item { Text("Programs can be created once your account is verified.", style = MaterialTheme.typography.bodyMedium) }
        } else if (!state.loading && state.programs.isEmpty()) {
            item { Text("No programs yet. Build one from your exercises.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(state.programs, key = { "p_" + it.id }) { p ->
            ContentCard(
                title = p.title.ifBlank { "Untitled program" },
                subtitle = "${p.durationWeeks} week${if (p.durationWeeks == 1) "" else "s"} · ${p.items.size} exercise item${if (p.items.size == 1) "" else "s"}",
                labels = contentStatusLabels(p.status, p.visibility, p.hidden, p.hiddenReason, p.version),
                published = p.status == PublishStatus.PUBLISHED,
                busy = state.busy,
                testTag = "programCard_${p.id}",
                onOpen = { onOpenProgram(p) },
                onPublish = { onPublishProgram(p, it) },
                onDelete = { pendingDelete = PendingDelete.Prog(p) }
            )
        }
    }

    pendingDelete?.let { pending ->
        val name = when (pending) {
            is PendingDelete.Ex -> pending.e.title
            is PendingDelete.Prog -> pending.p.title
        }.ifBlank { "this item" }
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete \"$name\"?") },
            text = { Text("Patients will no longer find it. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    when (pending) {
                        is PendingDelete.Ex -> onDeleteExercise(pending.e)
                        is PendingDelete.Prog -> onDeleteProgram(pending.p)
                    }
                    pendingDelete = null
                }, modifier = Modifier.testTag("confirmDelete")) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun VerificationBanner(state: MyContentState, onVerify: () -> Unit) {
    val text = when {
        state.verifiedClaim -> "Verified physiotherapist"
        state.verification == VerificationStatus.PENDING -> "Verification pending. You can prepare private drafts meanwhile."
        state.verification == VerificationStatus.SUSPENDED -> "Account suspended: your public content is hidden."
        state.verification == VerificationStatus.REJECTED -> "Verification not approved. You can send new details."
        state.verification == VerificationStatus.VERIFIED -> "Verified. Sign out and in if publishing is not available yet."
        else -> "Verify your account to publish exercises and build programs."
    }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("verificationBanner"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onVerify, modifier = Modifier.heightIn(min = 48.dp).testTag("openVerification")) {
                Text(if (state.verifiedClaim) "Status" else "Verify")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContentCard(
    title: String,
    subtitle: String,
    labels: List<String>,
    published: Boolean,
    busy: Boolean,
    testTag: String,
    onOpen: () -> Unit,
    onPublish: (Boolean) -> Unit,
    onDelete: () -> Unit,
    extra: @Composable () -> Unit = {}
) {
    Card(modifier = Modifier.fillMaxWidth().testTag(testTag)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "Edit $title", onClick = onOpen)
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            // Status as words that wrap at large text sizes; a hide reason stands out as its own line.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.filterNot { it.startsWith("Hidden") }.forEach { label ->
                    // A plain label, not a control: full-contrast text with an outline.
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(vertical = 2.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            labels.filter { it.startsWith("Hidden") }.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onPublish(!published) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (published) "Unpublish" else "Publish")
                }
                extra()
                TextButton(onClick = onDelete, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete") }
            }
        }
    }
}
