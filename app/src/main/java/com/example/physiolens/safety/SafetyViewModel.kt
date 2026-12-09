package com.example.physiolens.safety

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.firebase.UserRole
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the acknowledgement gate stands for the signed-in user. */
enum class SafetyStatus { UNKNOWN, NEEDED, DONE }

data class SafetyUiState(
    val status: SafetyStatus = SafetyStatus.UNKNOWN,
    val understood: Boolean = false,
    val readiness: Readiness? = null,
    val saving: Boolean = false,
    val role: UserRole = UserRole.PATIENT
) {
    /** Physiotherapists have no readiness check to answer: it asks whether a clinician cleared the person to exercise. */
    val asksReadiness: Boolean get() = role != UserRole.THERAPIST

    /** The button is enabled only after the notice is understood and, for patients, the check is answered. */
    val canAcknowledge: Boolean get() = understood && (!asksReadiness || readiness != null) && !saving

    /** Extra advice shown when the person is not sure or not cleared. */
    val showClearanceAdvice: Boolean get() = readiness?.needsAdvice == true
}

/** Drives the safety notice and readiness check (spec FR-002, SC-004). */
@HiltViewModel
class SafetyViewModel @Inject constructor(
    private val repository: SafetyRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SafetyUiState())
    val uiState: StateFlow<SafetyUiState> = _uiState.asStateFlow()

    private var uid: String? = null

    /** Looks up the acknowledgement for [newUid]; resets when the account changes. */
    fun bind(newUid: String, role: UserRole = UserRole.PATIENT) {
        if (uid == newUid) {
            _uiState.update { it.copy(role = role) }
            return
        }
        uid = newUid
        _uiState.value = SafetyUiState(role = role)
        viewModelScope.launch {
            val version = runCatching { repository.acknowledgedVersion(newUid) }.getOrNull()
            if (uid != newUid) return@launch
            _uiState.update {
                it.copy(status = if (SafetyGate.needsNotice(version)) SafetyStatus.NEEDED else SafetyStatus.DONE)
            }
        }
    }

    /** Forget the account on sign-out so the next person starts clean. */
    fun unbind() {
        uid = null
        _uiState.value = SafetyUiState()
    }

    fun setUnderstood(value: Boolean) = _uiState.update { it.copy(understood = value) }

    fun setReadiness(value: Readiness) = _uiState.update { it.copy(readiness = value) }

    /** Records the acknowledgement. The gate opens even when the server write has to wait for the network. */
    fun acknowledge() {
        val id = uid ?: return
        if (!_uiState.value.canAcknowledge) return
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching { repository.acknowledge(id) }
            if (uid == id) _uiState.update { it.copy(status = SafetyStatus.DONE, saving = false) }
        }
    }
}
