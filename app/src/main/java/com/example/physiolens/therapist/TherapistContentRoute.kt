package com.example.physiolens.therapist

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class ContentPane { LIST, VERIFY, EXERCISE, REVIEW, PROGRAM }

/**
 * The therapist "My Content" tab (US8): list, verification, exercise wizard, reference review
 * and program builder. System back returns to the list from any sub-screen.
 */
@Composable
fun TherapistContentRoute(
    uid: String,
    username: String,
    listVm: MyContentViewModel = hiltViewModel(),
    editorVm: ExerciseEditorViewModel = hiltViewModel(),
    reviewVm: ReferenceReviewViewModel = hiltViewModel(),
    programVm: ProgramBuilderViewModel = hiltViewModel(),
    /** Opens this exercise's editor straight away, as when it is edited from the profile. */
    startExerciseId: String? = null,
    /** Called instead of showing the list when the editor is closed; null keeps the normal list. */
    onExit: (() -> Unit)? = null
) {
    var pane by rememberSaveable { mutableStateOf(if (startExerciseId != null) ContentPane.EXERCISE else ContentPane.LIST) }
    var exerciseId by rememberSaveable { mutableStateOf<String?>(startExerciseId) }
    var exerciseTitle by rememberSaveable { mutableStateOf("") }
    var programId by rememberSaveable { mutableStateOf<String?>(null) }
    // One value per tap on "New exercise" / "New program", so each starts blank (survives rotation).
    var newSession by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(uid) { listVm.bind(uid) }
    // Coming back to the app after an administrator decided: pick up the new status without a manual check.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { listVm.recheckVerification() }

    fun backToList() {
        if (onExit != null) {
            onExit()
            return
        }
        pane = ContentPane.LIST
        listVm.reload()
    }
    BackHandler(enabled = pane != ContentPane.LIST) { backToList() }

    when (pane) {
        ContentPane.LIST -> {
            val state by listVm.state.collectAsStateWithLifecycle()
            MyContentScreen(
                state = state,
                onVerify = { pane = ContentPane.VERIFY },
                onNewExercise = {
                    exerciseId = null; newSession = java.util.UUID.randomUUID().toString()
                    editorVm.bind(uid, username, null, newSession); pane = ContentPane.EXERCISE
                },
                onOpenExercise = { exerciseId = it.id; editorVm.bind(uid, username, it.id); pane = ContentPane.EXERCISE },
                onReviewReference = { exerciseId = it.id; exerciseTitle = it.title; pane = ContentPane.REVIEW },
                onPublishExercise = { e, publish -> listVm.publishExercise(e.id, publish) },
                onDeleteExercise = { listVm.deleteExercise(it.id) },
                onNewProgram = {
                    programId = null; newSession = java.util.UUID.randomUUID().toString()
                    programVm.bind(uid, username, null, newSession); pane = ContentPane.PROGRAM
                },
                onOpenProgram = { programId = it.id; programVm.bind(uid, username, it.id); pane = ContentPane.PROGRAM },
                onPublishProgram = { p, publish -> listVm.publishProgram(p.id, publish) },
                onDeleteProgram = { listVm.deleteProgram(it.id) },
                onRetry = listVm::reload,
                onDismissMessage = listVm::dismissMessage
            )
        }

        ContentPane.VERIFY -> VerificationRoute(uid = uid, onBack = ::backToList)

        ContentPane.EXERCISE -> {
            LaunchedEffect(exerciseId, newSession) { editorVm.bind(uid, username, exerciseId, newSession) }
            val state by editorVm.state.collectAsStateWithLifecycle()
            ExerciseAuthoringRoute(
                state = state,
                vm = editorVm,
                onReviewReference = { e -> exerciseId = e.id; exerciseTitle = e.title; pane = ContentPane.REVIEW },
                onClose = ::backToList
            )
        }

        ContentPane.REVIEW -> {
            val id = exerciseId
            if (id == null) {
                LaunchedEffect(Unit) { backToList() }
            } else {
                LaunchedEffect(id) { reviewVm.bind(uid, id) }
                val state by reviewVm.state.collectAsStateWithLifecycle()
                ReferenceReviewScreen(
                    exerciseTitle = exerciseTitle,
                    state = state,
                    onAdjust = reviewVm::adjust,
                    onChooseJoint = reviewVm::choosePrimary,
                    onChoosePerson = reviewVm::choosePerson,
                    onRuleCue = reviewVm::editRuleCue,
                    onRuleRange = reviewVm::setRuleRange,
                    onRemoveRule = reviewVm::removeRule,
                    onHumanCount = reviewVm::setHumanCount,
                    onCameraHint = reviewVm::setCameraHint,
                    onApprove = reviewVm::approve,
                    onTimerOnly = reviewVm::timerOnly,
                    onBack = ::backToList,
                    onRetry = reviewVm::retryAnalysis
                )
            }
        }

        ContentPane.PROGRAM -> {
            LaunchedEffect(programId, newSession) { programVm.bind(uid, username, programId, newSession) }
            val state by programVm.state.collectAsStateWithLifecycle()
            ProgramBuilderScreen(
                state = state,
                onEdit = programVm::edit,
                onDuration = programVm::setDuration,
                onWeek = programVm::selectWeek,
                onCopyPreviousWeek = programVm::copyPreviousWeek,
                onAddDay = programVm::addDay,
                onRemoveDay = programVm::removeDay,
                onToggleRestDay = programVm::toggleRestDay,
                onAddItem = programVm::addItem,
                onRemoveItem = programVm::removeItem,
                onUpdateItem = programVm::updateItem,
                onChangeNote = programVm::setChangeNote,
                onSave = programVm::save,
                onClose = ::backToList
            )
        }
    }
}
