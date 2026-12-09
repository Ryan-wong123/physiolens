package com.example.physiolens.core.viewmodel

import com.example.physiolens.core.telemetry.Telemetry
import com.example.physiolens.core.telemetry.NoOpTelemetry
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.core.LocalUserFiles
import com.example.physiolens.firebase.AutoRetryUploaderService
import com.example.physiolens.firebase.repository.FirebaseAuthRepository
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.UserRole
import com.example.physiolens.notification.NotificationPreferencesDataStore
import com.example.physiolens.notification.PushTokens
import com.example.physiolens.notification.ReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val authRepository: FirebaseAuthRepository,
    private val retryUploader: AutoRetryUploaderService,
    private val settings: NotificationPreferencesDataStore,
    private val reminderScheduler: ReminderScheduler,
    private val pushTokens: PushTokens,
    private val telemetry: Telemetry = NoOpTelemetry
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    /** Group invite code from a link that arrived before sign-in. */
    private var pendingInviteCode: String? = null

    /** A group-invitation push was tapped before auth was ready. */
    private var pendingOpenGroups = false

    init {
        // Push notifications: save this device's token for whoever signs in.
        viewModelScope.launch {
            _uiState
                .map { it.profile?.uid }
                .distinctUntilChanged()
                .collect { uid ->
                    // Analytics and crash reports carry the user's id (never their name or email).
                    telemetry.setUserId(uid?.takeIf { it.isNotBlank() })
                    if (!uid.isNullOrBlank()) pushTokens.register(uid)
                }
        }

        viewModelScope.launch {
            val p = authRepository.getCurrentUserProfile()
            _uiState.update {
                it.copy(
                    profile = p,
                    screen = if (p == null) Screen.AUTH else Screen.rootFor(p.role),
                    didAuthCheck = true
                )
            }

            if (p != null) {
                retryUploader.retryUnsyncedSessions(p.uid)
                consumePendingInvite()
            }
        }

        viewModelScope.launch {
            settings.pushEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(pushEnabled = enabled) }
            }
        }

        viewModelScope.launch {
            settings.onboardingSeenFlow.collect { seen ->
                _uiState.update { it.copy(onboardingSeen = seen) }
            }
        }

        viewModelScope.launch {
            settings.themeModeFlow.collect { key ->
                _uiState.update { it.copy(themeMode = ThemeMode.fromKey(key)) }
            }
        }

        viewModelScope.launch {
            settings.notificationTimeFlow.collect { (hour, minute) ->
                _uiState.update {
                    it.copy(
                        notificationHour = hour,
                        notificationMinute = minute
                    )
                }
            }
        }
    }

    /** Updates whether daily reminder notifications are enabled and reschedules them if needed. */
    fun setPushEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setPushEnabled(enabled)
            reminderScheduler.rescheduleFromPreferences()
        }
    }

    /** Saves the preferred reminder time and refreshes the scheduled notification when enabled. */
    fun setNotificationTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            settings.setNotificationTime(hour, minute)
            if (_uiState.value.pushEnabled) {
                reminderScheduler.rescheduleFromPreferences()
            }
        }
    }

    /** Uploads a new profile photo and updates the current user profile state with the result. */
    fun uploadProfilePhoto(imageUri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUploadingProfilePhoto = true,
                    profilePhotoUploadError = null
                )
            }

            val result = authRepository.uploadProfilePhoto(imageUri)

            _uiState.update { current ->
                if (result.isSuccess) {
                    current.copy(
                        profile = result.getOrThrow(),
                        isUploadingProfilePhoto = false,
                        profilePhotoUploadError = null
                    )
                } else {
                    current.copy(
                        isUploadingProfilePhoto = false,
                        profilePhotoUploadError = result.exceptionOrNull()?.message
                            ?: "Failed to upload profile photo"
                    )
                }
            }
        }
    }

    /** Clears the current profile photo upload error after it has been shown to the user. */
    fun clearProfilePhotoUploadError() {
        _uiState.update { it.copy(profilePhotoUploadError = null) }
    }

    /** Stores the authenticated user and sends the app to the home screen. */
    fun onAuthed(profile: UserProfile) {
        _uiState.update { it.copy(profile = profile, screen = Screen.rootFor(profile.role)) }
        // Upload any sessions this account saved offline before signing out.
        viewModelScope.launch { runCatching { retryUploader.retryUnsyncedSessions(profile.uid) } }
        consumePendingInvite()
    }

    /**
     * Called by [MainActivity] when a group invite link (or its QR code, scanned
     * with the phone camera) is opened: shows Groups with the join prompt. While
     * signed out the code is kept until sign-in.
     */
    fun openGroupInvite(code: String) {
        val state = _uiState.value
        if (!state.didAuthCheck || state.profile == null) {
            pendingInviteCode = code
            if (state.didAuthCheck) _uiState.update { it.copy(screen = Screen.AUTH) }
            return
        }
        // Physiotherapists have no Community; the invite is dropped.
        if (state.profile.role == UserRole.THERAPIST) return
        _uiState.update { it.copy(screen = Screen.COMMUNITY, pendingGroupInvite = code) }
    }

    /** The user picked or changed their username. */
    fun onUsernameSaved(username: String) =
        _uiState.update { s -> s.copy(profile = s.profile?.copy(username = username)) }

    /** The Groups screen has taken the invite code. */
    fun clearGroupInvite() = _uiState.update { it.copy(pendingGroupInvite = null) }

    /** Called by [MainActivity] when a group invitation push notification is tapped. */
    fun openGroupInvitations() {
        val state = _uiState.value
        if (!state.didAuthCheck || state.profile == null) {
            pendingOpenGroups = true
            return
        }
        if (state.profile.role == UserRole.THERAPIST) return
        _uiState.update { it.copy(screen = Screen.COMMUNITY) }
    }

    private fun consumePendingInvite() {
        if (_uiState.value.profile?.role == UserRole.THERAPIST) {
            // No Community for physiotherapists: forget anything that was waiting for it.
            pendingOpenGroups = false
            pendingInviteCode = null
            return
        }
        if (pendingOpenGroups) {
            pendingOpenGroups = false
            _uiState.update { it.copy(screen = Screen.COMMUNITY) }
        }
        val code = pendingInviteCode ?: return
        pendingInviteCode = null
        _uiState.update { it.copy(screen = Screen.COMMUNITY, pendingGroupInvite = code) }
    }

    /** Signs the user out and resets screen state that depends on an active session. */
    fun logout() {
        authRepository.signOut()
        clearSessionState()
    }

    /**
     * Permanently deletes the account (Settings → Delete account). [onDone]
     * gets null on success (the app returns to sign-in) or an error message.
     */
    fun deleteAccount(onDone: (String?) -> Unit) {
        viewModelScope.launch {
            authRepository.deleteAccount()
                .onSuccess {
                    clearSessionState()
                    onDone(null)
                }
                .onFailure { e -> onDone(e.message ?: "Couldn't delete your account.") }
        }
    }

    /** Forgets everything tied to the signed-out account, including links waiting for sign-in. */
    private fun clearSessionState() {
        pendingInviteCode = null
        pendingOpenGroups = false
        viewModelScope.launch { LocalUserFiles.clear(appContext) }
        _uiState.update {
            it.copy(
                profile = null,
                screen = Screen.AUTH,
                pendingGroupInvite = null,
                isUploadingProfilePhoto = false,
                profilePhotoUploadError = null
            )
        }
    }

    /**
     * Returns to the signed-in user's root screen (Home for patients, My Content
     * for therapists).
     */
    fun backToHome() {
        _uiState.update {
            val root = it.profile?.let { p -> Screen.rootFor(p.role) } ?: Screen.HOME
            it.copy(screen = root)
        }
    }

    /**
     * Handles the system back gesture: goes to [Screen.backTarget].
     * Returns false on root screens so the system can close the app.
     */
    fun navigateBack(): Boolean {
        val state = _uiState.value
        val target = state.screen.backTarget(state.profile?.role ?: UserRole.PATIENT)
        when (target) {
            null -> return false
            Screen.PROFILE -> openProfile()
            else -> backToHome()
        }
        return true
    }

    /** Called when the welcome carousel is finished or skipped; it won't show again. */
    fun completeOnboarding() {
        _uiState.update { it.copy(onboardingSeen = true) }
        viewModelScope.launch { settings.setOnboardingSeen() }
    }

    /** Saves the light/dark choice from Settings. */
    fun setThemeMode(mode: ThemeMode) {
        _uiState.update { it.copy(themeMode = mode) }
        viewModelScope.launch { settings.setThemeMode(mode.key) }
    }

    /** Opens the shared community discussion screen. */
    fun openCommunity() {
        if (_uiState.value.profile?.role == UserRole.THERAPIST) return
        _uiState.update { it.copy(screen = Screen.COMMUNITY) }
    }

    /** Opens the profile: account details, consistency, board and therapist links. */
    fun openProfile() = _uiState.update { it.copy(screen = Screen.PROFILE) }

    /** Opens the settings screen for notification and profile-related preferences. */
    fun openSettings() = _uiState.update { it.copy(screen = Screen.SETTINGS) }

    /** Opens the patient Exercises tab. */
    fun openExercises() = _uiState.update { it.copy(screen = Screen.EXERCISES) }

    /** Opens the patient Progress tab. */
    fun openProgress() = _uiState.update { it.copy(screen = Screen.PROGRESS) }

    /** Opens the therapist My Content tab. */
    fun openMyContent() = _uiState.update { it.copy(screen = Screen.MY_CONTENT) }

    /** Opens the therapist My Patients tab. */
    fun openMyPatients() = _uiState.update { it.copy(screen = Screen.MY_PATIENTS) }

}
