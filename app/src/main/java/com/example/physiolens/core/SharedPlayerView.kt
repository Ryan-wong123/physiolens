package com.example.physiolens.core

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Handles shared player view. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun SharedPlayerView(
    exoPlayer: ExoPlayer,
    modifier: Modifier = Modifier,
    useController: Boolean = false
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                this.useController = useController
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                keepScreenOn = true
            }
        },
        update = { view ->
            view.player = exoPlayer
            view.useController = useController
            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            view.keepScreenOn = true
        }
    )
}

/** The playback speeds offered on an exercise demo (FR-012): normal, half and quarter speed. */
object DemoSpeeds {
    val options: List<Float> = listOf(1f, 0.5f, 0.25f)

    fun label(speed: Float): String = when (speed) {
        1f -> "Normal speed"
        0.5f -> "Half speed"
        0.25f -> "Quarter speed"
        else -> "${speed}x"
    }
}

/**
 * An exercise demonstration with play and pause, a choice of reduced speeds and a replay button
 * (T109, FR-012). The player is released when the video address changes or the screen leaves.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun DemoPlayer(url: String, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var speed by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(1f) }
    val player = androidx.compose.runtime.remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            playWhenReady = false
            prepare()
        }
    }
    androidx.compose.runtime.DisposableEffect(player) { onDispose { player.release() } }
    androidx.compose.runtime.LaunchedEffect(speed, player) { player.setPlaybackSpeed(speed) }

    androidx.compose.foundation.layout.Column(
        modifier = modifier.testTag("demoPlayerBox"),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
    ) {
        SharedPlayerView(
            exoPlayer = player,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .testTag("demoPlayer"),
            useController = true
        )
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            DemoSpeeds.options.forEach { option ->
                androidx.compose.material3.FilterChip(
                    selected = speed == option,
                    onClick = { speed = option },
                    label = { androidx.compose.material3.Text(DemoSpeeds.label(option)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("demoSpeed_$option")
                )
            }
        }
        androidx.compose.material3.OutlinedButton(
            onClick = {
                player.seekTo(0)
                player.play()
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("demoReplay")
        ) { androidx.compose.material3.Text("Replay") }
    }
}
