package com.example.physiolens.therapist

import android.net.Uri
import com.example.physiolens.core.database.di.IoDispatcher
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Firestore access for therapist content (`exercises`, `programs`). Repositories are the only callers. */
interface ContentStore {
    fun newId(collection: String): String
    suspend fun get(collection: String, id: String): Map<String, Any?>?

    /** Creates a document (full write). */
    suspend fun create(collection: String, id: String, data: Map<String, Any?>)

    /** Writes the given fields and keeps the others (server-managed fields stay as they are). */
    suspend fun merge(collection: String, id: String, data: Map<String, Any?>)
    suspend fun delete(collection: String, id: String)

    /** The author's own documents (My Content). */
    suspend fun byAuthor(collection: String, authorUid: String): List<Pair<String, Map<String, Any?>>>

    /** Public, published, not hidden documents (the patient library). */
    suspend fun publicPublished(collection: String, limit: Long): List<Pair<String, Map<String, Any?>>>
}

/** Uploads to Cloud Storage. Paths follow storage.rules. */
interface MediaUploader {
    suspend fun uploadFile(path: String, localUri: Uri, contentType: String)
    suspend fun uploadBytes(path: String, bytes: ByteArray, contentType: String)
}

/** The caller's custom claims, read from the ID token (research R1, R2). */
interface TherapistClaims {
    /** True when the token carries `therapist: true`. [refresh] fetches a new token first. */
    suspend fun isVerifiedTherapist(refresh: Boolean): Boolean
}

@Singleton
class FirestoreContentStore @Inject constructor(
    private val firestore: FirebaseFirestore,
    @IoDispatcher private val io: CoroutineDispatcher
) : ContentStore {

    override fun newId(collection: String): String = firestore.collection(collection).document().id

    override suspend fun get(collection: String, id: String): Map<String, Any?>? = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection(collection).document(id).get().await() }
            .takeIf { it.exists() }?.data
    }

    override suspend fun create(collection: String, id: String, data: Map<String, Any?>) = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection(collection).document(id).set(data).await() }
        Unit
    }

    override suspend fun merge(collection: String, id: String, data: Map<String, Any?>) = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection(collection).document(id).set(data, SetOptions.merge()).await() }
        Unit
    }

    override suspend fun delete(collection: String, id: String) = withContext(io) {
        withTimeout(TIMEOUT_MS) { firestore.collection(collection).document(id).delete().await() }
        Unit
    }

    override suspend fun byAuthor(collection: String, authorUid: String) = withContext(io) {
        withTimeout(TIMEOUT_MS) {
            firestore.collection(collection).whereEqualTo("authorUid", authorUid).get().await()
        }.documents.map { it.id to (it.data ?: emptyMap()) }
    }

    override suspend fun publicPublished(collection: String, limit: Long) = withContext(io) {
        withTimeout(TIMEOUT_MS) {
            firestore.collection(collection)
                .whereEqualTo("visibility", "public")
                .whereEqualTo("status", "published")
                .whereEqualTo("hidden", false)
                .limit(limit)
                .get().await()
        }.documents.map { it.id to (it.data ?: emptyMap()) }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}

@Singleton
class FirebaseMediaUploader @Inject constructor(
    private val storage: FirebaseStorage
) : MediaUploader {
    override suspend fun uploadFile(path: String, localUri: Uri, contentType: String) {
        storage.reference.child(path)
            .putFile(localUri, StorageMetadata.Builder().setContentType(contentType).build())
            .await()
    }

    override suspend fun uploadBytes(path: String, bytes: ByteArray, contentType: String) {
        storage.reference.child(path)
            .putBytes(bytes, StorageMetadata.Builder().setContentType(contentType).build())
            .await()
    }
}

@Singleton
class FirebaseTherapistClaims @Inject constructor(
    private val auth: FirebaseAuth
) : TherapistClaims {
    override suspend fun isVerifiedTherapist(refresh: Boolean): Boolean {
        val user = auth.currentUser ?: return false
        val token = withTimeout(15_000L) { user.getIdToken(refresh).await() }
        return token.claims["therapist"] == true
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TherapistContentModule {
    @Binds abstract fun bindContentStore(impl: FirestoreContentStore): ContentStore
    @Binds abstract fun bindMediaUploader(impl: FirebaseMediaUploader): MediaUploader
    @Binds abstract fun bindTherapistClaims(impl: FirebaseTherapistClaims): TherapistClaims
}
