package com.example.physiolens.firebase

import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.exercise.ExerciseSessionRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Uploads sessions saved on the phone while offline, at start-up and after sign-in (FR-027).
 * Exercise sessions sync on their own document ids, so a retry never duplicates one.
 */
class AutoRetryUploaderService @Inject constructor(
    @IoDispatcher private val io: CoroutineDispatcher,
    private val exerciseSessions: ExerciseSessionRepository
) {
    /** Retries unsynced sessions recorded by [uid]. */
    suspend fun retryUnsyncedSessions(uid: String) = withContext(io) {
        runCatching { exerciseSessions.syncPending(uid) }
        Unit
    }
}
