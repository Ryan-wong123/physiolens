package com.example.physiolens.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Everything the Progress and history screens show, worked out from the person's own sessions and pain logs. */
data class ProgressState(
    val loading: Boolean = true,
    val period: TrendPeriod = TrendPeriod.WEEK,
    val sessions: List<ExerciseSessionRecord> = emptyList(),
    val logs: List<PainLogRecord> = emptyList(),
    val pain: List<TrendPoint> = emptyList(),
    val form: List<TrendPoint> = emptyList(),
    val adherence: AdherenceTrend = AdherenceTrend(0, 0),
    /** True when pain has risen over the last few sessions (FR-043): show the gentle suggestion. */
    val painRising: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null
) {
    val isEmpty: Boolean get() = sessions.isEmpty() && logs.isEmpty()
}

/** Pain logging for places that are not the Progress screen, such as the end-of-session summary. */
@HiltViewModel
class PainLogViewModel @Inject constructor(private val repo: PainLogRepository) : ViewModel() {
    internal var clock: () -> Long = { System.currentTimeMillis() }

    /** Saves the entry on the phone, then tries to upload it. [sessionId] ties it to the session just done. */
    fun log(uid: String, level: Int, note: String?, sessionId: String?) {
        viewModelScope.launch {
            repo.saveLocally(PainLogRecord.create(uid, level, note, clock(), sessionId))
            repo.syncPending(uid)
        }
    }
}

@HiltViewModel
class ProgressViewModel @Inject constructor(
    private val sessionRepo: ExerciseSessionRepository,
    private val painRepo: PainLogRepository
) : ViewModel() {

    internal var clock: () -> Long = { System.currentTimeMillis() }

    private val _state = MutableStateFlow(ProgressState())
    val state: StateFlow<ProgressState> = _state.asStateFlow()

    private var uid: String? = null
    private var collecting: Job? = null

    fun bind(uid: String) {
        if (this.uid == uid) return
        this.uid = uid
        collecting?.cancel()
        _state.value = ProgressState()
        collecting = viewModelScope.launch {
            combine(sessionRepo.sessions(uid), painRepo.logs(uid)) { sessions, logs -> sessions to logs }
                .collect { (sessions, logs) -> _state.update { derive(it, sessions, logs) } }
        }
        // Anything saved offline goes up when the screen opens; the lists update from Room either way.
        viewModelScope.launch { runCatching { sessionRepo.syncPending(uid) } }
        viewModelScope.launch { runCatching { painRepo.syncPending(uid) } }
        // After a reinstall or on a new phone the history is in the cloud only: bring it back.
        viewModelScope.launch { runCatching { sessionRepo.restoreFromCloud(uid) } }
        viewModelScope.launch { runCatching { painRepo.restoreFromCloud(uid) } }
    }

    fun setPeriod(period: TrendPeriod) = _state.update { derive(it.copy(period = period), it.sessions, it.logs) }

    /** Saves a pain entry made from the Progress screen (not tied to a session). */
    fun logPain(level: Int, note: String?) {
        val u = uid ?: return
        viewModelScope.launch {
            painRepo.saveLocally(PainLogRecord.create(u, level, note, clock()))
            runCatching { painRepo.syncPending(u) }
        }
    }

    fun deleteSession(sessionId: String) = delete { sessionRepo.delete(it, sessionId) }

    fun deleteLog(painId: String) = delete { painRepo.delete(it, painId) }

    private fun delete(action: suspend (String) -> Boolean) {
        val u = uid ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val ok = runCatching { action(u) }.getOrDefault(false)
            _state.update {
                it.copy(
                    busy = false,
                    message = if (ok) "Deleted." else "Could not delete it. Check your connection and try again. Nothing was removed."
                )
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun derive(s: ProgressState, sessions: List<ExerciseSessionRecord>, logs: List<PainLogRecord>): ProgressState {
        val now = clock()
        return s.copy(
            loading = false,
            sessions = sessions,
            logs = logs,
            pain = Trends.painSeries(sessions, logs, s.period, now),
            form = Trends.formSeries(sessions, s.period, now),
            adherence = Trends.adherence(sessions, s.period, now),
            painRising = Trends.painRising(sessions, logs)
        )
    }
}
