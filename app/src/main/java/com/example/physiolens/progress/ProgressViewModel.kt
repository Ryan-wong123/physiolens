package com.example.physiolens.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the Progress screen shows: trends for the selected period, plus the full session list for history. */
data class ProgressUiState(
    val period: TrendPeriod = TrendPeriod.WEEK,
    val trends: ProgressTrends = computeTrends(emptyList(), emptyList(), TrendPeriod.WEEK),
    val sessions: List<ExerciseSessionRecord> = emptyList(),
    val loading: Boolean = true
)

/** Drives the Progress tab: trends (T096), session history (T097) and the clinician banner (T098). */
@HiltViewModel
class ProgressViewModel @Inject constructor(
    private val sessionRepository: ExerciseSessionRepository,
    private val painLogRepository: PainLogRepository
) : ViewModel() {

    private val period = MutableStateFlow(TrendPeriod.WEEK)
    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    private var loadedFor: String? = null

    /** Starts observing [uid]'s sessions and pain logs; safe to call every recomposition. */
    fun start(uid: String) {
        if (loadedFor == uid) return
        loadedFor = uid
        viewModelScope.launch {
            combine(sessionRepository.sessions(uid), painLogRepository.logs(uid), period) { sessions, logs, p ->
                ProgressUiState(
                    period = p,
                    trends = computeTrends(sessions, logs, p),
                    sessions = sessions,
                    loading = false
                )
            }.collect { _state.value = it }
        }
    }

    fun setPeriod(p: TrendPeriod) {
        period.value = p
    }

    /** T097: deletes a past session the owner no longer wants kept. */
    fun deleteSession(uid: String, sessionId: String) {
        viewModelScope.launch { sessionRepository.delete(uid, sessionId) }
    }
}
