package com.example.physiolens.exercise

import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.progress.ExerciseSessionDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The cloud side of session sync; Firestore in the app, a fake in tests. */
interface RemoteSessionStore {
    /** Creates `users/{uid}/exerciseSessions/{sessionId}`. Throws when the write fails. */
    suspend fun create(uid: String, sessionId: String, data: Map<String, Any>)

    /** True when the server already has the document (checked on the server, not the cache). */
    suspend fun existsOnServer(uid: String, sessionId: String): Boolean

    /** Deletes `users/{uid}/exerciseSessions/{sessionId}`. */
    suspend fun delete(uid: String, sessionId: String)
}

/**
 * Saves sessions on the device first and syncs them to Firestore later (FR-027, SC-007).
 *
 * - [saveLocally] writes the Room row before anything else, so a session done offline is never lost.
 * - The cloud document id is the session id, so a retry can never make a second copy.
 * - The rules allow create only (no update). If an earlier upload reached the server but the
 *   app died before marking the row synced, the retry's write is refused; the repository then
 *   asks the server whether the document exists and, if so, marks the row synced.
 *
 * Callers: the exercise screens after a session, and [syncPending] when the app opens.
 */
@Singleton
class ExerciseSessionRepository @Inject constructor(
    private val dao: ExerciseSessionDao,
    private val remote: RemoteSessionStore,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    private val syncLock = Mutex()

    /** The owner's sessions, newest first, synced or not. */
    fun sessions(uid: String): Flow<List<ExerciseSessionRecord>> =
        dao.forOwnerFlow(uid).map { rows -> rows.map(ExerciseSessionMapper::fromEntity) }

    /**
     * Saves [record] on the device. Returns once the row is in Room; call [syncPending] afterwards
     * (it can take up to the network timeout when offline, so do not make the user wait for it).
     */
    suspend fun saveLocally(record: ExerciseSessionRecord) = withContext(io) {
        dao.insert(ExerciseSessionMapper.toEntity(record.copy(synced = false)))
    }

    /** True when the session with [sessionId] is confirmed in the cloud. */
    suspend fun isSynced(uid: String, sessionId: String): Boolean = withContext(io) {
        dao.unsyncedFor(uid).none { it.sessionId == sessionId }
    }

    /**
     * Deletes [sessionId] (T097: session history delete; firestore.rules allow owner delete).
     * Removes the local row first so the UI updates even if the remote delete is offline; the
     * remote delete is best-effort and does not throw on failure (there is no local retry queue
     * for deletes, matching the simpler delete-only requirement of FR-042).
     */
    suspend fun delete(uid: String, sessionId: String) = withContext(io) {
        dao.deleteById(sessionId)
        runCatching { remote.delete(uid, sessionId) }
    }

    /** Uploads every unsynced session of [uid]. Returns how many were confirmed in the cloud. */
    suspend fun syncPending(uid: String): Int = withContext(io) {
        syncLock.withLock {
            var confirmed = 0
            for (row in dao.unsyncedFor(uid)) {
                val uploaded = runCatching {
                    remote.create(uid, row.sessionId, ExerciseSessionMapper.toFirestore(row))
                }.isSuccess
                val inCloud = uploaded || runCatching { remote.existsOnServer(uid, row.sessionId) }.getOrDefault(false)
                if (inCloud) {
                    dao.markSynced(row.sessionId)
                    confirmed++
                }
            }
            confirmed
        }
    }
}
