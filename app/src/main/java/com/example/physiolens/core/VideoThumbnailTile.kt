package com.example.physiolens.core

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A 9:16 preview of a video (the frame at [frameTimeMs]) with a play icon and the title underneath,
 * as in the original profile grid. While [videoUrl] is null or its frame cannot be read, a plain tile
 * with an exercise icon is shown (bundled demo exercises have no video address).
 */
@Composable
fun VideoThumbnailTile(
    videoUrl: String?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    frameTimeMs: Long = 1_000L,
    /** A short label drawn over the preview, such as "Draft". */
    badge: String? = null,
    /** Like and comment counts drawn over the preview; null hides them. */
    likes: Int? = null,
    comments: Int? = null
) {
    var bitmap by remember(videoUrl, frameTimeMs) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(videoUrl, frameTimeMs) { mutableStateOf(false) }

    LaunchedEffect(videoUrl, frameTimeMs) {
        if (videoUrl.isNullOrBlank()) return@LaunchedEffect
        val frame = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(videoUrl, emptyMap())
                    retriever.getFrameAtTime(frameTimeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L)
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
        bitmap = frame
        failed = frame == null
    }

    Column(modifier = modifier.clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick)) {
        Box(
            modifier = Modifier
                .aspectRatio(9f / 16f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            val frame = bitmap
            when {
                frame != null -> Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                videoUrl.isNullOrBlank() || failed -> Icon(
                    Icons.Outlined.FitnessCenter,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                    modifier = Modifier.size(32.dp)
                )
                else -> Box(Modifier.fillMaxSize().shimmer())
            }
            badge?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            if (likes != null && comments != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "$likes likes, $comments comments" },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Text("$likes", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(start = 2.dp))
                    Icon(Icons.Filled.ChatBubble, contentDescription = null, tint = Color.White, modifier = Modifier.padding(start = 8.dp).size(12.dp))
                    Text("$comments", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(start = 2.dp))
                }
            }
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(18.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )
    }
}
