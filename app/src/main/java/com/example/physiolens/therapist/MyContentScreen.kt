package com.example.physiolens.therapist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.Program
import com.example.physiolens.ui.theme.PhysioLensTheme
import com.example.physiolens.ui.theme.PillShape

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

private enum class ContentTab(val title: String) { EXERCISES("Exercises"), PROGRAMS("Programs") }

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
    var tab by rememberSaveable { mutableStateOf(ContentTab.EXERCISES) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("myContent"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "My Content",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    "Exercises and programs your patients can use",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // Once verified, the tick beside the username in the profile says so; the banner is for the other states.
        if (!state.verifiedClaim) item { VerificationBanner(state, onVerify) }
        state.message?.let { msg ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(start = 16.dp, end = 4.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag("myContentMessage"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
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
            SummaryRow(
                published = state.exercises.count { it.status == PublishStatus.PUBLISHED },
                drafts = state.exercises.count { it.status != PublishStatus.PUBLISHED },
                programs = state.programs.size
            )
        }

        item {
            TabPills(
                tab = tab,
                exerciseCount = state.exercises.size,
                programCount = state.programs.size,
                onTab = { tab = it }
            )
        }

        if (tab == ContentTab.EXERCISES) {
            item {
                Button(
                    onClick = onNewExercise,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("newExercise")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("New exercise", modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (!state.loading && state.exercises.isEmpty()) {
                item { EmptyHint("No exercises yet. Create one with a demo video, steps and precautions.") }
            }
            items(state.exercises, key = { "e_" + it.id }) { e ->
                ContentCard(
                    icon = Icons.Outlined.FitnessCenter,
                    title = e.title.ifBlank { "Untitled exercise" },
                    subtitle = if (e.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Timer only",
                    status = e.status,
                    visibility = e.visibility,
                    labels = contentStatusLabels(e.status, e.visibility, e.hidden, e.hiddenReason, e.version),
                    busy = state.busy,
                    testTag = "exerciseCard_${e.id}",
                    onOpen = { onOpenExercise(e) },
                    onPublish = { onPublishExercise(e, it) },
                    onDelete = { pendingDelete = PendingDelete.Ex(e) },
                    menuExtra = { dismiss ->
                        DropdownMenuItem(
                            text = { Text(if (e.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Set up live feedback") },
                            enabled = !state.busy,
                            onClick = { dismiss(); onReviewReference(e) },
                            modifier = Modifier.testTag("liveFeedback_${e.id}")
                        )
                    }
                )
            }
        } else {
            item {
                Button(
                    onClick = onNewProgram,
                    enabled = state.verifiedClaim,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("newProgram")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text("New program", modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (!state.verifiedClaim) {
                item { EmptyHint("Programs can be created once your account is verified.") }
            } else if (!state.loading && state.programs.isEmpty()) {
                item { EmptyHint("No programs yet. Build one from your exercises.") }
            }
            items(state.programs, key = { "p_" + it.id }) { p ->
                ContentCard(
                    icon = Icons.Outlined.CalendarMonth,
                    title = p.title.ifBlank { "Untitled program" },
                    subtitle = "${p.durationWeeks} week${if (p.durationWeeks == 1) "" else "s"} · ${p.items.size} exercise item${if (p.items.size == 1) "" else "s"}",
                    status = p.status,
                    visibility = p.visibility,
                    labels = contentStatusLabels(p.status, p.visibility, p.hidden, p.hiddenReason, p.version),
                    busy = state.busy,
                    testTag = "programCard_${p.id}",
                    onOpen = { onOpenProgram(p) },
                    onPublish = { onPublishProgram(p, it) },
                    onDelete = { pendingDelete = PendingDelete.Prog(p) }
                )
            }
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
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

/** Three quick figures: published and draft exercises, and programs. */
@Composable
private fun SummaryRow(published: Int, drafts: Int, programs: Int) {
    Row(Modifier.fillMaxWidth().testTag("contentSummary"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SummaryTile("Published", published, Modifier.weight(1f))
        SummaryTile("Drafts", drafts, Modifier.weight(1f))
        SummaryTile("Programs", programs, Modifier.weight(1f))
    }
}

@Composable
private fun SummaryTile(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(vertical = 14.dp, horizontal = 12.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = PhysioLensTheme.colors.accent)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Exercises or Programs, as two pills. */
@Composable
private fun TabPills(tab: ContentTab, exerciseCount: Int, programCount: Int, onTab: (ContentTab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(PillShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ContentTab.entries.forEach { t ->
            val on = t == tab
            val count = if (t == ContentTab.EXERCISES) exerciseCount else programCount
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(PillShape)
                    .background(if (on) PhysioLensTheme.colors.accent else Color.Transparent)
                    .clickable(role = Role.Tab) { onTab(t) }
                    .semantics { selected = on }
                    .testTag("contentTab_${t.name}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${t.title} ($count)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) PhysioLensTheme.colors.onAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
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
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().testTag("verificationBanner"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                text,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            FilledTonalButton(onClick = onVerify, modifier = Modifier.heightIn(min = 48.dp).testTag("openVerification")) {
                Text(if (state.verifiedClaim) "Status" else "Verify")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContentCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    status: PublishStatus,
    visibility: Visibility,
    labels: List<String>,
    busy: Boolean,
    testTag: String,
    onOpen: () -> Unit,
    onPublish: (Boolean) -> Unit,
    onDelete: () -> Unit,
    menuExtra: @Composable (dismiss: () -> Unit) -> Unit = {}
) {
    val published = status == PublishStatus.PUBLISHED
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button, onClickLabel = "Edit $title", onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PhysioLensTheme.colors.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = PhysioLensTheme.colors.accent)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        enabled = !busy,
                        modifier = Modifier.size(48.dp).testTag("moreMenu_$testTag")
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More actions for $title")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        menuExtra { menuOpen = false }
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            onClick = { menuOpen = false; onDelete() },
                            modifier = Modifier.testTag("delete_$testTag")
                        )
                    }
                }
            }

            // Status as words with an icon (never colour alone); a hide reason stands out on its own line.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.filterNot { it.startsWith("Hidden") }.forEach { label ->
                    val lead: ImageVector? = when {
                        label == "Published" -> Icons.Filled.CheckCircle
                        label == "Public" -> Icons.Filled.Public
                        label.startsWith("Private") -> Icons.Filled.Lock
                        else -> null
                    }
                    StatusPill(label, lead, highlight = label == "Published")
                }
            }
            labels.filter { it.startsWith("Hidden") }.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onOpen,
                    enabled = !busy,
                    shape = PillShape,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Edit", modifier = Modifier.padding(start = 6.dp))
                }
                if (published) {
                    OutlinedButton(
                        onClick = { onPublish(false) },
                        enabled = !busy,
                        shape = PillShape,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Unpublish") }
                } else {
                    Button(
                        onClick = { onPublish(true) },
                        enabled = !busy,
                        shape = PillShape,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Publish") }
                }
            }
        }
    }
}

/** A small rounded label; the first word stays readable without colour. */
@Composable
private fun StatusPill(text: String, icon: ImageVector?, highlight: Boolean) {
    val container = if (highlight) PhysioLensTheme.colors.success.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHighest
    Row(
        modifier = Modifier
            .clip(PillShape)
            .background(container)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (highlight) PhysioLensTheme.colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = if (icon != null) 6.dp else 0.dp)
        )
    }
}
