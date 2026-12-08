package com.example.physiolens.progress

import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.exercise.CloudDoc
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.first
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/** The cloud side of pain-log sync; Firestore in the app, a fake in tests. */
interface RemotePainStore {
    /** Creates `users/{uid}/painLogs/{painId}`. Throws when the write fails. */
    suspend fun create(uid: String, painId: String, data: Map<String, Any>)

    /** Deletes the document. Throws when the delete could not reach the server. */
    suspend fun delete(uid: String, painId: String)

    /** True when the server already has the document (checked on the server, not the cache). */
    suspend fun existsOnServer(uid: String, painId: String): Boolean

    /** Every pain log of [uid] (newest first, at most [limit]). Throws when the server cannot be reached. */
    suspend fun fetchAll(uid: String, limit: Int): List<CloudDoc> = emptyList()
}

/**
 * Pain logs on the device first, synced to Firestore later (FR-040, FR-042).
 *
 * Same approach as the session repository: the Room row is written before anything else, the cloud
 * document id is the log id so a retry cannot make a copy, and the rules allow create and delete
 * only, so a retry that finds the document already there just marks the row synced.
 *
 * Deleting removes the cloud copy first. If that cannot be reached the row stays and [delete]
 * returns false, so the person is told and nothing is silently left behind in the cloud.
 */
@Singleton
class PainLogRepository @Inject constructor(
    private val dao: PainLogDao,
    private val remote: RemotePainStore,
    @IoDispatcher private val io: CoroutineDispatcher
) {
    private val syncLock = Mutex()

    /** The owner's pain logs, newest first, synced or not. */
    fun logs(uid: String): Flow<List<PainLogRecord>> =
        dao.forOwnerFlow(uid).map { rows -> rows.map(PainLogMapper::fromEntity) }

    /** Saves [record] on the device and returns once the row is in Room. */
    suspend fun saveLocally(record: PainLogRecord) = withContext(io) {
        dao.insert(PainLogMapper.toEntity(record.copy(synced = false)))
    }

    /** Uploads every unsynced log of [uid]. Returns how many were confirmed in the cloud. */
    suspend fun syncPending(uid: String): Int = withContext(io) {
        syncLock.withLock {
            var confirmed = 0
            for (row in dao.unsyncedFor(uid)) {
                val uploaded = runCatching { remote.create(uid, row.painId, PainLogMapper.toFirestore(row)) }.isSuccess
                val inCloud = uploaded || runCatching { remote.existsOnServer(uid, row.painId) }.getOrDefault(false)
                if (inCloud) {
                    dao.markSynced(row.painId)
                    confirmed++
                }
            }
            confirmed
        }
    }

    /**
     * Deletes one log from the cloud and then the phone. False when the cloud copy could not be
     * removed. A log that never uploaded needs no cloud delete, so that case works offline.
     */
    suspend fun delete(uid: String, painId: String): Boolean = withContext(io) {
        syncLock.withLock {
            val neverUploaded = dao.unsyncedFor(uid).any { it.painId == painId }
            val removed = runCatching { remote.delete(uid, painId) }.isSuccess
            if (!removed && !neverUploaded) return@withLock false
            dao.deleteById(uid, painId)
            true
        }
    }

    /** Brings back pain logs the cloud has but the phone does not (reinstall, new phone). Returns how many; 0 offline. */
    suspend fun restoreFromCloud(uid: String): Int = withContext(io) {
        syncLock.withLock {
            val docs = runCatching { remote.fetchAll(uid, 500) }.getOrNull() ?: return@withLock 0
            val have = dao.forOwnerFlow(uid).first().map { it.painId }.toSet()
            var restored = 0
            for (doc in docs) {
                if (doc.id in have) continue
                val record = PainLogMapper.fromFirestore(uid, doc.id, doc.data) ?: continue
                dao.insert(PainLogMapper.toEntity(record.copy(synced = true)))
                restored++
            }
            restored
        }
    }
}

@Singleton
class FirestorePainStore @Inject constructor(private val db: FirebaseFirestore) : RemotePainStore {

    private fun doc(uid: String, painId: String) =
        db.collection("users").document(uid).collection("painLogs").document(painId)

    // The timeout matters offline: Firestore would otherwise wait for the network indefinitely.
    override suspend fun create(uid: String, painId: String, data: Map<String, Any>) {
        withTimeout(NETWORK_MS) { doc(uid, painId).set(data).await() }
    }

    override suspend fun delete(uid: String, painId: String) {
        withTimeout(NETWORK_MS) { doc(uid, painId).delete().await() }
    }

    override suspend fun fetchAll(uid: String, limit: Int): List<CloudDoc> = withTimeout(NETWORK_MS) {
        db.collection("users").document(uid).collection("painLogs")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(limit.toLong()).get(Source.SERVER).await()
            .documents.map { CloudDoc(it.id, it.data ?: emptyMap()) }
    }

    override suspend fun existsOnServer(uid: String, painId: String): Boolean =
        withTimeout(NETWORK_MS) { doc(uid, painId).get(Source.SERVER).await().exists() }

    private companion object {
        const val NETWORK_MS = 10_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PainLogModule {
    @Binds
    abstract fun bindRemotePainStore(impl: FirestorePainStore): RemotePainStore
}
