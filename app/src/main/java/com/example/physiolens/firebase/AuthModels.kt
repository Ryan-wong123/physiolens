package com.example.physiolens.firebase

enum class AuthMode { LOGIN, SIGNUP }
enum class AuthProvider { EMAIL, GOOGLE }
/**
 * Sign-up preference stored in the profile (data-model.md, User profile.role). It grants
 * nothing: therapist abilities come from the verified `therapist` custom claim.
 */
enum class UserRole(val wire: String) {
    PATIENT("PATIENT"), THERAPIST("THERAPIST");

    companion object {
        /** Profiles written before roles existed (`USER`) or without a role read as patients. */
        fun fromWire(value: String?): UserRole = entries.firstOrNull { it.wire == value } ?: PATIENT
    }
}

data class UserProfile(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val role: UserRole = UserRole.PATIENT,
    val photoUrl: String? = null,
    /** Unique handle (see `Usernames`); null until the user picks one. */
    val username: String? = null,
    /** True only on the Google sign-in that created this account (for sign-up analytics). Never stored. */
    val isNewAccount: Boolean = false
)
