package com.example.physiolens.leaderboard.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.leaderboard.BoardEntry
import com.example.physiolens.leaderboard.BoardMetric
import com.example.physiolens.leaderboard.BoardRanking
import com.example.physiolens.leaderboard.BoardStat
import com.example.physiolens.leaderboard.BoardStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BoardUiState(
    val loading: Boolean = true,
    /** Taking part needs a username, because that is all other people see (FR-110). */
    val hasUsername: Boolean = false,
    val entries: List<BoardEntry> = emptyList(),
    val metric: BoardMetric = BoardMetric.STREAK,
) {
    val me: BoardEntry? get() = entries.firstOrNull { it.isMe }
}

/** The consistency board (FR-114): everyone with a username is on it. */
@HiltViewModel
class ConsistencyBoardViewModel @Inject constructor(private val store: BoardStore) : ViewModel() {
    private val _state = MutableStateFlow(BoardUiState())
    val state: StateFlow<BoardUiState> = _state.asStateFlow()

    private var uid = ""
    private var stats: List<BoardStat> = emptyList()
    private var jobs: List<Job> = emptyList()

    fun bind(uid: String, hasUsername: Boolean) {
        _state.update { it.copy(hasUsername = hasUsername) }
        if (this.uid == uid) return
        this.uid = uid
        jobs.forEach { it.cancel() }
        jobs = listOf(
            viewModelScope.launch {
                store.entries().collect { list ->
                    stats = list
                    _state.update { it.copy(entries = BoardRanking.rank(list, uid, it.metric), loading = false) }
                }
            }
        )
    }

    /** Re-ranks the same entries by [metric]. */
    fun setMetric(metric: BoardMetric) {
        _state.update { it.copy(metric = metric, entries = BoardRanking.rank(stats, uid, metric)) }
    }

}
