package com.example.physiolens.progress

import com.example.physiolens.exercise.ExerciseSessionRecord
import java.time.Instant
import java.time.ZoneId

/** The period a Progress screen trend view is showing (T096, FR-041). */
enum class TrendPeriod { WEEK, MONTH, ALL_TIME }

/** One point on the pain-over-time chart: the day and that day's average reported level. */
data class PainTrendPoint(val epochDay: Long, val averageLevel: Double)

/**
 * Everything the Progress screen shows for one [period] (FR-041, FR-042, FR-043), computed from
 * sessions and pain logs already loaded from [com.example.physiolens.exercise.ExerciseSessionRepository]
 * and [PainLogRepository]. Pure and deterministic given its inputs, so it is unit tested directly
 * without Room or Firestore (T091).
 */
data class ProgressTrends(
    val period: TrendPeriod,
    val sessionCount: Int,
    /** Mean of repsGood/repsTotal across sessions with repsTotal > 0 in the period; null if none. */
    val goodFormRate: Double?,
    val totalPracticeMs: Long,
    /** Oldest to newest, one point per day that has at least one pain log. */
    val painTrend: List<PainTrendPoint>,
    /**
     * FR-043: true when the average of the 3 most recent pain logs (by [PainLogRecord.createdAt],
     * regardless of period) is at least [PAIN_RULE_RISE] higher than the 3 before them. Always
     * computed from all logs, not just [period], since the rule is about a recent trend, not a
     * fixed window; at least 6 logs are required or it never fires.
     */
    val suggestClinicianContact: Boolean
) {
    companion object {
        const val PAIN_RULE_RISE = 2.0
        const val PAIN_RULE_WINDOW = 3
    }
}

/** Builds [ProgressTrends] for [period] from the owner's full session and pain-log history. */
fun computeTrends(
    sessions: List<ExerciseSessionRecord>,
    painLogs: List<PainLogRecord>,
    period: TrendPeriod,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): ProgressTrends {
    val cutoff = when (period) {
        TrendPeriod.WEEK -> now - 7L * 24 * 3600_000
        TrendPeriod.MONTH -> now - 30L * 24 * 3600_000
        TrendPeriod.ALL_TIME -> Long.MIN_VALUE
    }
    val inPeriod = sessions.filter { it.startedAt >= cutoff }
    val withReps = inPeriod.filter { it.repsTotal > 0 }
    val goodFormRate = if (withReps.isEmpty()) null else
        withReps.map { it.repsGood.toDouble() / it.repsTotal }.average()
    val totalPracticeMs = inPeriod.sumOf { it.durationMs }

    val painInPeriod = painLogs.filter { it.createdAt >= cutoff }
    val painTrend = painInPeriod
        .groupBy { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate().toEpochDay() }
        .toSortedMap()
        .map { (day, logs) -> PainTrendPoint(day, logs.map { it.level }.average()) }

    val suggest = painUpwardRule(painLogs)

    return ProgressTrends(
        period = period,
        sessionCount = inPeriod.size,
        goodFormRate = goodFormRate,
        totalPracticeMs = totalPracticeMs,
        painTrend = painTrend,
        suggestClinicianContact = suggest
    )
}

/**
 * FR-043's pain-upward rule, isolated so it can be tested without building a whole [ProgressTrends]:
 * the mean of the most recent [ProgressTrends.PAIN_RULE_WINDOW] logs is at least
 * [ProgressTrends.PAIN_RULE_RISE] above the mean of the window before them. Fewer than
 * 2 * window logs means there is not enough history, so it never fires.
 */
fun painUpwardRule(painLogs: List<PainLogRecord>): Boolean {
    val window = ProgressTrends.PAIN_RULE_WINDOW
    val sorted = painLogs.sortedBy { it.createdAt }
    if (sorted.size < 2 * window) return false
    val recent = sorted.takeLast(window).map { it.level }.average()
    val previous = sorted.takeLast(2 * window).take(window).map { it.level }.average()
    return recent - previous >= ProgressTrends.PAIN_RULE_RISE
}

/** Days since [epochDay] relative to [today], for a human label like "3 days ago" or "Today". */
fun daysAgoLabel(epochDay: Long, today: Long = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()): String {
    val diff = today - epochDay
    return when {
        diff <= 0 -> "Today"
        diff == 1L -> "Yesterday"
        else -> "$diff days ago"
    }
}

/** The calendar day [millis] falls on in [zone] (used by session history grouping). */
fun epochDayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
