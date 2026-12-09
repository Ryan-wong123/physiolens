package com.example.physiolens.exercise

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.core.CameraPreview
import com.example.physiolens.safety.ImInPainButton
import com.example.physiolens.safety.PainStopHost
import kotlinx.coroutines.delay

/**
 * The live exercise screen (US1, T042): camera, rep counter, good-form count, form cues,
 * framing advice, "I'm in pain", pause, finish, and spoken cues. Opens the timer mode when the
 * camera is refused or live feedback cannot run (T044). Camera frames stay on the phone (FR-025).
 */
@Composable
fun ExerciseSessionScreen(
    vm: ExerciseSessionViewModel,
    uid: String,
    exercise: Exercise,
    onUseTimer: () -> Unit,
    onSaved: () -> Unit,
    onClose: () -> Unit,
    /** The program enrollment this session belongs to, when it was started from today's plan. */
    enrollmentId: String? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(uid, exercise.id) { vm.bind(uid, exercise, enrollmentId) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.onCameraPermissionResult(granted)
    }
    var askedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(state.stage) {
        if (state.stage == LiveStage.NEEDS_CAMERA && !askedOnce) {
            askedOnce = true
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) vm.onCameraPermissionResult(true) else permissionLauncher.launch(Manifest.permission.CAMERA)
        }
        if (state.stage == LiveStage.SAVED) onSaved()
        if (state.stage == LiveStage.DISCARDED) onClose()
    }

    // A call or an app switch pauses the session; on return the user picks resume or discard (T046).
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.onInterrupted()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler(enabled = state.stage == LiveStage.LIVE) {
        vm.pause()
        confirmLeave = true
    }

    // Runs on the camera analysis thread (see CameraBinder).
    val analyzer = remember(vm) {
        ImageAnalysis.Analyzer { image ->
            try {
                if (vm.acceptsFrames) vm.onCameraFrame(image)
            } catch (_: Exception) {
            } finally {
                image.close()
            }
        }
    }

    ExerciseSessionContent(
        state = state,
        camera = {
            CameraPreview(
                modifier = Modifier.fillMaxSize(),
                context = context,
                lifecycleOwner = lifecycleOwner,
                analyzer = analyzer
            )
        },
        onAllowCamera = { permissionLauncher.launch(Manifest.permission.CAMERA) },
        onUseTimer = {
            vm.release()
            onUseTimer()
        },
        onPause = vm::pause,
        onResume = vm::resume,
        onFinish = vm::finish,
        onDiscard = vm::discard,
        onPain = vm::reportPain,
        onAudio = vm::setAudio,
        onClose = onClose,
        painHost = {
            vm.painFlow?.let { flow -> PainStopHost(flow = flow, onFinished = vm::onPainFinished) }
        }
    )

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("End this session?") },
            text = { Text("You can save what you have done so far, or discard it.") },
            confirmButton = {
                Button(onClick = { confirmLeave = false; vm.finish() }, modifier = Modifier.testTag("leaveSave")) {
                    Text("Finish and save")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false; vm.discard() }, modifier = Modifier.testTag("leaveDiscard")) {
                        Text("Discard")
                    }
                    TextButton(onClick = { confirmLeave = false; vm.resume() }, modifier = Modifier.testTag("leaveKeepGoing")) {
                        Text("Keep going")
                    }
                }
            }
        )
    }
}

/**
 * The screen without the camera and view model, so UI tests can drive it with plain state
 * (T036). [camera] draws the preview; [painHost] draws the pain dialog when one is open.
 */
@Composable
fun ExerciseSessionContent(
    state: ExerciseSessionScreenState,
    camera: @Composable () -> Unit,
    onAllowCamera: () -> Unit,
    onUseTimer: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
    onPain: () -> Unit,
    onAudio: (Boolean) -> Unit,
    onClose: () -> Unit,
    painHost: @Composable () -> Unit = {}
) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black).testTag("exerciseSession")) {
        when (state.stage) {
            LiveStage.LOADING, LiveStage.SAVED, LiveStage.DISCARDED -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }

            LiveStage.NEEDS_CAMERA -> MessagePanel(
                title = "Camera needed for live feedback",
                body = "PhysioLens uses the camera to count your reps and check your form. " +
                    "The video stays on this phone and is never saved or uploaded.",
                primary = "Allow camera" to onAllowCamera,
                secondary = "Use timer instead" to onUseTimer,
                onClose = onClose,
                tag = "needsCamera"
            )

            LiveStage.UNAVAILABLE -> MessagePanel(
                title = "Live feedback unavailable",
                body = (state.unavailableReason ?: ExerciseSessionViewModel.MSG_NO_REFERENCE) +
                    " You can still do the exercise with a timer.",
                primary = "Use timer instead" to onUseTimer,
                secondary = null,
                onClose = onClose,
                tag = "liveUnavailable"
            )

            LiveStage.LIVE -> LiveLayer(state, camera, onUseTimer, onPause, onResume, onFinish, onPain, onAudio)
        }

        if (state.stage == LiveStage.LIVE && state.live.askResumeOrDiscard) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Session paused") },
                text = { Text("You left the app, so the session was paused. Resume when you are ready, or discard it.") },
                confirmButton = { Button(onClick = onResume, modifier = Modifier.testTag("resumeAfterInterrupt")) { Text("Resume") } },
                dismissButton = { TextButton(onClick = onDiscard, modifier = Modifier.testTag("discardAfterInterrupt")) { Text("Discard") } }
            )
        }
        painHost()
    }
}

