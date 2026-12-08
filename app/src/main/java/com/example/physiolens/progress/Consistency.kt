package com.example.physiolens.progress

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * The person's consistency, kept by the `consistencyFromSession` Cloud Function at
 * `users/{uid}/consistency/current` (FR-051, FR-052). The app only reads it. It is about the
 * person's own habit: nothing here compares them with anyone.
 */
data class ConsistencyRecord(
    val streak: Int,
    val bestStreak: Int,
    val weekPlanned: Int,
    val weekCompleted: Int,
    val milestones: List<String>
) {
    /** The newest milestone reached, as the number of days (3, 7, 14, 30, ...), or null. */
    val latestMilestoneDays: Int? get() = milestones.mapNotNull(Consistency::daysOf).maxOrNull()

    companion object {
        /** Reads the Firestore document; a missing or wrong-typed field counts as zero. */
        fun from(data: Map<String, Any?>): ConsistencyRecord {
            fun num(key: String) = ((data[key] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
            return ConsistencyRecord(
                streak = num("streak"), bestStreak = num("bestStreak"),
                weekPlanned = num("weekPlanned"), weekCompleted = num("weekCompleted"),
                milestones = (data["milestones"] as? List<*>).orEmpty().filterIsInstance<String>()
            )
        }
    }
}

/** Wording for the consistency card. Supportive and plain: no pressure, no ranking, no health claims (FR-052). */
object Consistency {
    private const val PREFIX = "streak-"

    fun daysOf(milestoneId: String): Int? =
        milestoneId.removePrefix(PREFIX).takeIf { milestoneId.startsWith(PREFIX) }?.toIntOrNull()

    /** A short congratulation for reaching [days] days in a row. */
    fun milestoneMessage(days: Int): String = when {
        days >= 100 -> "100 days in a row. That is a real habit."
        days >= 60 -> "60 days in a row. Steady effort, well done."
        days >= 30 -> "30 days in a row. Well done."
        days >= 14 -> "Two weeks in a row. Keep it gentle and steady."
        days >= 7 -> "A full week in a row. Well done."
        days >= 3 -> "3 days in a row. A good start."
        else -> ""
    }

    fun streakText(streak: Int): String = when (streak) {
        0 -> "No streak yet"
        1 -> "1 day in a row"
        else -> "$streak days in a row"
    }

    fun weekText(planned: Int, completed: Int): String = when {
        planned > 0 -> "This week: $completed of $planned planned days"
        completed > 0 -> "This week: $completed ${if (completed == 1) "day" else "days"} of exercise"
        else -> "This week: nothing yet"
    }
}

/** Reads the record and asks the server to refresh it for today (`weeklyGoals`). */
@Singleton
class ConsistencyRepository @Inject constructor(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions
) {
    /** The record as it changes; null until the server has written one. */
    fun record(uid: String): Flow<ConsistencyRecord?> = callbackFlow {
        val reg = db.collection("users").document(uid).collection("consistency").document("current")
            .addSnapshotListener { snap, error ->
                if (error != null) trySend(null)
                else trySend(snap?.takeIf { it.exists() }?.data?.let(ConsistencyRecord::from))
            }
        awaitClose { reg.remove() }
    }

    /** Brings the record up to date for a new day or week. A failure (offline) is ignored: the last record stays. */
    suspend fun refresh() {
        runCatching { withTimeout(10_000) { functions.getHttpsCallable("weeklyGoals").call().await() } }
    }
}
