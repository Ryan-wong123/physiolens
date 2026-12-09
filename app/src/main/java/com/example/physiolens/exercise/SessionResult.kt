package com.example.physiolens.exercise

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt

/**
 * How a form score reads in words. A letter grade (S/A/B/C) was used for dance practice; for people
 * recovering from injury a plain phrase is kinder and makes no claim about their recovery.
 */
object FormRating {
    fun label(percent: Int): String = when {
        percent >= 90 -> "Great form"
        percent >= 75 -> "Good form"
        percent >= 50 -> "Getting there"
        else -> "Keep practising"
    }
}

/**
 * One finished session as the summary view shows it, for the patient (right after the session or from
 * their history) and for a linked physiotherapist (from the shared session history). Numbers only.
 */
data class SessionResult(
    val title: String,
    /** "Mon 9 Dec, 14:05" or similar; null right after a session. */
    val whenLabel: String?,
    /** Null when the mode is not known (a shared summary made before it was included). */
    val mode: SessionMode?,
    val repsTotal: Int,
    val repsGood: Int,
    val durationMs: Long? = null,
    val romDegrees: Double? = null,
    val isPersonalBest: Boolean = false,
    /** "Nice work", "Session stopped" ...; only shown right after a session. */
    val headline: String? = null,
    val painNote: String? = null,
    val savedNote: String? = null,
    /** An explanation shown under the numbers, for example when detail is missing. */
    val extraNote: String? = null,
    /** The breakdown over time of a camera session (T197); empty when there is none. */
    val timeline: SessionTimeline = SessionTimeline.EMPTY,
    /** Where on the timeline the patient logged pain (their own phone only; a physiotherapist's view has none). */
    val pain: List<PainMark> = emptyList()
) {
    /** 0-100: the share of counted reps with good form. Only camera sessions are judged; typed-in reps are not. */
    val formPercent: Int? get() = percentOf(mode, repsGood, repsTotal)

    val rating: String? get() = formPercent?.let(FormRating::label)

    companion object {
        fun percentOf(mode: SessionMode?, repsGood: Int, repsTotal: Int): Int? =
            if (mode == SessionMode.LIVE && repsTotal > 0) {
                (repsGood.coerceIn(0, repsTotal) * 100.0 / repsTotal).roundToInt().coerceIn(0, 100)
            } else null

        /** Right after the session: the headline, pain note and saved note are the ones the old summary showed. */
        fun from(saved: SavedSession, title: String, isPersonalBest: Boolean): SessionResult {
            val rows = SummaryRows.from(saved)
            val r = saved.record
            return SessionResult(
                title = title, whenLabel = null, mode = r.mode, repsTotal = r.repsTotal, repsGood = r.repsGood,
                durationMs = r.durationMs, romDegrees = r.romDegrees, isPersonalBest = isPersonalBest,
                headline = rows.headline, painNote = rows.painNote, savedNote = rows.savedNote, timeline = r.timeline,
                pain = TimelineBuilder.painMarks(r.timeline, r.painEvents)
            )
        }

        /** A past session opened from the history. */
        fun fromRecord(r: ExerciseSessionRecord, title: String, whenLabel: String): SessionResult {
            val rows = SummaryRows.from(SavedSession(r, r.synced, endedByPain = false))
            return SessionResult(
                title = title, whenLabel = whenLabel, mode = r.mode, repsTotal = r.repsTotal, repsGood = r.repsGood,
                durationMs = r.durationMs, romDegrees = r.romDegrees, painNote = rows.painNote, savedNote = rows.savedNote,
                timeline = r.timeline, pain = TimelineBuilder.painMarks(r.timeline, r.painEvents)
            )
        }
    }
}

/**
 * The patient's best form score for each exercise, kept on this phone (as the dance app kept its best
 * alignment). A session only counts as a "new personal best" when it beats an earlier one, so the very
 * first session never shows the banner, and very short sessions are ignored.
 */
class PersonalBests internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("exercise_personal_bests", Context.MODE_PRIVATE))

    /** Records [percent] when it is the best so far; true only when it beat an earlier best. */
    fun record(uid: String, exerciseId: String, mode: SessionMode, repsTotal: Int, percent: Int?): Boolean {
        if (mode != SessionMode.LIVE || percent == null || repsTotal < MIN_REPS) return false
        val key = "best_${uid}_$exerciseId"
        val previous = prefs.getInt(key, -1)
        if (percent <= previous) return false
        prefs.edit().putInt(key, percent).apply()
        return previous >= 0
    }

    companion object {
        /** Fewer counted reps than this say too little for a "best". */
        const val MIN_REPS = 3
    }
}
