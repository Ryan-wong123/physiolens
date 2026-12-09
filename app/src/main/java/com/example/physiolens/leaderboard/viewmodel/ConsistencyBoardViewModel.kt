package com.example.physiolens.leaderboard.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.leaderboard.BoardEntry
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
    val optedIn: Boolean = false,
    /** Taking part needs a username, because that is all other people see (FR-110). */
    val hasUsername: Boolean = false,
    val entries: List<BoardEntry> = emptyList(),
    val working: Boolean = false,
    val message: String? = null
) {
    val me: BoardEntry? get() = entries.firstOrNull { it.isMe }
}

/** Opt in or out and see the consistency board (FR-114). Off until the person chooses. */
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
                store.optedIn(uid).collect { on -> _state.update { it.copy(optedIn = on, loading = false) } }
            },
            viewModelScope.launch {
                store.entries().collect { list ->
                    stats = list
                    _state.update { it.copy(entries = BoardRanking.rank(list, uid), loading = false) }
                }
            }
        )
    }

    fun setOptIn(on: Boolean) {
        if (on && !_state.value.hasUsername) {
            _state.update { it.copy(message = "Choose a username in your profile first. It is the only name others see.") }
            return
        }
        _state.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            store.setOptIn(uid, on)
                .onSuccess { _state.update { it.copy(working = false, optedIn = on) } }
                .onFailure { _state.update { it.copy(working = false, message = "Could not save your choice. Try again.") } }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}
