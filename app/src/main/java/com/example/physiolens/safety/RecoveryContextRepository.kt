package com.example.physiolens.safety

import com.google.firebase.firestore.FirebaseFirestore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/** The person's optional recovery context (spec FR-004): editable and deletable. */
interface RecoveryContextRepository {
    /** The saved context, or null if none. */
    suspend fun load(uid: String): Result<RecoveryContext?>

    /** Creates or replaces the context. Fails if it breaks the field limits. */
    suspend fun save(uid: String, context: RecoveryContext): Result<Unit>

    /** Removes the context entirely. */
    suspend fun delete(uid: String): Result<Unit>
}

/** Stores the context in `users/{uid}/recovery/context`, readable by the owner only. */
@Singleton
class FirebaseRecoveryContextRepository @Inject constructor(
    private val db: FirebaseFirestore
) : RecoveryContextRepository {

    private fun doc(uid: String) = db.collection("users").document(uid).collection("recovery").document("context")

    override suspend fun load(uid: String): Result<RecoveryContext?> = runCatching {
        val snap = doc(uid).get().await()
        if (!snap.exists()) return@runCatching null
        @Suppress("UNCHECKED_CAST")
        val names = (snap.get("bodyAreas") as? List<String>).orEmpty()
        RecoveryContext(
            bodyAreas = names.mapNotNull { n -> BodyArea.entries.firstOrNull { it.name == n } },
            conditionLabel = snap.getString("conditionLabel").orEmpty(),
            clinicianCleared = snap.getBoolean("clinicianCleared") ?: false
        )
    }

    override suspend fun save(uid: String, context: RecoveryContext): Result<Unit> = runCatching {
        val problems = context.problems()
        require(problems.isEmpty()) { problems.joinToString() }
        doc(uid).set(
            mapOf(
                "bodyAreas" to context.bodyAreas.map { it.name },
                "conditionLabel" to context.conditionLabel.trim(),
                "clinicianCleared" to context.clinicianCleared,
                "updatedAt" to System.currentTimeMillis()
            )
        ).await()
        Unit
    }

    override suspend fun delete(uid: String): Result<Unit> = runCatching {
        doc(uid).delete().await()
        Unit
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RecoveryContextModule {
    @Binds abstract fun bind(impl: FirebaseRecoveryContextRepository): RecoveryContextRepository
}
