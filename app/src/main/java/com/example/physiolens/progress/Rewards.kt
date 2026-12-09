package com.example.physiolens.progress

import com.google.firebase.firestore.FirebaseFirestore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The person's points, badges and the days they exercised this week, kept by the
 * `pointsFromSession` Cloud Function at `users/{uid}/rewards/current` (tasks.md T166). The app only
 * reads it. It is a personal tally: nothing here compares the person with anyone.
 */
data class RewardsRecord(
    val totalPoints: Int,
    val sessionCount: Int,
    val totalActiveDays: Int,
    /** Bit 0 is Monday of this week, bit 6 Sunday. */
    val weekDaysMask: Int,
    val badges: List<String>
) {
    /** Days of this week with a session, 0 to 7. */
    val weekDays: Int get() = Integer.bitCount(weekDaysMask and 0x7F)

    companion object {
        /** Reads the Firestore document; a missing or wrong-typed field counts as zero. */
        fun from(data: Map<String, Any?>): RewardsRecord {
            fun num(key: String) = ((data[key] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
            return RewardsRecord(
                totalPoints = num("totalPoints"), sessionCount = num("sessionCount"),
                totalActiveDays = num("totalActiveDays"), weekDaysMask = num("weekDaysMask"),
                badges = (data["badges"] as? List<*>).orEmpty().filterIsInstance<String>()
            )
        }
    }
}

/** A level on the achievements panel. */
data class AchievementLevel(val level: Int, val title: String, val pointsRequired: Int, val emoji: String)

val ACHIEVEMENT_LEVELS = listOf(
    AchievementLevel(1, "Beginner", 0, "🌰"),
    AchievementLevel(2, "Mover", 200, "🌱"),
    AchievementLevel(3, "Exerciser", 500, "🌿"),
    AchievementLevel(4, "Athlete", 1000, "🌸"),
    AchievementLevel(5, "Champion", 2000, "🌳")
)

/** The level reached with [totalPoints]. */
fun levelForPoints(totalPoints: Int): AchievementLevel =
    ACHIEVEMENT_LEVELS.lastOrNull { totalPoints >= it.pointsRequired } ?: ACHIEVEMENT_LEVELS.first()

/** The level after the current one, or null at the top. */
fun nextLevelForPoints(totalPoints: Int): AchievementLevel? {
    val current = levelForPoints(totalPoints)
    return ACHIEVEMENT_LEVELS.firstOrNull { it.level == current.level + 1 }
}

/** A badge, awarded by the server (functions/rewards.js) from the thresholds in [description]. */
data class BadgeDefinition(val id: String, val name: String, val description: String, val emoji: String)

val ALL_BADGES = listOf(
    BadgeDefinition("FIRST_SESSION", "First Steps", "Finish your first exercise session", "👣"),
    BadgeDefinition("GOOD_FORM", "Good Form", "Reach 95% form over at least 5 counted reps", "🎯"),
    BadgeDefinition("CLEAN_REPS", "Clean Reps", "Do 8 or more reps and count every one as good", "✨"),
    BadgeDefinition("HIGH_SCORER", "High Scorer", "Earn 90 or more points in one session", "⭐"),
    BadgeDefinition("DEDICATED", "Dedicated", "Collect 500 points in total", "🏅"),
    BadgeDefinition("ELITE", "Elite", "Collect 1000 points in total", "👑"),
    BadgeDefinition("STREAK_STARTER", "Streak Starter", "Exercise on 3 different days in a week", "🔥"),
    BadgeDefinition("WEEK_WARRIOR", "Week Warrior", "Exercise on all 7 days of a week", "⚡")
)

@Singleton
class RewardsRepository @Inject constructor(private val db: FirebaseFirestore) {
    /** The record as it changes; null until the server has written one. */
    fun record(uid: String): Flow<RewardsRecord?> = callbackFlow {
        val reg = db.collection("users").document(uid).collection("rewards").document("current")
            .addSnapshotListener { snap, error ->
                if (error != null) trySend(null)
                else trySend(snap?.takeIf { it.exists() }?.data?.let(RewardsRecord::from))
            }
        awaitClose { reg.remove() }
    }
}
