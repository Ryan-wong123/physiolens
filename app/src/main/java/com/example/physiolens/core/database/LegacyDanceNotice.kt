package com.example.physiolens.core.database

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * T153 (research R15): the one-time notice that dance sessions which never synced
 * were discarded when the local database moved to version 8.
 *
 * [AppDb.migration7To8] calls [recordDiscarded] with the count while it runs; the app
 * shows the notice after sign-in and the safety notice, and [markShown] clears it so
 * it never shows again. Nothing is recorded when every session had synced, so most
 * people never see it.
 */
class LegacyDanceNotice(private val prefs: SharedPreferences) {

    private val _discarded = MutableStateFlow(prefs.getInt(KEY_DISCARDED, 0))

    /** Unsynced dance sessions discarded and not yet told about; 0 when there is nothing to say. */
    val discarded: StateFlow<Int> = _discarded.asStateFlow()

    /**
     * Saves [count] synchronously: the migration calls this inside its transaction,
     * so the count is on disk before the table is gone and survives the app being
     * closed straight after the update.
     */
    fun recordDiscarded(count: Int) {
        if (count <= 0) return
        prefs.edit().putInt(KEY_DISCARDED, count).commit()
        _discarded.value = count
    }

    /** The person has seen the notice: it is not shown again. */
    fun markShown() {
        prefs.edit().remove(KEY_DISCARDED).apply()
        _discarded.value = 0
    }

    companion object {
        const val PREFS_NAME = "legacy_dance_notice"
        const val KEY_DISCARDED = "discarded_unsynced_sessions"
    }
}
