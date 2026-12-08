package com.example.physiolens.progress

import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.SessionMode
import java.util.Calendar
import java.util.TimeZone

/** The time spans the Progress screen can show (FR-041). */
enum class TrendPeriod(val label: String, val days: Int?) {
    WEEK("Week", 7),
    MONTH("Month", 30),
    ALL("All time", null)
}

/** One point of a trend line: [day] is the local calendar day (days since 1970-01-01), [value] the figure for that day. */
data class TrendPoint(val day: Long, val value: Double)

/** How many days of the period had at least one session. [periodDays] is 0 when there is nothing to compare against. */
data class AdherenceTrend(val activeDays: Int, val periodDays: Int)

/**
 * Pain, adherence and form-quality trends worked out from the person's own sessions and pain logs
 * (FR-041), and the "pain is rising" rule behind the clinician suggestion (FR-043).
 *
 * Pure functions with the clock and time zone passed in, so they are easy to test and the same
 * input always gives the same result. Days are the person's local days: a session uses the offset it
 * was done in, a pain log uses [tzOffsetMinutes].
 */
object Trends {
    /** Sessions in a row the rule looks at (spec Assumptions: "3 consecutive sessions"). */
    const val RUN = 3

    /** Rise in average pain, in points, that counts as "sharply upward" (spec Assumptions: "2 or more"). */
    const val RISE_POINTS = 2.0

    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** The local calendar day of [timestamp] in a zone [tzOffsetMinutes] ahead of UTC. */
    fun epochDay(timestamp: Long, tzOffsetMinutes: Int): Long =
        Math.floorDiv(timestamp + tzOffsetMinutes * 60_000L, DAY_MS)

    /** The device's current offset from UTC in minutes at [timestamp]. */
    fun deviceOffsetMinutes(timestamp: Long): Int = TimeZone.getDefault().getOffset(timestamp) / 60_000

    /** "Mon 9 Dec" style label for a trend day, used for chart captions and lists. */
    fun dayLabel(day: Long): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = day * DAY_MS }
        val names = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        return "${names[cal.get(Calendar.DAY_OF_WEEK) - 1]} ${cal.get(Calendar.DAY_OF_MONTH)} ${months[cal.get(Calendar.MONTH)]}"
    }

    private fun firstDay(period: TrendPeriod, today: Long): Long = period.days?.let { today - (it - 1) } ?: Long.MIN_VALUE

    /**
     * Average reported pain per day: every pain log and every pain report made during a session.
     * Days with no report have no point (no data is not "no pain").
     */
    fun painSeries(
        sessions: List<ExerciseSessionRecord>,
        logs: List<PainLogRecord>,
        period: TrendPeriod,
        now: Long,
        tzOffsetMinutes: Int = deviceOffsetMinutes(now)
    ): List<TrendPoint> {
        val from = firstDay(period, epochDay(now, tzOffsetMinutes))
        val reports = buildList {
            logs.forEach { add(epochDay(it.createdAt, tzOffsetMinutes) to it.level) }
            sessions.forEach { s ->
                val day = epochDay(s.startedAt, s.tzOffsetMinutes)
                s.painEvents.forEach { add(day to it.level) }
            }
        }
        return reports.filter { it.first >= from }
            .groupBy({ it.first }, { it.second })
            .map { (day, levels) -> TrendPoint(day, levels.average()) }
            .sortedBy { it.day }
    }

    /**
     * Share of reps with good form per day, 0.0 to 1.0. Only camera sessions count: in a timer or
     * logged session the reps are typed in, nothing judged their form, so they would read as 0%.
     */
    fun formSeries(
        sessions: List<ExerciseSessionRecord>,
        period: TrendPeriod,
        now: Long,
        tzOffsetMinutes: Int = deviceOffsetMinutes(now)
    ): List<TrendPoint> {
        val from = firstDay(period, epochDay(now, tzOffsetMinutes))
        return sessions.filter { it.mode == SessionMode.LIVE && it.repsTotal > 0 }
            .map { epochDay(it.startedAt, it.tzOffsetMinutes) to it }
            .filter { it.first >= from }
            .groupBy({ it.first }, { it.second })
            .map { (day, list) ->
                val good = list.sumOf { it.repsGood }
                val total = list.sumOf { it.repsTotal }
                TrendPoint(day, (good.toDouble() / total).coerceIn(0.0, 1.0))
            }
            .sortedBy { it.day }
    }

    /** Days with at least one session out of the days in the period. All time runs from the first session to today. */
    fun adherence(
        sessions: List<ExerciseSessionRecord>,
        period: TrendPeriod,
        now: Long,
        tzOffsetMinutes: Int = deviceOffsetMinutes(now)
    ): AdherenceTrend {
        val today = epochDay(now, tzOffsetMinutes)
        val days = sessions.map { epochDay(it.startedAt, it.tzOffsetMinutes) }.filter { it <= today }
        val from = firstDay(period, today)
        val inPeriod = days.filter { it >= from }.toSet()
        val periodDays = period.days ?: if (days.isEmpty()) 0 else (today - days.min() + 1).toInt()
        return AdherenceTrend(activeDays = inPeriod.size, periodDays = periodDays)
    }

    /**
     * True when average pain rose by [RISE_POINTS] or more across the latest [RUN] sessions that have
     * a pain figure (FR-043). A session's figure is the average of its in-session pain reports and
     * the pain logs entered for it. Sessions with no pain information are skipped: no data is not
     * "no pain". Only the latest run counts, so the suggestion goes away once the trend settles.
     */
    fun painRising(sessions: List<ExerciseSessionRecord>, logs: List<PainLogRecord>): Boolean {
        val logsBySession = logs.filter { it.sessionId != null }.groupBy({ it.sessionId!! }, { it.level })
        val figures = sessions.sortedBy { it.startedAt }.mapNotNull { s ->
            val levels = s.painEvents.map { it.level } + (logsBySession[s.sessionId] ?: emptyList())
            if (levels.isEmpty()) null else levels.average()
        }
        if (figures.size < RUN) return false
        val run = figures.takeLast(RUN)
        return run.last() - run.first() >= RISE_POINTS
    }
}
