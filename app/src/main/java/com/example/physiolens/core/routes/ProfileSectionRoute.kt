package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.example.physiolens.therapist.TherapistContentRoute
import com.example.physiolens.firebase.viewmodel.ProfileViewModel
import com.example.physiolens.notification.SettingsScreen

/** Renders the profile area and switches between the profile and settings content. */
@Composable
fun ProfileSectionRoute(
    screen: Screen,
    profile: UserProfile,
    appViewModel: AppViewModel,
    profileVm: ProfileViewModel = hiltViewModel(),
    namesVm: com.example.physiolens.progress.ExerciseNamesViewModel = hiltViewModel()
) {
    when (screen) {
        Screen.PROFILE -> {
            val state by profileVm.state.collectAsStateWithLifecycle()
            val names by namesVm.names.collectAsStateWithLifecycle()
            // A physiotherapist editing one of their exercises from the profile; closing returns here.
            var editingId by rememberSaveable { mutableStateOf<String?>(null) }
            editingId?.let { id ->
                TherapistContentRoute(
                    uid = profile.uid,
                    username = profile.username ?: profile.displayName ?: "",
                    startExerciseId = id,
                    onExit = { editingId = null; profileVm.refresh() }
                )
                return
            }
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
                onEditExercise = { editingId = it.id },
                onDeleteExercise = { profileVm.deleteExercise(it.id) },
                onDismissMessage = profileVm::dismissMessage,
                onDeleteSession = profileVm::deleteSession,
                exerciseNames = names,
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
