package com.example.physiolens.exercise

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** A comment on an exercise or programme, shown under the writer's username only (FR-110, FR-111). */
data class ItemComment(val id: String, val uid: String, val username: String, val text: String, val createdAt: Long)

/** Likes and comments on exercises and programmes (FR-111). [collection] is `exercises` or `programs`. */
interface SocialStore {
    fun likedByMe(collection: String, itemId: String, uid: String): Flow<Boolean>
    fun comments(collection: String, itemId: String): Flow<List<ItemComment>>
    suspend fun setLiked(collection: String, itemId: String, uid: String, liked: Boolean): Result<Unit>
    suspend fun addComment(collection: String, itemId: String, uid: String, text: String): Result<Unit>
    suspend fun deleteComment(collection: String, itemId: String, commentId: String): Result<Unit>
}

/** Rules shared with firestore.rules (`Comment.text`: 1 to 1000 characters). */
object CommentRules {
    const val TEXT_MAX = 1_000
    const val NO_USERNAME = "Choose a username in your profile before commenting."

    fun clean(raw: String): String = raw.trim().take(TEXT_MAX)
}

@Singleton
class ExerciseSocialRepository @Inject constructor(private val firestore: FirebaseFirestore) : SocialStore {
    private fun item(collection: String, itemId: String) = firestore.collection(collection).document(itemId)

    override fun likedByMe(collection: String, itemId: String, uid: String): Flow<Boolean> = callbackFlow {
        val reg = item(collection, itemId).collection("likes").document(uid)
            .addSnapshotListener { snap, err -> trySend(err == null && snap?.exists() == true) }
        awaitClose { reg.remove() }
    }

    /** Visible comments only, oldest first; a hidden comment never reaches this list (rules + `hidden == false`). */
    override fun comments(collection: String, itemId: String): Flow<List<ItemComment>> = callbackFlow {
        val reg = item(collection, itemId).collection("comments")
            .whereEqualTo("hidden", false)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limit(COMMENTS_LIMIT)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                trySend(snap?.documents.orEmpty().mapNotNull { d ->
                    val text = d.getString("text") ?: return@mapNotNull null
                    ItemComment(
                        id = d.id,
                        uid = d.getString("uid").orEmpty(),
                        username = d.getString("username").orEmpty(),
                        text = text,
                        createdAt = d.getLong("createdAt") ?: 0L
                    )
                })
            }
        awaitClose { reg.remove() }
    }

    override suspend fun setLiked(collection: String, itemId: String, uid: String, liked: Boolean): Result<Unit> = runCatching {
        val ref = item(collection, itemId).collection("likes").document(uid)
        if (liked) ref.set(mapOf("uid" to uid, "createdAt" to System.currentTimeMillis())).await() else ref.delete().await()
    }

    override suspend fun addComment(collection: String, itemId: String, uid: String, text: String): Result<Unit> = runCatching {
        val clean = CommentRules.clean(text)
        require(clean.isNotEmpty()) { "Write something first" }
        // The rules require the stored username to be the person's own (FR-110).
        val username = firestore.collection("users").document(uid).get().await().getString("username").orEmpty()
        require(username.isNotBlank()) { CommentRules.NO_USERNAME }
        val ref = item(collection, itemId).collection("comments").document()
        ref.set(
            mapOf(
                "id" to ref.id,
                "uid" to uid,
                "username" to username,
                "text" to clean,
                "hidden" to false,
                "createdAt" to System.currentTimeMillis()
            )
        ).await()
    }

    override suspend fun deleteComment(collection: String, itemId: String, commentId: String): Result<Unit> = runCatching {
        item(collection, itemId).collection("comments").document(commentId).delete().await()
    }

    private companion object {
        const val COMMENTS_LIMIT = 100L
    }
}
