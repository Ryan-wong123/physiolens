package com.example.physiolens.program

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.exercise.ExercisesRoute

/** An exercise the person started from today's plan. Saved across configuration changes. */
private data class StartedFromPlan(val exerciseId: String, val enrollmentId: String)

/**
 * The Home tab for a person following a program (US2): choose a program the first time, then
 * today's plan. Starting an exercise from the plan opens the same guided flow as the Exercises tab,
 * and what is saved counts towards the plan.
 */
@Composable
fun ProgramHomeRoute(
    uid: String,
    modifier: Modifier = Modifier,
    vm: EnrollmentViewModel = hiltViewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(uid) { vm.bind(uid) }
    // A new day may have started while the app was in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    var started by rememberSaveable(stateSaver = StartedSaver) { mutableStateOf<StartedFromPlan?>(null) }
    var exerciseNotice by remember { mutableStateOf<String?>(null) }

    val current = started
    // The modifier carries the room the floating navigation bar takes (Home is drawn full-bleed).
    Box(modifier = modifier.fillMaxSize()) {
        if (current != null) {
            ExercisesRoute(
                uid = uid,
                startExerciseId = current.exerciseId,
                enrollmentId = current.enrollmentId,
                onExit = { unavailable ->
                    started = null
                    if (unavailable) exerciseNotice = "That exercise is not available right now. Check your connection and try again."
                }
            )
        } else {
            val shown = if (exerciseNotice != null) state.copy(message = exerciseNotice) else state
            ProgramHomeScreen(
                state = shown,
                onOpen = vm::select,
                onCloseDetail = vm::closeDetail,
                onStartProgram = vm::startProgram,
                onCloseBrowse = vm::closeBrowse,
                onRetryPrograms = vm::openBrowse,
                onRetryLoad = vm::load,
                actions = TodayPlanActions(
                    onStartExercise = { item ->
                        exerciseNotice = null
                        state.enrollment?.let { started = StartedFromPlan(item.item.exerciseId, it.id) }
                    },
                    onPause = vm::pause,
                    onResume = vm::resume,
                    onRestart = vm::restart,
                    onStop = vm::stop,
                    onChooseAnother = vm::openBrowse,
                    onShowUpdate = vm::showUpdateNotice,
                    onClearMessage = { exerciseNotice = null; vm.clearMessage() }
                ),
                onAcceptUpdate = vm::acceptUpdate,
                onLaterUpdate = vm::dismissUpdateNotice
            )
        }
    }
}

private val StartedSaver = androidx.compose.runtime.saveable.Saver<StartedFromPlan?, ArrayList<String>>(
    save = { it?.let { s -> arrayListOf(s.exerciseId, s.enrollmentId) } ?: arrayListOf() },
    restore = { if (it.size == 2) StartedFromPlan(it[0], it[1]) else null }
)

/** The stateless Home content: loading, error, choose a program, program detail, or today's plan. */
@Composable
fun ProgramHomeScreen(
    state: ProgramHomeState,
    onOpen: (Program) -> Unit,
    onCloseDetail: () -> Unit,
    onStartProgram: (Program) -> Unit,
    onCloseBrowse: () -> Unit,
    onRetryPrograms: () -> Unit,
    onRetryLoad: () -> Unit,
    actions: TodayPlanActions,
    onAcceptUpdate: () -> Unit,
    onLaterUpdate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selected = state.selected
    BackHandler(enabled = selected != null) { onCloseDetail() }
    BackHandler(enabled = selected == null && state.showBrowse && state.enrollment != null) { onCloseBrowse() }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> Box(Modifier.fillMaxSize().testTag("programHomeLoading"), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.loadFailed -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).testTag("programHomeError"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Your program could not be loaded. Check your connection and try again.")
                OutlinedButton(onClick = onRetryLoad, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp).testTag("programHomeRetry")) {
                    Text("Try again")
                }
            }
            selected != null -> Column(Modifier.fillMaxSize()) {
                MessageBanner(state.message, actions.onClearMessage)
                ProgramDetailScreen(
                    program = selected,
                    titles = state.titles,
                    busy = state.busy,
                    onStart = { onStartProgram(selected) },
                    onBack = onCloseDetail,
                    modifier = Modifier.weight(1f)
                )
            }
            state.showBrowse -> Column(Modifier.fillMaxSize()) {
                MessageBanner(state.message, actions.onClearMessage)
                ProgramBrowseScreen(
                    state = state,
                    onOpen = onOpen,
                    onRetry = onRetryPrograms,
                    onClose = if (state.enrollment != null) onCloseBrowse else null,
                    modifier = Modifier.weight(1f)
                )
            }
            else -> TodayPlanScreen(state = state, actions = actions)
        }
    }

    val update = state.update
    if (state.updateNoticeOpen && update != null) {
        ChangeNoticeDialog(update = update, busy = state.busy, onAccept = onAcceptUpdate, onLater = onLaterUpdate)
    }
}

/** A short message above the program list or detail (the plan screen shows its own). */
@Composable
private fun MessageBanner(message: String?, onClear: () -> Unit) {
    if (message == null) return
    Card(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}.testTag("programMessage")) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
        }
    }
}
