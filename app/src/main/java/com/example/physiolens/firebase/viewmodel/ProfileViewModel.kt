package com.example.physiolens.firebase.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseCatalog
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.exercise.LikedExercisesRepository
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.firebase.UserRole
import com.example.physiolens.progress.ConsistencyRepository
import com.example.physiolens.progress.RewardsRecord
import com.example.physiolens.progress.RewardsRepository
import com.example.physiolens.therapist.ContentResult
import com.example.physiolens.therapist.ExerciseRepository
import com.example.physiolens.therapist.LinkRepository
import com.example.physiolens.therapist.LinkResult
import com.example.physiolens.therapist.ProgramRepository
import com.example.physiolens.therapist.TherapistClaims
import com.example.physiolens.therapist.TherapistLink
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the profile shows about the signed-in person. A patient sees their own activity: sessions,
 * streak. A physiotherapist sees their own content and linked patients.
 * Nothing here is dance data (FR-070) and nothing compares people with each other.
 */
data class ProfileUiState(
    val loading: Boolean = false,
    val role: UserRole = UserRole.PATIENT,
    /** True when part of the physiotherapist's data could not be read; the rest is still shown. */
    val loadFailed: Boolean = false,
    // Everyone: points, badges and the week's days (the server's record), and the exercises they liked.
    val rewards: RewardsRecord = RewardsRecord(0, 0, 0, 0, emptyList()),
    val likedExercises: List<Exercise> = emptyList(),
    // Patient.
    val sessionCount: Int = 0,
    val streak: Int = 0,
    val weekPlanned: Int = 0,
    val weekCompleted: Int = 0,
    val recentSessions: List<ExerciseSessionRecord> = emptyList(),
    // Physiotherapist.
    val exercises: List<Exercise> = emptyList(),
    val programCount: Int = 0,
    val patients: List<TherapistLink> = emptyList(),
    /** The physiotherapist's account is verified; a tick shows beside the username. */
    val verified: Boolean = false,
    /** Why the last delete did not work, or null. */
    val message: String? = null,
    /** Demo video addresses for the exercise previews, by exercise id. */
    val mediaUrls: Map<String, String> = emptyMap()
) {
    /** Published exercises that anyone can find. */
    val publicExercises: List<Exercise>
        get() = exercises.filter { it.visibility == Visibility.PUBLIC && it.status == PublishStatus.PUBLISHED }

}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val sessions: ExerciseSessionRepository,
    private val consistency: ConsistencyRepository,
    private val exercises: ExerciseRepository,
    private val programs: ProgramRepository,
    private val links: LinkRepository,
    private val rewardsRepo: RewardsRepository,
    private val likedRepo: LikedExercisesRepository,
    private val claims: TherapistClaims,
    private val catalog: ExerciseCatalog
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    private var bound: Pair<String, UserRole>? = null
    private var jobs: List<Job> = emptyList()

    /** Starts feeding [state] for this person; a call for the same person and role does nothing. */
    fun bind(uid: String, role: UserRole) {
        if (bound == uid to role) return
        bound = uid to role
        jobs.forEach { it.cancel() }
        _state.value = ProfileUiState(loading = true, role = role)
        val common = listOf(
            viewModelScope.launch {
                rewardsRepo.record(uid).catch { }.collect { r ->
                    _state.update { it.copy(rewards = r ?: RewardsRecord(0, 0, 0, 0, emptyList())) }
                }
            },
            viewModelScope.launch {
                // Brings the week and the points up to date when a new week has begun.
                consistency.refresh()
            },
            viewModelScope.launch { loadLiked(uid) }
        )
        jobs = common + if (role == UserRole.THERAPIST) {
            listOf(viewModelScope.launch { loadTherapist(uid) })
        } else {
            listOf(
                viewModelScope.launch {
                    sessions.sessions(uid).catch { }.collect { list ->
                        _state.update {
                            it.copy(
                                loading = false,
                                sessionCount = list.size,
                                recentSessions = list.sortedByDescending { s -> s.startedAt }.take(RECENT)
                            )
                        }
                    }
                },
                viewModelScope.launch {
                    consistency.record(uid).catch { }.collect { r ->
                        _state.update {
                            it.copy(
                                streak = r?.streak ?: 0,
                                weekPlanned = r?.weekPlanned ?: 0,
                                weekCompleted = r?.weekCompleted ?: 0
                            )
                        }
                    }
                }
            )
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    /**
     * Deletes one of the patient's own sessions from this phone and their account (FR-042). It leaves the list on its own
     * once removed; when it cannot be, nothing is removed and the message says so.
     */
    fun deleteSession(sessionId: String) {
        val (uid, role) = bound ?: return
        if (role != UserRole.PATIENT) return
        viewModelScope.launch {
            val ok = runCatching { sessions.delete(uid, sessionId) }.getOrDefault(false)
            _state.update { it.copy(message = if (ok) null else "Could not delete it. Check your connection and try again. Nothing was removed.") }
        }
    }

    /** Deletes one of this physiotherapist's own exercises, then reads their content again. */
    fun deleteExercise(id: String) {
        val (uid, role) = bound ?: return
        if (role != UserRole.THERAPIST) return
        viewModelScope.launch {
            val result = exercises.delete(id, uid)
            _state.update { it.copy(message = if (result is ContentResult.Ok) null else "The exercise could not be deleted. Try again.") }
            loadTherapist(uid)
        }
    }

    /** Reads a physiotherapist's content and patients again, for example after coming back to the profile. */
    fun refresh() {
        val (uid, role) = bound ?: return
        viewModelScope.launch { loadLiked(uid) }
        if (role == UserRole.THERAPIST) viewModelScope.launch { loadTherapist(uid) }
    }

    /** The exercises this person liked, newest first. One that can no longer be opened is skipped. */
    private suspend fun loadLiked(uid: String) {
        val ids = runCatching { likedRepo.idsFor(uid) }.getOrNull() ?: return
        val found = ids.take(MAX_LIKED).mapNotNull { id ->
            (exercises.get(id) as? ContentResult.Ok)?.value?.takeIf { !it.hidden }
        }
        _state.update { it.copy(likedExercises = found) }
        loadPreviews()
    }

    private suspend fun loadTherapist(uid: String) {
        var failed = false
        val mine = when (val r = exercises.myExercises(uid)) {
            is ContentResult.Ok -> r.value
            else -> { failed = true; null }
        }
        val programCount = when (val r = programs.myPrograms(uid)) {
            is ContentResult.Ok -> r.value.size
            else -> { failed = true; null }
        }
        val linked = when (val r = links.therapistLinks(uid)) {
            is LinkResult.Ok -> r.value.filter { it.isActive }
            else -> { failed = true; null }
        }
        val verified = runCatching { claims.isVerifiedTherapist(refresh = false) }.getOrDefault(false)
        // A failed read keeps what was shown before instead of blanking the screen.
        _state.update {
            it.copy(
                verified = verified,
                loading = false,
                loadFailed = failed,
                exercises = mine ?: it.exercises,
                programCount = programCount ?: it.programCount,
                patients = linked ?: it.patients
            )
        }
        loadPreviews()
    }

    /** Looks up the demo video address of each exercise in the grids: a physiotherapist's own and the ones a patient liked. */
    private suspend fun loadPreviews() {
        for (ex in _state.value.exercises + _state.value.likedExercises) {
            if (ex.demoVideoPath.isNullOrBlank() || _state.value.mediaUrls.containsKey(ex.id)) continue
            val url = runCatching { catalog.demoUrl(ex) }.getOrNull() ?: continue
            _state.update { it.copy(mediaUrls = it.mediaUrls + (ex.id to url)) }
        }
    }

    private companion object {
        const val RECENT = 10
        const val MAX_LIKED = 30
    }
}
