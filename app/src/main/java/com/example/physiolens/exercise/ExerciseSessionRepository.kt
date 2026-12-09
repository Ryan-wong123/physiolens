package com.example.physiolens.exercise

import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.progress.ExerciseSessionDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** One document read back from the cloud: its id and its fields. */
data class CloudDoc(val id: String, val data: Map<String, Any?>)

/** The cloud side of session sync; Firestore in the app, a fake in tests. */
interface RemoteSessionStore {
    /** Creates `users/{uid}/exerciseSessions/{sessionId}`. Throws when the write fails. */
    suspend fun create(uid: String, sessionId: String, data: Map<String, Any>)

    /** True when the server already has the document (checked on the server, not the cache). */
    suspend fun existsOnServer(uid: String, sessionId: String): Boolean

    /** Deletes the document (the owner may delete sessions, FR-042). Throws when it could not reach the server. */
    suspend fun delete(uid: String, sessionId: String)

    /** Every session document of [uid] (newest first, at most [limit]). Throws when the server cannot be reached. */
    suspend fun fetchAll(uid: String, limit: Int): List<CloudDoc> = emptyList()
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
     * Uploads every unsynced session of [uid]. Returns how many were confirmed in the cloud.
     * Sessions of the debug demo exercises are skipped: those exercises are not in Firestore, so
     * the rules would refuse them on every try (T161). They stay on the phone, marked as such.
     */
    suspend fun syncPending(uid: String): Int = withContext(io) {
        syncLock.withLock {
            var confirmed = 0
            for (row in dao.unsyncedFor(uid)) {
                if (SeedExerciseIndex.isDemoId(row.exerciseId)) continue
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

    /**
     * Deletes a session from the cloud and then the phone (FR-042). Returns false, and keeps the row,
     * when the cloud copy could not be removed (offline). A session that never uploaded needs no
     * cloud delete, so that case works offline; the cloud delete is still tried in case an upload
     * went through just before the app was closed.
     */
    suspend fun delete(uid: String, sessionId: String): Boolean = withContext(io) {
        syncLock.withLock {
            val neverUploaded = dao.unsyncedFor(uid).any { it.sessionId == sessionId }
            val removed = runCatching { remote.delete(uid, sessionId) }.isSuccess
            if (!removed && !neverUploaded) return@withLock false
            dao.deleteById(uid, sessionId)
            true
        }
    }

    /**
     * Brings back sessions the cloud has but the phone does not, as after a reinstall or a new phone.
     * They arrive already synced. Nothing is overwritten, and a document that does not look like a
     * valid session is skipped. A session deleted on this phone is removed from the cloud first, so
     * it cannot come back. Returns how many were restored; 0 when offline.
     */
    suspend fun restoreFromCloud(uid: String): Int = withContext(io) {
        syncLock.withLock {
            val docs = runCatching { remote.fetchAll(uid, 500) }.getOrNull() ?: return@withLock 0
            val have = dao.forOwnerFlow(uid).first().map { it.sessionId }.toSet()
            var restored = 0
            for (doc in docs) {
                if (doc.id in have) continue
                val record = ExerciseSessionMapper.fromFirestore(uid, doc.id, doc.data) ?: continue
                dao.insert(ExerciseSessionMapper.toEntity(record.copy(synced = true)))
                restored++
            }
            restored
        }
    }
}
