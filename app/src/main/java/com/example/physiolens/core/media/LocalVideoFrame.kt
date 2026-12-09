package com.example.physiolens.core.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.example.physiolens.core.shimmer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads one frame of a local video; shows a shimmer while loading. */
@Composable
fun LocalVideoFrame(
    videoUri: Uri,
    frameMs: Long,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    var frame by remember(videoUri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(videoUri, frameMs) {
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, videoUri)
                    retriever.getFrameAtTime(frameMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
        if (bitmap != null) frame = bitmap
    }

    Box(modifier = modifier.clip(MaterialTheme.shapes.medium)) {
        val current = frame
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
        } else {
            Box(Modifier.fillMaxSize().shimmer())
        }
    }
}
