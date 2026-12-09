package com.example.physiolens.exercise

import com.google.firebase.firestore.FirebaseFirestore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/**
 * The ids of the exercises a person has liked, newest first, for the profile's Liked tab. Reads the person's own like documents with a collection-group query on `likes` filtered on their
 * uid, the only query `firestore.rules` allows for likes. Likes on programs and on anything else
 * called `likes` are skipped: only documents under `exercises/{id}/likes` count.
 */
@Singleton
class LikedExercisesRepository @Inject constructor(private val db: FirebaseFirestore) {
    suspend fun idsFor(uid: String): List<String> =
        db.collectionGroup("likes").whereEqualTo("uid", uid).get().await().documents
            .sortedByDescending { it.getLong("createdAt") ?: 0L }
            .mapNotNull { like ->
                val item = like.reference.parent.parent ?: return@mapNotNull null
                item.id.takeIf { item.parent.id == "exercises" }
            }
            .distinct()
}
