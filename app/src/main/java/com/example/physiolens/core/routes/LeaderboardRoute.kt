package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.leaderboard.ConsistencyBoardScreen
import com.example.physiolens.leaderboard.viewmodel.ConsistencyBoardViewModel

/** The opt-in consistency board (FR-114). [hasUsername]: taking part needs the username others will see. */
@Composable
fun LeaderboardRoute(
    myUid: String,
    hasUsername: Boolean = true,
    vm: ConsistencyBoardViewModel = hiltViewModel()
) {
    val state = vm.state.collectAsStateWithLifecycle().value
    LaunchedEffect(myUid, hasUsername) { vm.bind(myUid, hasUsername) }
    ConsistencyBoardScreen(state = state, onOptIn = vm::setOptIn)
}
