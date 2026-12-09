package com.example.physiolens.leaderboard

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The recovery leaderboard (T125, FR-114): consistency only, for everyone who has a username (and has not left, an older choice that is still honoured). It shows
 * a username, the days in a row and the planned days done this week. It never ranks form quality, pain,
 * reps or anything about the condition. Entries are written by Cloud Functions (`functions/leaderboard.js`).
 */
data class BoardStat(
    val uid: String,
    val username: String,
    val streak: Int,
    val bestStreak: Int,
    val weekCompleted: Int,
    val weekPlanned: Int
)

data class BoardEntry(
    val rank: Int,
    val uid: String,
    val username: String,
    val streak: Int,
    val bestStreak: Int,
    val weekCompleted: Int,
    val weekPlanned: Int,
    val isMe: Boolean
)

/** What the board is ranked by. Both are about showing up, never about how well an exercise was done (FR-114). */
enum class BoardMetric(val label: String) {
    STREAK("Streak"),
    THIS_WEEK("This week")
}

object BoardRanking {
    /**
     * By [metric]: the longest current streak first (then the most planned days done this week), or the
     * most planned days done this week first (then the longest streak); the name breaks any remaining tie.
     * People with the same pair of numbers share a rank. Entries with no username are left out (older
     * entries, which have none).
     */
    fun rank(stats: List<BoardStat>, myUid: String, metric: BoardMetric = BoardMetric.STREAK): List<BoardEntry> {
        val byStreak = metric == BoardMetric.STREAK
        val order = if (byStreak) compareByDescending<BoardStat> { it.streak }.thenByDescending { it.weekCompleted }
        else compareByDescending<BoardStat> { it.weekCompleted }.thenByDescending { it.streak }
        val sorted = stats
            .filter { it.username.isNotBlank() }
            .sortedWith(order.thenBy { it.username })
        var lastKey: Pair<Int, Int>? = null
        var lastRank = 0
        return sorted.mapIndexed { i, s ->
            val key = if (byStreak) s.streak to s.weekCompleted else s.weekCompleted to s.streak
            val rank = if (key == lastKey) lastRank else i + 1
            lastKey = key; lastRank = rank
            BoardEntry(rank, s.uid, s.username, s.streak, s.bestStreak, s.weekCompleted, s.weekPlanned, s.uid == myUid)
        }
    }

    /** "5 days in a row" / "1 day in a row". */
    fun streakLabel(days: Int) = if (days == 1) "1 day in a row" else "$days days in a row"

    fun weekLabel(entry: BoardEntry) =
        if (entry.weekPlanned > 0) "${entry.weekCompleted} of ${entry.weekPlanned} planned days this week" else "No planned days this week"
}

/** Where the board's entries live. */
interface BoardStore {
    fun entries(): Flow<List<BoardStat>>
}

@Singleton
class FirestoreBoardStore @Inject constructor(private val db: FirebaseFirestore) : BoardStore {
    override fun entries(): Flow<List<BoardStat>> = callbackFlow {
        val reg = db.collection("leaderboardStats")
            .orderBy("streak", Query.Direction.DESCENDING)
            .limit(LIMIT)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                trySend(snap?.documents.orEmpty().mapNotNull { d ->
                    val username = d.getString("username") ?: return@mapNotNull null
                    BoardStat(
                        uid = d.getString("uid") ?: d.id,
                        username = username,
                        streak = d.getLong("streak")?.toInt() ?: 0,
                        bestStreak = d.getLong("bestStreak")?.toInt() ?: 0,
                        weekCompleted = d.getLong("weekCompleted")?.toInt() ?: 0,
                        weekPlanned = d.getLong("weekPlanned")?.toInt() ?: 0
                    )
                })
            }
        awaitClose { reg.remove() }
    }

    private companion object { const val LIMIT = 50L }
}
