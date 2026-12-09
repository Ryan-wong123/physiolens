package com.example.physiolens.therapist

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.physiolens.community.InviteQr

/** The patient's "My therapist" content (US9), the Therapist tab of the profile. System back leaves the code entry first. */
@Composable
fun PatientLinkRoute(uid: String, embedded: Boolean = false, vm: PatientLinkViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(uid) { vm.bind(uid) }
    BackHandler(enabled = state.accepting) { vm.cancelAccepting() }

    PatientLinkScreen(
        state = state,
        onStartAccepting = vm::startAccepting,
        onCancelAccepting = vm::cancelAccepting,
        onCodeChange = vm::setCode,
        onLookUp = vm::lookUp,
        onScan = {
            InviteQr.scanRaw(
                context,
                onResult = { raw ->
                    val code = LinkCodes.fromScanned(raw)
                    if (code == null) vm.setCode("") else { vm.setCode(code); vm.lookUp() }
                },
                onError = { }
            )
        },
        onChoice = vm::setChoice,
        onAlertsChoice = vm::setAlertsChoice,
        onAccept = vm::accept,
        onShared = vm::setShared,
        onAlerts = vm::setAlerts,
        onAskEnd = vm::askEnd,
        onCancelEnd = vm::cancelEnd,
        onConfirmEnd = vm::confirmEnd,
        onRetry = vm::load,
        onClearMessage = vm::clearMessage,
        embedded = embedded,
        onAiChoice = vm::setAiChoice,
        onAiNotes = vm::setAiNotes
    )
}

private enum class PatientsPane { LIST, DETAIL, ASSIGN }

/** How often the therapist's patient list re-reads the links while it is on screen. */
object LinkRefresh {
    const val INTERVAL_MS = 15_000L
}

/** The therapist "My Patients" tab: list and invite, a patient's summary, and the assign flow. */
@Composable
fun TherapistPatientsRoute(
    uid: String,
    vm: MyPatientsViewModel = hiltViewModel(),
    assignVm: AssignProgramViewModel = hiltViewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val assign by assignVm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pane by rememberSaveable { mutableStateOf(PatientsPane.LIST) }
    LaunchedEffect(uid) { vm.bind(uid) }
    // Each time the screen comes into view, and every 15 s while it shows, pick up new links and
    // sharing changes. The first refresh is immediate: coming back to the tab after a patient
    // linked must not show the old, empty list (found in the spec 002 live run).
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(uid, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                vm.refresh()
                kotlinx.coroutines.delay(LinkRefresh.INTERVAL_MS)
            }
        }
    }

    // The patient may vanish (the link ended); fall back to the list.
    val selected = state.selected
    val shown = if (selected == null) PatientsPane.LIST else pane
    BackHandler(enabled = shown != PatientsPane.LIST) {
        if (shown == PatientsPane.ASSIGN) pane = PatientsPane.DETAIL else { vm.close(); pane = PatientsPane.LIST }
    }
    // After a successful assignment, return to the patient with fresh data.
    LaunchedEffect(assign.done) {
        if (assign.done) { vm.load(); pane = PatientsPane.DETAIL; assignVm.bind(uid, selected?.patientUid ?: return@LaunchedEffect) }
    }

    when (shown) {
        PatientsPane.LIST -> MyPatientsScreen(
            state = state,
            onInvite = vm::createInvite,
            onCloseInvite = vm::closeInvite,
            onShareInvite = { code ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Your PhysioLens invitation code: $code")
                }
                context.startActivity(Intent.createChooser(send, "Share code"))
            },
            onOpen = { vm.open(it); pane = PatientsPane.DETAIL },
            onRetry = vm::load,
            onClearMessage = vm::clearMessage
        )

        PatientsPane.DETAIL -> PatientDetailScreen(
            state = state,
            titles = assign.titles,
            onBack = { vm.close(); pane = PatientsPane.LIST },
            onAssign = { selected?.let { assignVm.bind(uid, it.patientUid) }; pane = PatientsPane.ASSIGN },
            onSaveNote = { vm.updateAssignment(note = it) },
            onSetStatus = { vm.updateAssignment(status = it) },
            onAskEnd = vm::askEnd,
            onCancelEnd = vm::cancelEnd,
            onEnd = { vm.endLink(); pane = PatientsPane.LIST },
            onRetrySummary = { selected?.let(vm::open) },
            onClearMessage = vm::clearMessage,
            onDraftNote = vm::draftNote,
            onEditNote = vm::editNote,
            onCloseNote = vm::closeNote
        )

        PatientsPane.ASSIGN -> AssignProgramScreen(
            state = assign,
            patientName = selected?.patientUsername?.let { "@$it" } ?: "this patient",
            onBack = { pane = PatientsPane.DETAIL },
            onChoose = assignVm::choose,
            onBackToList = assignVm::back,
            onSets = assignVm::changeSets,
            onReps = assignVm::changeReps,
            onToggleRest = assignVm::toggleRestDay,
            onNote = assignVm::setNote,
            onStartOffset = assignVm::setStartOffset,
            onAssign = assignVm::assign,
            onRetry = assignVm::load,
            onClearMessage = assignVm::clearMessage
        )
    }
}
