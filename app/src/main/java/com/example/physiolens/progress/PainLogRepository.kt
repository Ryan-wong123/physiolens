package com.example.physiolens.progress

import com.example.physiolens.core.database.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saves pain logs on the device first and syncs them to Firestore later (FR-040), mirroring
 * [com.example.physiolens.exercise.ExerciseSessionRepository]: the cloud document id is the
 * pain log id, so a retry can never make a second copy, and the rules allow create only.
 */
@Singleton
class PainLogRepository @Inject constructor(
    private val dao: PainLogDao,
    private val remote: RemotePainLogStore,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    private val syncLock = Mutex()

    /** The owner's pain logs, newest first, synced or not. */
    fun logs(uid: String): Flow<List<PainLogRecord>> =
        dao.forOwnerFlow(uid).map { rows -> rows.map(PainLogMapper::fromEntity) }

    /** Saves [record] on the device. Call [syncPending] afterwards. */
    suspend fun saveLocally(record: PainLogRecord) = withContext(io) {
        dao.insert(PainLogMapper.toEntity(record.copy(synced = false)))
    }

    /** Uploads every unsynced pain log of [uid]. Returns how many were confirmed in the cloud. */
    suspend fun syncPending(uid: String): Int = withContext(io) {
        syncLock.withLock {
            var confirmed = 0
            for (row in dao.unsyncedFor(uid)) {
                val uploaded = runCatching {
                    remote.create(uid, row.painId, PainLogMapper.toFirestore(row))
                }.isSuccess
                val inCloud = uploaded || runCatching { remote.existsOnServer(uid, row.painId) }.getOrDefault(false)
                if (inCloud) {
                    dao.markSynced(row.painId)
                    confirmed++
                }
            }
            confirmed
        }
    }
}
