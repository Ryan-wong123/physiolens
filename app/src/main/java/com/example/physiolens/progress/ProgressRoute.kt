package com.example.physiolens.progress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The patient Progress tab: trends and a shareable summary. Pain is logged during a session. */
@Composable
fun ProgressRoute(uid: String, vm: ProgressViewModel = hiltViewModel(), consistencyVm: ConsistencyViewModel = hiltViewModel(), namesVm: ExerciseNamesViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val consistency by consistencyVm.record.collectAsStateWithLifecycle()
    var sharing by rememberSaveable { mutableStateOf(false) }
    val names by namesVm.names.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(uid) { vm.bind(uid); consistencyVm.bind(uid) }

    ProgressScreen(
        state = state,
        consistency = consistency,
        onPeriod = vm::setPeriod,
        onClearMessage = vm::clearMessage,
        onShareSummary = { sharing = true }
    )

    if (sharing) {
        ShareSummaryDialog(
            state = state,
            exerciseNames = names,
            now = System.currentTimeMillis(),
            onShare = { summary -> shareSummaryText(context, summary); sharing = false },
            onDismiss = { sharing = false }
        )
    }
}
