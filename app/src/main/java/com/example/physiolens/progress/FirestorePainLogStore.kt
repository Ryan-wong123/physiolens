package com.example.physiolens.progress

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** The cloud side of pain log sync; Firestore in the app, a fake in tests. */
interface RemotePainLogStore {
    /** Creates `users/{uid}/painLogs/{painId}`. Throws when the write fails. */
    suspend fun create(uid: String, painId: String, data: Map<String, Any>)

    /** True when the server already has the document (checked on the server, not the cache). */
    suspend fun existsOnServer(uid: String, painId: String): Boolean
}

/** Writes pain logs to `users/{uid}/painLogs/{painId}` (create only, see firestore.rules). */
@Singleton
class FirestorePainLogStore @Inject constructor(
    private val db: FirebaseFirestore
) : RemotePainLogStore {

    private fun doc(uid: String, painId: String) =
        db.collection("users").document(uid).collection("painLogs").document(painId)

    override suspend fun create(uid: String, painId: String, data: Map<String, Any>) {
        withTimeout(NETWORK_MS) { doc(uid, painId).set(data).await() }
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
    abstract fun bindRemotePainLogStore(impl: FirestorePainLogStore): RemotePainLogStore
}
