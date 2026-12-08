package com.example.physiolens.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Saves a pain entry (post-session prompt or manual log, T095) and kicks off a sync attempt. */
@HiltViewModel
class PainLogViewModel @Inject constructor(
    private val repository: PainLogRepository
) : ViewModel() {

    /** Saves locally first (so it is never lost offline), then tries to sync. */
    fun save(uid: String, level: Int, note: String?, sessionId: String?) {
        val record = PainLogRecord.create(
            ownerUid = uid, level = level, note = note, sessionId = sessionId,
            createdAt = System.currentTimeMillis()
        )
        viewModelScope.launch {
            repository.saveLocally(record)
            runCatching { repository.syncPending(uid) }
        }
    }
}
