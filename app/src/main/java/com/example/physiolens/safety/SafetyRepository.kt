package com.example.physiolens.safety

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.firebase.firestore.FirebaseFirestore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** Whether the person has acknowledged the current safety notice. */
object SafetyGate {
    /** True when [acknowledgedVersion] is older than [SAFETY_NOTICE_VERSION] or missing. */
    fun needsNotice(acknowledgedVersion: Int?): Boolean = (acknowledgedVersion ?: 0) < SAFETY_NOTICE_VERSION

    /** No exercise can start until the current notice is acknowledged (SC-004). */
    fun canStartExercise(acknowledgedVersion: Int?): Boolean = !needsNotice(acknowledgedVersion)
}

/** What a device remembers about the acknowledgement, per account. */
interface SafetyLocalStore {
    suspend fun version(uid: String): Int?
    suspend fun synced(uid: String): Boolean
    suspend fun save(uid: String, version: Int, synced: Boolean)
}

private val Context.safetyDataStore by preferencesDataStore(name = "safety_acknowledgement")

@Singleton
class DataStoreSafetyLocalStore @Inject constructor(
    @ApplicationContext private val context: Context
) : SafetyLocalStore {
    private fun versionKey(uid: String) = intPreferencesKey("ack_version_$uid")
    private fun syncedKey(uid: String) = booleanPreferencesKey("ack_synced_$uid")

    override suspend fun version(uid: String): Int? = context.safetyDataStore.data.first()[versionKey(uid)]
    override suspend fun synced(uid: String): Boolean = context.safetyDataStore.data.first()[syncedKey(uid)] ?: false
    override suspend fun save(uid: String, version: Int, synced: Boolean) {
        context.safetyDataStore.edit {
            it[versionKey(uid)] = version
            it[syncedKey(uid)] = synced
        }
    }
}

/** Stores the safety acknowledgement (spec FR-002). */
interface SafetyRepository {
    /** The acknowledged notice version for [uid], or null if none. Works offline from the device copy. */
    suspend fun acknowledgedVersion(uid: String): Int?

    /** Records acknowledgement of the current notice. Succeeds on this device even when offline. */
    suspend fun acknowledge(uid: String)
}

/**
 * Keeps the acknowledgement in `users/{uid}/consents/safety` (the server-side exercise gate,
 * data-model.md `Safety consent.acknowledgedAt`) and on the device so the gate works offline.
 */
@Singleton
class FirebaseSafetyRepository @Inject constructor(
    private val db: FirebaseFirestore,
    private val local: SafetyLocalStore
) : SafetyRepository {

    private fun doc(uid: String) = db.collection("users").document(uid).collection("consents").document("safety")

    override suspend fun acknowledgedVersion(uid: String): Int? {
        val mine = local.version(uid)
        val remote = runCatching { withTimeout(NETWORK_MS) { doc(uid).get().await() } }.getOrNull()
        val remoteVersion = remote?.takeIf { it.exists() }?.getLong("version")?.toInt()
        if (remoteVersion != null && remoteVersion > (mine ?: 0)) {
            local.save(uid, remoteVersion, synced = true)
            return remoteVersion
        }
        // Acknowledged here while offline earlier: send it now.
        if (mine != null && !local.synced(uid) && (remoteVersion ?: 0) < mine) push(uid, mine, remoteVersion != null)
        return mine ?: remoteVersion
    }

    override suspend fun acknowledge(uid: String) {
        val existing = local.version(uid)
        local.save(uid, SAFETY_NOTICE_VERSION, synced = false)
        push(uid, SAFETY_NOTICE_VERSION, update = existing != null)
    }

    private suspend fun push(uid: String, version: Int, update: Boolean) {
        val data = mapOf("version" to version, "acknowledgedAt" to System.currentTimeMillis())
        val ok = runCatching { withTimeout(NETWORK_MS) { doc(uid).set(data).await() } }.isSuccess
        if (ok) local.save(uid, version, synced = true)
    }

    private companion object {
        const val NETWORK_MS = 8_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SafetyModule {
    @Binds abstract fun bindRepository(impl: FirebaseSafetyRepository): SafetyRepository
    @Binds abstract fun bindLocalStore(impl: DataStoreSafetyLocalStore): SafetyLocalStore
}
