package com.example.physiolens.safety

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecoveryUiState(
    val loading: Boolean = true,
    val context: RecoveryContext = RecoveryContext(),
    val hasSaved: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null
) {
    val labelTooLong: Boolean get() = context.conditionLabel.length > RecoveryContext.MAX_LABEL
}

/** Edits the optional recovery context (spec FR-004). The text never goes to analytics. */
@HiltViewModel
class RecoveryContextViewModel @Inject constructor(
    private val repository: RecoveryContextRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(RecoveryUiState())
    val uiState: StateFlow<RecoveryUiState> = _uiState.asStateFlow()

    private var uid: String? = null

    fun load(newUid: String) {
        uid = newUid
        _uiState.value = RecoveryUiState()
        viewModelScope.launch {
            repository.load(newUid)
                .onSuccess { saved ->
                    _uiState.update { it.copy(loading = false, context = saved ?: RecoveryContext(), hasSaved = saved != null) }
                }
                .onFailure { _uiState.update { it.copy(loading = false, message = "Could not load your recovery details.") } }
        }
    }

    fun toggleArea(area: BodyArea) = _uiState.update {
        val areas = it.context.bodyAreas
        it.copy(context = it.context.copy(bodyAreas = if (area in areas) areas - area else areas + area), message = null)
    }

    fun setLabel(text: String) = _uiState.update { it.copy(context = it.context.copy(conditionLabel = text), message = null) }

    fun setCleared(value: Boolean) = _uiState.update { it.copy(context = it.context.copy(clinicianCleared = value), message = null) }

    fun save() {
        val id = uid ?: return
        val s = _uiState.value
        if (s.labelTooLong || s.saving) return
        _uiState.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            repository.save(id, s.context)
                .onSuccess { _uiState.update { it.copy(saving = false, hasSaved = true, message = "Saved") } }
                .onFailure { _uiState.update { it.copy(saving = false, message = "Could not save. Check your connection and try again.") } }
        }
    }

    /** Deletes the saved context and clears the form. */
    fun delete() {
        val id = uid ?: return
        _uiState.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            repository.delete(id)
                .onSuccess { _uiState.update { RecoveryUiState(loading = false, message = "Deleted") } }
                .onFailure { _uiState.update { it.copy(saving = false, message = "Could not delete. Try again.") } }
        }
    }
}
