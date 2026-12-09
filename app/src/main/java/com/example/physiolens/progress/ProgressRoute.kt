package com.example.physiolens.progress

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

/** The patient Progress tab: trends, logging pain and the history. System back leaves the history first. */
@Composable
fun ProgressRoute(uid: String, vm: ProgressViewModel = hiltViewModel(), consistencyVm: ConsistencyViewModel = hiltViewModel(), namesVm: ExerciseNamesViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val consistency by consistencyVm.record.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(false) }
    var logging by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    val names by namesVm.names.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(uid) { vm.bind(uid); consistencyVm.bind(uid) }
    BackHandler(enabled = history) { history = false }

    if (history) {
        SessionHistoryScreen(
            state = state,
            onBack = { history = false },
            onDeleteSession = vm::deleteSession,
            onDeleteLog = vm::deleteLog,
            onClearMessage = vm::clearMessage,
            exerciseNames = names
        )
    } else {
        ProgressScreen(
            state = state,
            consistency = consistency,
            onPeriod = vm::setPeriod,
            onLogPain = { logging = true },
            onOpenHistory = { history = true },
            onClearMessage = vm::clearMessage,
            onShareSummary = { sharing = true }
        )
    }

    if (logging) {
        PainLogSheet(
            onSave = { level, note -> vm.logPain(level, note); logging = false },
            onSkip = { logging = false }
        )
    }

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
