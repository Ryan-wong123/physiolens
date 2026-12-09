package com.example.physiolens.progress

import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.SessionMode
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** A span of local calendar days (days since 1970-01-01), both ends included. */
data class SummaryRange(val fromDay: Long, val toDay: Long) {
    operator fun contains(day: Long) = day in fromDay..toDay
}

/**
 * The recovery summary the person can share with a clinician (FR-060): a short, plain-text report of
 * what they did and reported over a chosen period.
 *
 * Plain text so any app can receive it. It is built only from the person's own records and only when
 * they ask for it: nothing here is sent anywhere (see ShareSummaryDialog). It holds no ids, no account
 * details and, unless the person ticks the option, none of their pain notes. It makes no health claim.
 */
object RecoverySummary {

    const val DISCLAIMER =
        "Reported by the person in the PhysioLens app. It is not a medical record and does not diagnose anything."

    /** The days a [period] covers, ending today. "All time" starts at the earliest record (today if there is none). */
    fun rangeFor(
        period: TrendPeriod,
        now: Long,
        sessions: List<ExerciseSessionRecord>,
        logs: List<PainLogRecord>,
        tzOffsetMinutes: Int = Trends.deviceOffsetMinutes(now)
    ): SummaryRange {
        val today = Trends.epochDay(now, tzOffsetMinutes)
        val days = period.days
        if (days != null) return SummaryRange(today - (days - 1), today)
        val first = (sessions.map { Trends.epochDay(it.startedAt, it.tzOffsetMinutes) } +
            logs.map { Trends.epochDay(it.createdAt, tzOffsetMinutes) }).minOrNull() ?: today
        return SummaryRange(minOf(first, today), today)
    }

    /**
     * The summary text for [range]. [exerciseNames] maps exercise ids to titles; an unknown id is
     * listed as "Another exercise" so no id leaks into the text. Pain notes appear only when
     * [includeNotes] is true.
     */
    fun build(
        sessions: List<ExerciseSessionRecord>,
        logs: List<PainLogRecord>,
        exerciseNames: Map<String, String>,
        range: SummaryRange,
        includeNotes: Boolean,
        now: Long,
        tzOffsetMinutes: Int = Trends.deviceOffsetMinutes(now)
    ): String {
        val inRange = sessions.filter { Trends.epochDay(it.startedAt, it.tzOffsetMinutes) in range }
            .sortedBy { it.startedAt }
        val logsInRange = logs.filter { Trends.epochDay(it.createdAt, tzOffsetMinutes) in range }
            .sortedBy { it.createdAt }

        val out = StringBuilder()
        out.appendLine("Recovery summary")
        out.appendLine("${dateLabel(range.fromDay)} to ${dateLabel(range.toDay)}")
        out.appendLine()

        if (inRange.isEmpty() && logsInRange.isEmpty()) {
            out.appendLine("No sessions or pain reports in this period.")
        } else {
            appendSessions(out, inRange, exerciseNames)
            appendPain(out, inRange, logsInRange, includeNotes, tzOffsetMinutes)
        }

        out.appendLine()
        out.appendLine(DISCLAIMER)
        return out.toString().trimEnd()
    }

    private fun appendSessions(out: StringBuilder, sessions: List<ExerciseSessionRecord>, names: Map<String, String>) {
        if (sessions.isEmpty()) {
            out.appendLine("Sessions: none")
            return
        }
        val activeDays = sessions.map { Trends.epochDay(it.startedAt, it.tzOffsetMinutes) }.distinct().size
        out.appendLine("Sessions: ${sessions.size} on $activeDays ${plural(activeDays, "day", "days")}")
        out.appendLine("Reps: ${sessions.sumOf { it.repsTotal }} in total" + goodFormText(sessions))
        out.appendLine()
        out.appendLine("By exercise")
        sessions.groupBy { it.exerciseId }
            .map { (id, list) -> (names[id] ?: "Another exercise") to list }
            .sortedWith(compareByDescending<Pair<String, List<ExerciseSessionRecord>>> { it.second.size }.thenBy { it.first })
            .forEach { (title, list) ->
                out.appendLine("- $title: ${list.size} ${plural(list.size, "session", "sessions")}, ${list.sumOf { it.repsTotal }} reps")
            }
        out.appendLine()
    }

    /** ", N with good form (P%)", counted over camera sessions only: that is where form is judged. */
    private fun goodFormText(sessions: List<ExerciseSessionRecord>): String {
        val live = sessions.filter { it.mode == SessionMode.LIVE && it.repsTotal > 0 }
        val total = live.sumOf { it.repsTotal }
        if (total == 0) return ""
        val good = live.sumOf { it.repsGood }
        val percent = Math.round(good * 100.0 / total).toInt()
        return ", $good with good form ($percent%)"
    }

    private fun appendPain(
        out: StringBuilder,
        sessions: List<ExerciseSessionRecord>,
        logs: List<PainLogRecord>,
        includeNotes: Boolean,
        tzOffsetMinutes: Int
    ) {
        val reports = logs.map { it.level } + sessions.flatMap { s -> s.painEvents.map { it.level } }
        if (reports.isEmpty()) {
            out.appendLine("Pain reports: none")
            return
        }
        val average = reports.sum().toDouble() / reports.size
        out.appendLine(
            "Pain reports: ${reports.size}, average ${String.format(Locale.ROOT, "%.1f", average)} out of 10, highest ${reports.max()}"
        )
        if (logs.isNotEmpty()) {
            out.appendLine()
            out.appendLine("Pain log")
            logs.forEach { log ->
                val day = dateLabel(Trends.epochDay(log.createdAt, tzOffsetMinutes))
                val note = log.note?.takeIf { includeNotes }?.let { " - $it" }.orEmpty()
                out.appendLine("- $day: ${log.level} out of 10$note")
            }
        }
    }

    private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many

    /** "12 Mar 2026" for a local calendar day. */
    internal fun dateLabel(day: Long): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = day * 24L * 60 * 60 * 1000 }
        val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        return "${cal.get(Calendar.DAY_OF_MONTH)} ${months[cal.get(Calendar.MONTH)]} ${cal.get(Calendar.YEAR)}"
    }
}
