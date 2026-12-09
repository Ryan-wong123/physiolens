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

data class ExerciseListState(
    val loading: Boolean = true,
    val exercises: List<Exercise> = emptyList(),
    /** The library could not be read (offline or server error); the list may be empty for that reason. */
    val loadFailed: Boolean = false
)

/** The state of an exercise's demo video on the detail screen. */
sealed interface DemoState {
    /** The exercise has no demo video. */
    data object None : DemoState
    data object Loading : DemoState
    /** The video could not be reached (offline or no access); the written steps still show. */
    data object Unavailable : DemoState
    data class Ready(val url: String) : DemoState
}

/** The exercises the user can start: published physiotherapist exercises (plus debug demos). */
@HiltViewModel
class ExerciseListViewModel @Inject constructor(
    private val catalog: ExerciseCatalog,
    private val repository: ExerciseSessionRepository,
    private val audioPrefs: ExerciseAudioPreferences,
    private val versionsSeen: ExerciseVersionsSeen
) : ViewModel() {
    private val _state = MutableStateFlow(ExerciseListState())
    val state: StateFlow<ExerciseListState> = _state.asStateFlow()
    val audioOn = audioPrefs.enabled

    private val _changeNotice = MutableStateFlow<String?>(null)

    /** What changed since this user last did the open exercise (FR-095), or null. */
    val changeNotice: StateFlow<String?> = _changeNotice.asStateFlow()

    private var syncedFor: String? = null

    init {
        load()
    }

    /** Loads (or reloads after an error) the exercise list. */
    fun load() {
        _state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            val result = runCatching { catalog.exercises() }
            _state.value = ExerciseListState(
                loading = false,
                exercises = result.getOrDefault(emptyList()),
                loadFailed = result.isFailure
            )
        }
    }

    private val _feedUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    private val feedRequested = mutableSetOf<String>()

    /** Demo video addresses already looked up for the feed, by exercise id. */
    val feedUrls: StateFlow<Map<String, String>> = _feedUrls.asStateFlow()

    /** Looks up [exercise]'s demo address once, for the feed page that plays it. */
    fun prefetchFeedDemo(exercise: Exercise) {
        if (exercise.demoVideoPath.isNullOrBlank() || !feedRequested.add(exercise.id)) return
        viewModelScope.launch {
            val url = runCatching { catalog.demoUrl(exercise) }.getOrNull()
            if (url != null) _feedUrls.update { it + (exercise.id to url) } else feedRequested.remove(exercise.id)
        }
    }

    private val _demoUrl = MutableStateFlow<DemoState>(DemoState.None)

    /** The open exercise's demo video, once looked up (FR-011, FR-012). */
    val demo: StateFlow<DemoState> = _demoUrl.asStateFlow()

    /** Looks up the demo video address for [exercise]; [DemoState.None] when it has no demo. */
    fun loadDemo(exercise: Exercise) {
        if (exercise.demoVideoPath.isNullOrBlank()) {
            _demoUrl.value = DemoState.None
            return
        }
        _demoUrl.value = DemoState.Loading
        viewModelScope.launch {
            val url = runCatching { catalog.demoUrl(exercise) }.getOrNull()
            _demoUrl.value = if (url != null) DemoState.Ready(url) else DemoState.Unavailable
        }
    }

    /** Looks up the change notice for [exercise] when its detail opens. */
    fun opened(uid: String, exercise: Exercise) {
        _changeNotice.value = null
        viewModelScope.launch {
            _changeNotice.value = ExerciseChangeNotice.noteFor(exercise, versionsSeen.lastSeen(uid, exercise.id))
        }
    }

    /** Records the version the user is starting, so later edits can be explained. */
    fun started(uid: String, exercise: Exercise) {
        viewModelScope.launch { versionsSeen.markSeen(uid, exercise.id, exercise.version) }
    }

    /** Sends sessions saved while offline (FR-027). */
    fun syncPending(uid: String) {
        if (syncedFor == uid) return
        syncedFor = uid
        viewModelScope.launch {
            runCatching { repository.syncPending(uid) }
            // After a reinstall the history is in the cloud only; today's plan follows what was done.
            runCatching { repository.restoreFromCloud(uid) }
        }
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
