package com.example.physiolens.exercise

import android.content.Context
import com.example.physiolens.core.database.di.IoDispatcher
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
    /** Exercises the user can start now. */
    suspend fun exercises(): List<Exercise>

    /** The approved reference for a live exercise, or null when it cannot be loaded or read. */
    suspend fun reference(exercise: Exercise): ReferenceParseResult?
}

/**
 * Phase 4 catalog. The real library (therapist-authored exercises in Firestore) arrives with
 * US8; until then this reads the demo exercises bundled in **debug builds only**
 * (`app/src/debug/assets/seed-exercises/`). A release build has no such assets, so its list is
 * empty rather than showing unreviewed content (constitution I).
 *
 * Reference paths starting with `asset:` are read from the app assets; any other path is read
 * from Cloud Storage (`exerciseRefs/{exerciseId}/v{version}.json`, contracts/exercise-reference-format.md).
 */
@Singleton
class SeedAndStorageExerciseCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storage: FirebaseStorage,
    @IoDispatcher private val io: CoroutineDispatcher
) : ExerciseCatalog {

    override suspend fun exercises(): List<Exercise> = withContext(io) {
        val text = readAsset("$SEED_DIR/index.json") ?: return@withContext emptyList()
        SeedExerciseIndex.parse(text)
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

    private fun readAsset(path: String): String? =
        runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()

    companion object {
        const val SEED_DIR = "seed-exercises"
        const val ASSET_PREFIX = "asset:"
        private const val NETWORK_MS = 15_000L
        private const val MAX_REFERENCE_BYTES = 2L * 1024 * 1024

    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ExerciseCatalogModule {
    @Binds
    abstract fun bindExerciseCatalog(impl: SeedAndStorageExerciseCatalog): ExerciseCatalog
}