@Composable
private fun LiveLayer(
    state: ExerciseSessionScreenState,
    camera: @Composable () -> Unit,
    onUseTimer: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onPain: () -> Unit,
    onAudio: (Boolean) -> Unit
) {
    val live = state.live
    val session = live.session
    Box(modifier = Modifier.fillMaxSize()) {
        camera()
        live.session.overlay?.let { PoseSkeletonOverlay(it) }

        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top: title and the spoken-cues switch.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    state.exercise?.title.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onAudio(!state.audioOn) },
                    modifier = Modifier.testTag("audioToggle").semantics {
                        contentDescription = if (state.audioOn) "Spoken cues on. Turn off" else "Spoken cues off. Turn on"
                    }
                ) {
                    Icon(
                        if (state.audioOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = null,
                        tint = Color.White
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FramingBanner(state)
                CueBanner(live.session.lastCue)
                live.notice?.let { notice ->
                    Banner(text = notice, tag = "governorNotice")
                    if (live.suggestTimerMode) {
                        OutlinedButton(onClick = onUseTimer, modifier = Modifier.heightIn(min = 48.dp).testTag("useTimerSuggested")) {
                            Text("Use timer mode", color = Color.White)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "${session.repsTotal}",
                        color = Color.White,
                        fontSize = 72.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .testTag("repCount")
                            .semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = "${session.repsTotal} reps, ${session.repsGood} with good form"
                            }
                    )
                    Spacer(Modifier.padding(6.dp))
                    Column {
                        Text("reps", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${session.repsGood} with good form",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("goodCount")
                        )
                    }
                }
                session.holdRemainingMs?.let { left ->
                    Text(
                        "Hold ${(left + 999) / 1000} s",
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.testTag("holdTimer")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (live.pausedFor == null) {
                        OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("pauseButton")) {
                            Text("Pause", color = Color.White)
                        }
                    } else if (!live.askResumeOrDiscard) {
                        Button(onClick = onResume, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("resumeButton")) {
                            Text("Resume")
                        }
                    }
                    Button(onClick = onFinish, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("finishButton")) {
                        Text("Finish")
                    }
                }
                ImInPainButton(onClick = onPain, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FramingBanner(state: ExerciseSessionScreenState) {
    val session = state.live.session
    val text = when (session.status) {
        SessionStatus.FRAMING -> session.framingMessage.ifEmpty { "Hold still, getting ready…" }
        SessionStatus.TRACKING_LOST -> "Paused: " + session.framingMessage.ifEmpty { FramingChecker.MSG_GENERIC }
        SessionStatus.PAUSED -> if (state.live.pausedFor == PauseReason.PAIN) "Paused for pain" else "Paused"
        else -> null
    } ?: return
    Banner(text = text, tag = "framingMessage", strong = true)
    if (session.status == SessionStatus.FRAMING && state.cameraHint.isNotBlank()) {
        Banner(text = state.cameraHint, tag = "cameraHint")
    }
    if (session.severalPeople) {
        Banner(text = "More than one person in view: following the one in the middle", tag = "severalPeople")
    }
}

/** Shows the latest form cue for a few seconds. */
@Composable
private fun CueBanner(cue: FormCue?) {
    var visible by remember { mutableStateOf<FormCue?>(null) }
    LaunchedEffect(cue) {
        visible = cue
        if (cue != null) {
            delay(CUE_VISIBLE_MS)
            visible = null
        }
    }
    val shown = visible ?: return
    Banner(
        text = shown.text,
        tag = "formCue",
        strong = true,
        color = if (shown.severity == RuleSeverity.INFO) Color(0xCC1E3A5F) else Color(0xCC8A2E1C)
    )
}

@Composable
private fun Banner(text: String, tag: String, strong: Boolean = false, color: Color = Color(0xB3000000)) {
    Surface(color = color, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        // The tag sits on the Text: a Surface does not merge its children's text into its own node.
        Text(
            text,
            color = Color.White,
            style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp).testTag(tag).semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun MessagePanel(
    title: String,
    body: String,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>?,
    onClose: () -> Unit,
    tag: String
) {
    Surface(modifier = Modifier.fillMaxSize().testTag(tag)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, style = MaterialTheme.typography.bodyLarge)
            Button(onClick = primary.second, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(primary.first) }
            secondary?.let { (label, action) ->
                OutlinedButton(onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(label) }
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
        }
    }
}

private const val CUE_VISIBLE_MS = 3_000L
