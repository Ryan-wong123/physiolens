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
    painVm: com.example.physiolens.progress.PainLogViewModel = hiltViewModel(),
    socialVm: ExerciseSocialViewModel = hiltViewModel(),
    /**
     * Opens this exercise straight away, as when it is started from today's plan (US2). Leaving the
     * exercise then calls [onExit] instead of showing the list.
     */
    startExerciseId: String? = null,
    /** The program enrollment the sessions count towards. */
    enrollmentId: String? = null,
    onExit: ((unavailable: Boolean) -> Unit)? = null
) {
    val list by listVm.state.collectAsStateWithLifecycle()
    val audioOn by listVm.audioOn.collectAsStateWithLifecycle(initialValue = true)
    LaunchedEffect(uid) { listVm.syncPending(uid) }

    var pane by rememberSaveable { mutableStateOf(if (startExerciseId != null) ExercisePane.DETAIL else ExercisePane.LIST) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(startExerciseId) }
    var timerReason by rememberSaveable { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<SavedSession?>(null) }
    val changeNotice by listVm.changeNotice.collectAsStateWithLifecycle()
    val demo by listVm.demo.collectAsStateWithLifecycle()
    val feedUrls by listVm.feedUrls.collectAsStateWithLifecycle()
    // The feed's drop-downs live here so they survive opening an exercise and coming back.
    var areaFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var goalFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var difficultyFilter by rememberSaveable { mutableStateOf<Int?>(null) }
    // The exercise a session started with. A newer version arriving in the list does not
    // change a session in progress (FR-095); it is used the next time the exercise is opened.
    var pinned by remember { mutableStateOf<Exercise?>(null) }
    val listed = list.exercises.firstOrNull { it.id == selectedId }
    val exercise = if (pane == ExercisePane.LIVE || pane == ExercisePane.TIMER || pane == ExercisePane.SUMMARY) pinned ?: listed else listed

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

    // The demo video is looked up when an exercise's detail shows (FR-011, FR-012).
    LaunchedEffect(pane, exercise?.id) {
        if (pane == ExercisePane.DETAIL) exercise?.let { listVm.loadDemo(it) }
    }

    BackHandler(enabled = pane == ExercisePane.DETAIL || pane == ExercisePane.SUMMARY) { backToList() }

    if (pane != ExercisePane.LIST && exercise == null && !list.loading) {
        // The exercise is not in the list (hidden, withdrawn or the library could not be read).
        LaunchedEffect(Unit) { leave(unavailable = true) }
        return
    }

    when (pane) {
        ExercisePane.LIST -> {
            val feedSocial by socialVm.state.collectAsStateWithLifecycle()
            ExerciseLibraryScreen(
                state = list,
                audioOn = audioOn,
                onAudio = listVm::setAudio,
                onRetry = listVm::load,
                onOpen = { selectedId = it.id; listVm.opened(uid, it); pane = ExercisePane.DETAIL },
                filter = LibraryFilter(bodyArea = areaFilter, goal = goalFilter, difficulty = difficultyFilter),
                onArea = { areaFilter = it },
                onGoal = { goalFilter = it },
                onDifficulty = { difficultyFilter = it },
                startId = selectedId,
                demoUrls = feedUrls,
                onNeedDemo = listVm::prefetchFeedDemo,
                social = feedSocial,
                myUid = uid,
                onBind = { socialVm.bind(uid, "exercises", it.id, it.likeCount) },
                onLike = socialVm::toggleLike,
                onDraft = socialVm::onDraft,
                onSend = socialVm::send,
                onDelete = socialVm::deleteComment,
                onReport = socialVm::report
            )
        }

        ExercisePane.DETAIL -> exercise?.let { ex ->
            ExerciseDetail(
                exercise = ex,
                changeNotice = changeNotice,
                onLive = { start(ex, ExercisePane.LIVE) },
                onTimer = { timerReason = null; start(ex, ExercisePane.TIMER) },
                onBack = ::backToList,
                demo = demo,
                social = {
                    val social by socialVm.state.collectAsStateWithLifecycle()
                    LaunchedEffect(uid, ex.id) { socialVm.bind(uid, "exercises", ex.id, ex.likeCount) }
                    ExerciseSocialSection(
                        state = social,
                        myUid = uid,
                        onLike = socialVm::toggleLike,
                        onDraft = socialVm::onDraft,
                        onSend = socialVm::send,
                        onDelete = socialVm::deleteComment,
                        onReport = socialVm::report
                    )
                }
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
                SessionSummaryScreen(
                    saved = current,
                    exerciseTitle = exercise?.title.orEmpty(),
                    onDone = ::backToList,
                    onLogPain = { level, note -> painVm.log(uid, level, note, current.record.sessionId) }
                )
            }
        }
    }
}
