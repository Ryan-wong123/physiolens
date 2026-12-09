package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.community.GroupsScreen
import com.example.physiolens.community.viewmodel.GroupsViewModel
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.leaderboard.ConsistencyBoardScreen
import com.example.physiolens.leaderboard.viewmodel.ConsistencyBoardViewModel

/** Community: the consistency board (FR-114) beside the person's groups. */
@Composable
fun CommunityRoute(
    profile: UserProfile,
    pendingInviteCode: String?,
    onInviteHandled: () -> Unit,
    vm: GroupsViewModel = hiltViewModel(),
    boardVm: ConsistencyBoardViewModel = hiltViewModel()
) {
    val boardState = boardVm.state.collectAsStateWithLifecycle().value
    val hasUsername = !profile.username.isNullOrBlank()
    LaunchedEffect(profile.uid, hasUsername) { boardVm.bind(profile.uid, hasUsername) }
    GroupsScreen(
        profile = profile,
        vm = vm,
        pendingInviteCode = pendingInviteCode,
        onInviteHandled = onInviteHandled,
        board = { ConsistencyBoardScreen(state = boardState, onMetric = boardVm::setMetric) }
    )
}
