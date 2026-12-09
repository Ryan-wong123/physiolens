package com.example.physiolens.firebase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import com.example.physiolens.core.SharedPlayerView
import com.example.physiolens.core.VideoThumbnailTile
import com.example.physiolens.core.rememberFeedPlayerFactory
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseBrowse
import com.example.physiolens.ui.theme.PillShape

private const val COLUMNS = 3

/**
 * The physiotherapist's published exercises as a three-column grid of video previews, like the
 * original profile. Rows are plain items of the profile list, so the page keeps scrolling as one.
 */
fun LazyListScope.exerciseGrid(
    exercises: List<Exercise>,
    mediaUrls: Map<String, String>,
    onOpen: (Exercise) -> Unit
) {
    items(exercises.chunked(COLUMNS), key = { row -> row.first().id }) { row ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            row.forEach { ex ->
                VideoThumbnailTile(
                    videoUrl = mediaUrls[ex.id],
                    title = ex.title,
                    onClick = { onOpen(ex) },
                    likes = ex.likeCount,
                    comments = ex.commentCount,
                    badge = if (ex.hidden) "Hidden" else if (ex.status == com.example.physiolens.exercise.PublishStatus.DRAFT) "Draft" else null,
                    modifier = Modifier.weight(1f).testTag("exerciseTile_${ex.id}")
                )
            }
            repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A full-screen look at one exercise's demonstration video with its title and details. */
@Composable
fun ExercisePreviewDialog(
    exercise: Exercise,
    videoUrl: String?,
    onDismiss: () -> Unit,
    /** When set, the owner's Edit and Delete buttons show under the details. */
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("exercisePreview")) {
            if (videoUrl != null) {
                val factory = rememberFeedPlayerFactory()
                val player = remember(videoUrl) { factory.create(repeat = true) }
                DisposableEffect(player) { onDispose { player.release() } }
                LaunchedEffect(player, videoUrl) {
                    player.setMediaItem(MediaItem.fromUri(videoUrl.toUri()))
                    player.prepare()
                    player.playWhenReady = true
                }
                SharedPlayerView(exoPlayer = player, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    "No demonstration video available.",
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.Center).padding(32.dp)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(8.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .testTag("closePreview")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close", tint = Color.White)
            }
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(exercise.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (exercise.purpose.isNotBlank()) {
                    Text(exercise.purpose, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                val chips = listOfNotNull(
                    exercise.bodyArea.takeIf { it.isNotBlank() }?.let { ExerciseBrowse.bodyAreaLabel(it) },
                    exercise.goal.takeIf { it.isNotBlank() },
                    ExerciseBrowse.difficultyLabel(exercise.difficulty)
                )
                if (onEdit != null || onDelete != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        onEdit?.let {
                            Button(onClick = it, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("editExercise")) { Text("Edit") }
                        }
                        onDelete?.let {
                            OutlinedButton(
                                onClick = { confirmDelete = true },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("deleteExercise")
                            ) { Text("Delete", color = ComposeColor.White) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.clip(PillShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${exercise.title.ifBlank { "this exercise" }}\"?") },
            text = { Text("People will no longer find it. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = { confirmDelete = false; onDelete?.invoke() },
                    modifier = Modifier.testTag("confirmDeleteExercise")
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

/** Which of a physiotherapist's exercises the Exercises tab lists. */
enum class ExerciseAudience(val title: String) {
    EVERYONE("Everyone"),
    PATIENTS("My patients only")
}

/** A drop-down to switch between exercises shown to everyone and those kept for the physiotherapist's own patients. */
@Composable
fun AudienceDropdown(selected: ExerciseAudience, onPick: (ExerciseAudience) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(PillShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, PillShape)
                .clickable(role = Role.DropdownList) { open = true }
                .padding(start = 16.dp, end = 8.dp)
                .testTag("audienceDropdown"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Show: ${selected.title}", style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ExerciseAudience.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.title) },
                    onClick = { onPick(option); open = false },
                    modifier = Modifier.testTag("audienceOption_${option.name}")
                )
            }
        }
    }
}
