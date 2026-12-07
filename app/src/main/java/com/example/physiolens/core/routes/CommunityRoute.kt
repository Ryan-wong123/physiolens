package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.physiolens.community.GroupsScreen
import com.example.physiolens.community.viewmodel.GroupsViewModel
import com.example.physiolens.firebase.UserProfile

@Composable
fun CommunityRoute(
    profile: UserProfile,
    onOpenDance: (String) -> Unit,
    pendingInviteCode: String?,
    onInviteHandled: () -> Unit,
    vm: GroupsViewModel = hiltViewModel()
) {
    GroupsScreen(
        profile = profile,
        vm = vm,
        onOpenDance = onOpenDance,
        pendingInviteCode = pendingInviteCode,
        onInviteHandled = onInviteHandled
    )
}
