package com.example.physiolens.exercise

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * FR-095 / US8 scenario 5: when a physiotherapist edits a published exercise, a patient who used
 * an earlier version sees what changed before starting it. Someone opening the exercise for the
 * first time has nothing to compare with, so sees no notice.
 */
object ExerciseChangeNotice {
    const val FALLBACK = "This exercise was updated by its physiotherapist."

    fun noteFor(exercise: Exercise, lastSeenVersion: Int?): String? {
        if (lastSeenVersion == null || exercise.version <= lastSeenVersion) return null
        return exercise.changeNote?.trim()?.takeIf { it.isNotEmpty() } ?: FALLBACK
    }
}

/**
 * Remembers which version of each exercise this account last started, on this device only.
 * Holds exercise ids and version numbers, no health data.
 */
interface ExerciseVersionsSeen {
    suspend fun lastSeen(uid: String, exerciseId: String): Int?
    suspend fun markSeen(uid: String, exerciseId: String, version: Int)
}

private val Context.exerciseVersionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "exercise_versions_seen")

@Singleton
class DataStoreExerciseVersionsSeen @Inject constructor(
    @ApplicationContext private val context: Context
) : ExerciseVersionsSeen {
    private fun key(uid: String, exerciseId: String) = intPreferencesKey("v_${uid}_$exerciseId")

    override suspend fun lastSeen(uid: String, exerciseId: String): Int? =
        runCatching { context.exerciseVersionsDataStore.data.first()[key(uid, exerciseId)] }.getOrNull()

    override suspend fun markSeen(uid: String, exerciseId: String, version: Int) {
        runCatching {
            context.exerciseVersionsDataStore.edit { prefs ->
                val k = key(uid, exerciseId)
                // Never go back: an older cached copy must not hide a later change.
                if ((prefs[k] ?: 0) < version) prefs[k] = version
            }
        }
    }
}

@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
abstract class ExerciseVersionsSeenModule {
    @dagger.Binds
    abstract fun bind(impl: DataStoreExerciseVersionsSeen): ExerciseVersionsSeen
}
