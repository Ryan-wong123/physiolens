package com.example.physiolens.exercise

import android.content.Context
import com.example.physiolens.core.database.di.IoDispatcher
import com.example.physiolens.therapist.ExerciseMapper
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Where the live exercise screen gets exercises and their reference files. */
interface ExerciseCatalog {
    /**
     * Exercises the user can start now: physiotherapists' public published exercises, plus the
     * debug demo exercises in debug builds. Throws when the library cannot be read and there is
     * nothing else to show, so the screen can say so.
     */
    suspend fun exercises(): List<Exercise>

    /** The approved reference for a live exercise, or null when it cannot be loaded or read. */
    suspend fun reference(exercise: Exercise): ReferenceParseResult?

    /**
     * A playable address for the exercise's demo video (FR-011, FR-012), or null when it has none
     * or it cannot be reached. Storage rules allow it for exercises the user can read.
     */
    suspend fun demoUrl(exercise: Exercise): String? = null
}

/**
 * The exercise list. Since US8 it reads the public, published, not hidden exercises from
 * Firestore (`exercises`, firestore.rules); private exercises assigned by a therapist arrive with
 * US9 access records. Debug builds also show the demo exercises bundled in
 * `app/src/debug/assets/seed-exercises/`; a release build has no such assets, so it shows only
 * physiotherapist content (constitution I). The full library screen (search, body areas) is T107.
 *
 * Reference paths starting with `asset:` are read from the app assets; any other path is read
 * from Cloud Storage (`exerciseRefs/{exerciseId}/v{version}.json`, contracts/exercise-reference-format.md).
 */
@Singleton
class SeedAndStorageExerciseCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storage: FirebaseStorage,
    private val firestore: FirebaseFirestore,
    @IoDispatcher private val io: CoroutineDispatcher
) : ExerciseCatalog {

    override suspend fun exercises(): List<Exercise> = withContext(io) {
        val seeds = readAsset("$SEED_DIR/index.json")?.let { SeedExerciseIndex.parse(it) }.orEmpty()
        val library = runCatching {
            withTimeout(NETWORK_MS) {
                firestore.collection("exercises")
                    .whereEqualTo("visibility", "public")
                    .whereEqualTo("status", "published")
                    .whereEqualTo("hidden", false)
                    .limit(LIBRARY_LIMIT)
                    .get().await()
            }.documents.mapNotNull { doc -> doc.data?.let { ExerciseMapper.fromMap(doc.id, it) } }
                // Only content that meets the published rules is offered to patients.
                .filter { it.publishProblems().isEmpty() }
                .sortedBy { it.title.lowercase() }
        }
        val found = library.getOrNull()
        if (found == null && seeds.isEmpty()) throw library.exceptionOrNull() ?: IllegalStateException("library unavailable")
        found.orEmpty() + seeds
    }

    override suspend fun reference(exercise: Exercise): ReferenceParseResult? = withContext(io) {
        val path = exercise.referencePath?.takeIf { it.isNotBlank() } ?: return@withContext null
        val text = if (path.startsWith(ASSET_PREFIX)) {
            readAsset(path.removePrefix(ASSET_PREFIX))
        } else {
            runCatching {
                withTimeout(NETWORK_MS) { storage.reference.child(path).getBytes(MAX_REFERENCE_BYTES).await() }
            }.getOrNull()?.toString(Charsets.UTF_8)
        } ?: return@withContext null
        ExerciseReferenceParser.parse(text)
    }

    override suspend fun demoUrl(exercise: Exercise): String? = withContext(io) {
        val path = exercise.demoVideoPath?.takeIf { it.startsWith("exerciseMedia/") } ?: return@withContext null
        runCatching {
            withTimeout(NETWORK_MS) { storage.reference.child(path).downloadUrl.await().toString() }
        }.getOrNull()
    }

    private fun readAsset(path: String): String? =
        runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()

    companion object {
        const val SEED_DIR = "seed-exercises"
        const val ASSET_PREFIX = "asset:"
        private const val NETWORK_MS = 15_000L
        private const val MAX_REFERENCE_BYTES = 2L * 1024 * 1024
        private const val LIBRARY_LIMIT = 200L

    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ExerciseCatalogModule {
    @Binds
    abstract fun bindExerciseCatalog(impl: SeedAndStorageExerciseCatalog): ExerciseCatalog
}
