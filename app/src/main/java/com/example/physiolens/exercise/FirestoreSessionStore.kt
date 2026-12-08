package com.example.physiolens.exercise

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** Writes sessions to `users/{uid}/exerciseSessions/{sessionId}` (create only, see firestore.rules). */
@Singleton
class FirestoreSessionStore @Inject constructor(
    private val db: FirebaseFirestore
) : RemoteSessionStore {

    private fun doc(uid: String, sessionId: String) =
        db.collection("users").document(uid).collection("exerciseSessions").document(sessionId)

    override suspend fun create(uid: String, sessionId: String, data: Map<String, Any>) {
        // The timeout matters offline: Firestore would otherwise wait for the network indefinitely,
        // and the Room row stays unsynced for the next attempt.
        withTimeout(NETWORK_MS) { doc(uid, sessionId).set(data).await() }
    }

    override suspend fun delete(uid: String, sessionId: String) {
        withTimeout(NETWORK_MS) { doc(uid, sessionId).delete().await() }
    }

    override suspend fun fetchAll(uid: String, limit: Int): List<CloudDoc> = withTimeout(NETWORK_MS) {
        db.collection("users").document(uid).collection("exerciseSessions")
            .orderBy("startedAt", Query.Direction.DESCENDING).limit(limit.toLong()).get(Source.SERVER).await()
            .documents.map { CloudDoc(it.id, it.data ?: emptyMap()) }
    }

    override suspend fun existsOnServer(uid: String, sessionId: String): Boolean =
        withTimeout(NETWORK_MS) { doc(uid, sessionId).get(Source.SERVER).await().exists() }

    private companion object {
        const val NETWORK_MS = 10_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ExerciseSessionModule {
    @Binds
    abstract fun bindRemoteSessionStore(impl: FirestoreSessionStore): RemoteSessionStore
}
