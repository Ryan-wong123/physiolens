package com.example.physiolens.core.viewmodel

import com.example.physiolens.dancelibrarylist.DanceLibraryModel
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.UserRole

enum class Screen {
    AUTH, HOME, DANCE_PRACTICE, UPLOAD, COMMUNITY, PROFILE, LEADERBOARD, SETTINGS, WEEKLY_CHALLENGES,

    /** Patient tabs; placeholders until the Exercises and Progress phases. */
    EXERCISES, PROGRESS,

    /** Therapist tabs; placeholders until the authoring and patient-link phases. */
    MY_CONTENT, MY_PATIENTS,

    /** Patient "My therapist", reached from Profile. */
    MY_THERAPIST;

    /**
     * Where the system back gesture goes from this screen for a patient, or null
     * when back should leave the app (home and sign-in are the roots).
     */
    val backTarget: Screen?
        get() = backTarget(UserRole.PATIENT)

    /**
     * Where back goes for [role]. Tab destinations go to that role's root
     * (Home for patients, My Content for therapists), settings sub-screens go to
     * Profile, and the root and sign-in leave the app.
     */
    fun backTarget(role: UserRole): Screen? {
        val root = rootFor(role)
        return when {
            this == AUTH || this == root -> null
            this == SETTINGS || this == WEEKLY_CHALLENGES || this == MY_THERAPIST -> PROFILE
            else -> root
        }
    }

    companion object {
        /** The first screen after sign-in, and the root back returns to. */
        fun rootFor(role: UserRole): Screen = if (role == UserRole.THERAPIST) MY_CONTENT else HOME
    }
}

/** App colour scheme choice. Dark is the default look. */
enum class ThemeMode(val key: String, val label: String) {
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    SYSTEM("system", "System");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: DARK
    }
}

/**
 * Holds app-wide UI state such as the current screen, signed-in user, and notification settings.
 */
data class AppUiState(
    val didAuthCheck: Boolean = false,
    val profile: UserProfile? = null,
    val screen: Screen = Screen.AUTH,
    val selectedDanceItem: DanceLibraryModel? = null,
    val pushEnabled: Boolean = false,
    val notificationHour: Int = 9,
    val notificationMinute: Int = 0,
    val isUploadingProfilePhoto: Boolean = false,
    val profilePhotoUploadError: String? = null,

    // ── Deep-link state ───────────────────────────────────────────────────────
    /** True while a shared dance link is being fetched from Firestore. */
    val deepLinkLoading: Boolean = false,
    /**
     * Non-null when a deep-link fetch failed.  The UI should display this as a
     * snackbar / toast and then call [AppViewModel.clearDeepLinkError].
     */
    val deepLinkError: String? = null,
    /**
     * Dance opened from a share link. The home feed shows its video first,
     * the way TikTok/Instagram open a shared post.
     */
    val sharedDance: DanceLibraryModel? = null,
    /** Invite code from a scanned group QR code or link, waiting for the Groups screen. */
    val pendingGroupInvite: String? = null,
    /** Light/dark choice from Settings; loaded from DataStore. */
    val themeMode: ThemeMode = ThemeMode.DARK,
    /** Whether the welcome carousel was already shown; null until loaded. */
    val onboardingSeen: Boolean? = null,
) {
    val displayName: String =
        profile?.displayName?.trim().takeUnless { it.isNullOrBlank() } ?: "User"

    val isSessionReady: Boolean
        get() = didAuthCheck && profile != null
}
