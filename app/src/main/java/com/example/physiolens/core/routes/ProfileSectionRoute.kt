package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import com.example.physiolens.core.viewmodel.AppViewModel
import com.example.physiolens.core.viewmodel.Screen
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.UserProfileScreen
import com.example.physiolens.notification.SettingsScreen

/** Renders the profile area and switches between the profile and settings content. */
@Composable
fun ProfileSectionRoute(
    screen: Screen,
    profile: UserProfile,
    appViewModel: AppViewModel
) {
    when (screen) {
        Screen.PROFILE -> {
            UserProfileScreen(
                profile = profile,
                onLogout = appViewModel::logout,
                onOpenSettings = appViewModel::openSettings,
                onOpenMyTherapist = appViewModel::openMyTherapist,
                onOpenBoard = appViewModel::openLeaderboard
            )
        }

        Screen.SETTINGS -> {
            SettingsScreen(
                appViewModel = appViewModel,
                profile = profile,
                onBack = appViewModel::openProfile,
                onLogout = appViewModel::logout
            )
        }

        else -> Unit
    }
}
