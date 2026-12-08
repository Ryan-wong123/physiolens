package com.example.physiolens.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Feeds [ConsistencyCard]: the server's record for the signed-in person, refreshed for today when it is first shown. */
@HiltViewModel
class ConsistencyViewModel @Inject constructor(private val repo: ConsistencyRepository) : ViewModel() {

    private val _record = MutableStateFlow<ConsistencyRecord?>(null)
    val record: StateFlow<ConsistencyRecord?> = _record.asStateFlow()

    private var uid: String? = null
    private var collecting: Job? = null

    fun bind(uid: String) {
        if (this.uid == uid) return
        this.uid = uid
        _record.value = null
        collecting?.cancel()
        collecting = viewModelScope.launch { repo.record(uid).collect { _record.value = it } }
        // A new day or week may have started since the last session; the server brings the record up to date.
        viewModelScope.launch { repo.refresh() }
    }
}
