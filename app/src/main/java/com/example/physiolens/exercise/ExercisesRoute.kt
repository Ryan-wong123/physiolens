package com.example.physiolens.exercise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.core.AnimatedEmptyState
import com.example.physiolens.progress.PainLogSheet
import com.example.physiolens.progress.PainLogViewModel

/** Which part of the Exercises tab is showing. Saved across configuration changes. */
private enum class ExercisePane { LIST, DETAIL, LIVE, TIMER, SUMMARY }

/**
 * The patient Exercises tab for Phase 4: pick an exercise, read its precautions, then do it with
 * live feedback or a timer, and see the summary. The full library (search, body areas, therapist
 * content) replaces the list with US8.
 */
@Composable
fun ExercisesRoute(
    uid: String,
    listVm: ExerciseListViewModel = hiltViewModel(),
    sessionVm: ExerciseSessionViewModel = hiltViewModel(),
    timerVm: TimerSessionViewModel = hiltViewModel(),
    /**
     * Opens this exercise straight away, as when it is started from today's plan (US2). Leaving the
     * exercise then calls [onExit] instead of showing the list.
     */
    startExerciseId: String? = null,
    /** The program enrollment the sessions count towards. */
    enrollmentId: String? = null,
    onExit: ((unavailable: Boolean) -> Unit)? = null,
    painLogVm: PainLogViewModel = hiltViewModel()
) {
    val list by listVm.state.collectAsStateWithLifecycle()
    val audioOn by listVm.audioOn.collectAsStateWithLifecycle(initialValue = true)
    LaunchedEffect(uid) { listVm.syncPending(uid) }

    var pane by rememberSaveable { mutableStateOf(if (startExerciseId != null) ExercisePane.DETAIL else ExercisePane.LIST) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(startExerciseId) }
    var timerReason by rememberSaveable { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<SavedSession?>(null) }
    val changeNotice by listVm.changeNotice.collectAsStateWithLifecycle()
    // The exercise a session started with. A newer version arriving in the list does not
    // change a session in progress (FR-095); it is used the next time the exercise is opened.
    var pinned by remember { mutableStateOf<Exercise?>(null) }
    val listed = list.exercises.firstOrNull { it.id == selectedId }
    val exercise = if (pane == ExercisePane.LIVE || pane == ExercisePane.TIMER || pane == ExercisePane.SUMMARY) pinned ?: listed else listed
    var painPromptShownFor by rememberSaveable { mutableStateOf<String?>(null) }

    fun leave(unavailable: Boolean) {
        sessionVm.close()
        timerVm.reset()
        saved = null
        timerReason = null
        pinned = null
        pane = ExercisePane.LIST
        onExit?.invoke(unavailable)
    }

    fun backToList() = leave(unavailable = false)

    // Started from the plan: the exercise is opened without a tap, so look up its change notice here.
    LaunchedEffect(startExerciseId, list.loading) {
        if (startExerciseId != null && !list.loading) {
            list.exercises.firstOrNull { it.id == startExerciseId }?.let { listVm.opened(uid, it) }
        }
    }

    fun start(ex: Exercise, next: ExercisePane) {
        pinned = ex
        listVm.started(uid, ex)
        pane = next
    }

    // Leaving the tab mid-session keeps the reps done so far (FR-027) and frees the camera.
    DisposableEffect(Unit) {
        onDispose {
            sessionVm.abandon()
            timerVm.reset()
        }
    }

    BackHandler(enabled = pane == ExercisePane.DETAIL || pane == ExercisePane.SUMMARY) { backToList() }

    if (pane != ExercisePane.LIST && exercise == null && !list.loading) {
        // The exercise is not in the list (hidden, withdrawn or the library could not be read).
        LaunchedEffect(Unit) { leave(unavailable = true) }
        return
    }

    when (pane) {
        ExercisePane.LIST -> ExerciseList(
            state = list,
            audioOn = audioOn,
            onAudio = listVm::setAudio,
            onRetry = listVm::load,
            onOpen = { selectedId = it.id; listVm.opened(uid, it); pane = ExercisePane.DETAIL }
        )

        ExercisePane.DETAIL -> exercise?.let { ex ->
            ExerciseDetail(
                exercise = ex,
                changeNotice = changeNotice,
                onLive = { start(ex, ExercisePane.LIVE) },
                onTimer = { timerReason = null; start(ex, ExercisePane.TIMER) },
                onBack = ::backToList
            )
        }

        ExercisePane.LIVE -> exercise?.let { ex ->
            ExerciseSessionScreen(
                vm = sessionVm,
                uid = uid,
                exercise = ex,
                onUseTimer = {
                    timerReason = "Counting your reps yourself: live feedback is off for this session."
                    sessionVm.close()
                    pane = ExercisePane.TIMER
                },
                onSaved = {
                    saved = sessionVm.state.value.saved
                    pane = ExercisePane.SUMMARY
                },
                onClose = ::backToList,
                enrollmentId = enrollmentId
            )
        }

        ExercisePane.TIMER -> exercise?.let { ex ->
            TimerSessionScreen(
                vm = timerVm,
                uid = uid,
                exercise = ex,
                reason = timerReason,
                onSaved = { s -> saved = s; pane = ExercisePane.SUMMARY },
                onClose = ::backToList,
                enrollmentId = enrollmentId
            )
        }

        ExercisePane.SUMMARY -> {
            // The live screen keeps updating the sync flag after saving; prefer its newest copy.
            val live by sessionVm.state.collectAsStateWithLifecycle()
            val timerSaved by timerVm.saved.collectAsStateWithLifecycle()
            val current = live.saved ?: timerSaved ?: saved
            if (current == null) {
                LaunchedEffect(Unit) { backToList() }
            } else {
                SessionSummaryScreen(saved = current, exerciseTitle = exercise?.title.orEmpty(), onDone = ::backToList)
                // T095: a skippable pain prompt right after the session, once per saved session.
                if (painPromptShownFor != current.record.sessionId) {
                    PainLogSheet(
                        sessionId = current.record.sessionId,
                        onSave = { level, note ->
                            painLogVm.save(uid, level, note, current.record.sessionId)
                            painPromptShownFor = current.record.sessionId
                        },
                        onSkip = { painPromptShownFor = current.record.sessionId }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExerciseList(
    state: ExerciseListState,
    audioOn: Boolean,
    onAudio: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onOpen: (Exercise) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().testTag("exerciseList")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text("Exercises", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text("Spoken cues", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = audioOn,
                onCheckedChange = onAudio,
                modifier = Modifier.padding(start = 8.dp).testTag("audioCuesSwitch")
            )
        }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.loadFailed && state.exercises.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).testTag("exerciseLoadError"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Exercises could not be loaded. Check your connection and try again.",
                    style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp)) { Text("Try again") }
            }
            state.exercises.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                AnimatedEmptyState(
                    icon = Icons.Outlined.FitnessCenter,
                    title = "No exercises yet",
                    message = "No physiotherapist has published exercises yet. Check back later."
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.exercises, key = { it.id }) { ex ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clickable(role = Role.Button, onClickLabel = "Open ${ex.title}") { onOpen(ex) }
                            .testTag("exercise_${ex.id}")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(ex.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            val mode = if (ex.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Timer only"
                            Text(listOf(ex.bodyArea, mode).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExerciseDetail(
    exercise: Exercise,
    changeNotice: String?,
    onLive: () -> Unit,
    onTimer: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).testTag("exerciseDetail"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(exercise.title, style = MaterialTheme.typography.headlineSmall)
        // Constitution I: content carries its author.
        if (exercise.authorUsername.isNotBlank()) {
            Text("By ${exercise.authorUsername}, physiotherapist", style = MaterialTheme.typography.bodyMedium)
        }
        // FR-095: what changed since this user last did it.
        if (changeNotice != null) {
            Card(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("exerciseChangeNotice")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Updated since you last did it", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(changeNotice, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (exercise.purpose.isNotBlank()) Text(exercise.purpose, style = MaterialTheme.typography.bodyMedium)
        if (exercise.instructions.isNotEmpty()) {
            Text("How to do it", style = MaterialTheme.typography.titleMedium)
            exercise.instructions.forEachIndexed { i, step -> Text("${i + 1}. $step", style = MaterialTheme.typography.bodyLarge) }
        }
        if (exercise.commonMistakes.isNotEmpty()) {
            Text("Common mistakes", style = MaterialTheme.typography.titleMedium)
            exercise.commonMistakes.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
        }
        // US3 scenario 4: every exercise shows its precautions before it starts.
        PrecautionsPanel(precautions = exercise.precautions)
        if (exercise.feedbackMode == FeedbackMode.LIVE) {
            Button(onClick = onLive, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startLive")) {
                Text("Start with camera feedback")
            }
            OutlinedButton(onClick = onTimer, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startTimer")) {
                Text("Use a timer instead")
            }
        } else {
            Button(onClick = onTimer, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startTimer")) {
                Text("Start")
            }
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
    }
}
