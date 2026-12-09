package com.example.physiolens.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.community.PostSafety
import com.example.physiolens.community.ReportDialog
import com.example.physiolens.community.ReportReason

/**
 * Like, comments and report for an exercise or programme (T121, FR-111, FR-113). Comments show a
 * username only (FR-110). The box starts empty and carries the same warning as group posts: nothing
 * from the person's own recovery is filled in for them (FR-115, FR-116).
 */
@Composable
fun ExerciseSocialSection(
    state: SocialState,
    myUid: String,
    onLike: () -> Unit,
    onDraft: (String) -> Unit,
    onSend: () -> Unit,
    onDelete: (String) -> Unit,
    onReport: (commentId: String?, ReportReason, String) -> Unit,
    modifier: Modifier = Modifier
) {
    // null: nothing open; "" : the item itself; otherwise a comment id.
    var reporting by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth().testTag("exerciseSocial"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onLike,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = if (state.liked) "Liked, ${state.likeCount} likes. Tap to unlike." else "Like, ${state.likeCount} likes" }
                    .testTag("likeButton")
            ) {
                Icon(if (state.liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(20.dp))
                Text("${state.likeCount}", modifier = Modifier.padding(start = 6.dp).testTag("likeCount"))
            }
            Text("Comments (${state.comments.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
            TextButton(
                onClick = { reporting = "" },
                enabled = state.reported.none { !it.contains("/comments/") },
                modifier = Modifier.heightIn(min = 48.dp).testTag("reportItem")
            ) { Text("Report") }
        }
        if (state.comments.isEmpty()) {
            Text("No comments yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.comments.forEach { c ->
            Column(Modifier.fillMaxWidth().testTag("comment_${c.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("@${c.username}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(c.text, style = MaterialTheme.typography.bodyMedium)
                Row {
                    if (c.uid == myUid) {
                        TextButton(onClick = { onDelete(c.id) }, modifier = Modifier.heightIn(min = 48.dp).testTag("deleteComment_${c.id}")) { Text("Delete") }
                    } else {
                        TextButton(onClick = { reporting = c.id }, modifier = Modifier.heightIn(min = 48.dp).testTag("reportComment_${c.id}")) { Text("Report") }
                    }
                }
            }
        }
        Text(PostSafety.SHORT, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("commentWarning"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = onDraft,
                placeholder = { Text("Add a comment…") },
                maxLines = 4,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.weight(1f).testTag("commentField")
            )
            IconButton(onClick = onSend, enabled = state.canSend, modifier = Modifier.testTag("sendComment")) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment")
            }
        }
        state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("socialMessage")) }
    }
    reporting?.let { target ->
        ReportDialog(
            title = if (target.isEmpty()) "Report this" else "Report this comment",
            onSubmit = { reason, note -> onReport(target.ifEmpty { null }, reason, note); reporting = null },
            onDismiss = { reporting = null }
        )
    }
}
