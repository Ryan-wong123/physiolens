package com.example.physiolens.exercise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExerciseListState(val loading: Boolean = true, val exercises: List<Exercise> = emptyList())

/** The exercises the user can start (debug demo exercises until the US8 library exists). */
@HiltViewModel
class ExerciseListViewModel @Inject constructor(
    private val catalog: ExerciseCatalog,
    private val repository: ExerciseSessionRepository,
    private val audioPrefs: ExerciseAudioPreferences
) : ViewModel() {
    private val _state = MutableStateFlow(ExerciseListState())
    val state: StateFlow<ExerciseListState> = _state.asStateFlow()
    val audioOn = audioPrefs.enabled

    private var syncedFor: String? = null

    init {
        viewModelScope.launch {
            _state.value = ExerciseListState(loading = false, exercises = runCatching { catalog.exercises() }.getOrDefault(emptyList()))
        }
    }

    /** Sends sessions saved while offline (FR-027). */
    fun syncPending(uid: String) {
        if (syncedFor == uid) return
        syncedFor = uid
        viewModelScope.launch { runCatching { repository.syncPending(uid) } }
    }

    fun setAudio(on: Boolean) {
        viewModelScope.launch { audioPrefs.setEnabled(on) }
    }
}

/** Saves timer and manual sessions the same way as live ones: phone first, then sync. */
@HiltViewModel
class TimerSessionViewModel @Inject constructor(
    private val repository: ExerciseSessionRepository
) : ViewModel() {

    private val _saved = MutableStateFlow<SavedSession?>(null)
    val saved: StateFlow<SavedSession?> = _saved.asStateFlow()

    fun save(record: ExerciseSessionRecord, endedByPain: Boolean = false) {
        if (_saved.value != null) return
        _saved.value = SavedSession(record, synced = false, endedByPain = endedByPain)
        viewModelScope.launch {
            repository.saveLocally(record)
            runCatching { repository.syncPending(record.ownerUid) }
            val synced = runCatching { repository.isSynced(record.ownerUid, record.sessionId) }.getOrDefault(false)
            _saved.update { it?.copy(synced = synced) }
        }
    }

    fun reset() {
        _saved.value = null
    }
}
