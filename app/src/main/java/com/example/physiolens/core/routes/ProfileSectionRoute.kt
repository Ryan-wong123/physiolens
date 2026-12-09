package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.core.viewmodel.AppViewModel
import com.example.physiolens.core.viewmodel.Screen
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.UserProfileScreen
import com.example.physiolens.therapist.PatientLinkRoute
import com.example.physiolens.firebase.viewmodel.ProfileViewModel
import com.example.physiolens.notification.SettingsScreen

/** Renders the profile area and switches between the profile and settings content. */
@Composable
fun ProfileSectionRoute(
    screen: Screen,
    profile: UserProfile,
    appViewModel: AppViewModel,
    profileVm: ProfileViewModel = hiltViewModel()
) {
    when (screen) {
        Screen.PROFILE -> {
            val state by profileVm.state.collectAsStateWithLifecycle()
            LaunchedEffect(profile.uid, profile.role) { profileVm.bind(profile.uid, profile.role) }
            // Content authored or linked elsewhere may have changed while the profile was out of view.
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) profileVm.refresh()
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            UserProfileScreen(
                profile = profile,
                onLogout = appViewModel::logout,
                onOpenSettings = appViewModel::openSettings,
                state = state,
                therapist = { PatientLinkRoute(uid = profile.uid, embedded = true) }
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
