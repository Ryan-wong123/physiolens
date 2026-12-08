package com.example.physiolens.program

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** One finished session reduced to what the plan needs: the day it was done, the exercise and the reps. */
data class DoneSession(val date: LocalDate, val exerciseId: String, val reps: Int)

/** One prescribed exercise for today with how much of it is done. */
data class PlanItem(val item: ProgramItem, val repsDone: Int) {
    val targetReps: Int get() = item.sets * item.reps
    val complete: Boolean get() = repsDone >= targetReps
    val remainingReps: Int get() = (targetReps - repsDone).coerceAtLeast(0)
}

/** The training day that follows today's (or the next after a rest day), with the date it can be done. */
data class NextDay(val weekNumber: Int, val dayNumber: Int, val date: LocalDate)

enum class PlanKind {
    /** The start date is still ahead. */
    NOT_STARTED,

    /** A training day: [TodayPlan.items] lists what to do. */
    WORKOUT,

    /** Today is a rest day of the current week. */
    REST,

    /** Every training day has been done. */
    FINISHED,

    /** The program has no exercises. */
    EMPTY
}

/** What the Home screen shows for an active enrollment (FR-032). */
data class TodayPlan(
    val kind: PlanKind,
    /** Position in the program, 1-based. Zero when there is nothing to show. */
    val weekNumber: Int = 0,
    val dayNumber: Int = 0,
    val weekCount: Int = 0,
    val trainingDayNumber: Int = 0,
    val totalTrainingDays: Int = 0,
    val items: List<PlanItem> = emptyList(),
    val dayComplete: Boolean = false,
    val programComplete: Boolean = false,
    val next: NextDay? = null,
    val startsOn: LocalDate? = null,
    /** Days since the last finished training day (or the start). */
    val gapDays: Int = 0
) {
    /** Three or more days away: the screen welcomes the person back instead of showing a streak (FR-035). */
    val returningAfterBreak: Boolean get() = kind == PlanKind.WORKOUT && !dayComplete && gapDays >= BREAK_DAYS

    companion object {
        const val BREAK_DAYS = 3
    }
}

/**
 * Works out today's plan from an enrollment's schedule snapshot (FR-032, FR-033, FR-035; T072).
 *
 * The plan follows what was done, not the calendar. A program is the list of its training days in
 * order (a week's "days"); the plan is the first one not yet done. A training day is done on a
 * date when the sessions of that date reach every exercise's sets x reps. Missing days therefore
 * costs nothing: the same day is waiting, and nobody skips ahead of exercises they did not do.
 * The calendar only matters for the rest weekdays of the current week (0 = Monday) and for
 * "today". Dates are plain local dates: a session keeps the date of the time zone it was done in,
 * so travelling does not move it.
 */
object ScheduleResolver {

    private class Slot(val weekIndex: Int, val dayInWeek: Int, val items: List<ProgramItem>)

    fun resolve(weeks: List<ProgramWeek>, startDate: LocalDate, today: LocalDate, sessions: List<DoneSession>): TodayPlan {
        val slots = weeks.flatMapIndexed { w, week ->
            week.days.mapIndexedNotNull { d, day -> day.items.takeIf { it.isNotEmpty() }?.let { Slot(w, d + 1, it) } }
        }
        if (slots.isEmpty()) return TodayPlan(PlanKind.EMPTY)
        if (today.isBefore(startDate)) return TodayPlan(PlanKind.NOT_STARTED, weekCount = weeks.size, totalTrainingDays = slots.size, startsOn = startDate)

        val byDate = sessions.filter { !it.date.isBefore(startDate) && !it.date.isAfter(today) }.groupBy { it.date }
        var pos = 0
        var lastDone: LocalDate? = null
        // Only days with sessions can finish a training day: walk those in order, before today.
        for (date in byDate.keys.filter { it.isBefore(today) }.sorted()) {
            if (pos >= slots.size) break
            val slot = slots[pos]
            if (isRestDay(weeks[slot.weekIndex], date)) continue
            if (itemsFor(slot, byDate[date].orEmpty()).all { it.complete }) {
                pos++
                lastDone = date
            }
        }
        if (pos >= slots.size) {
            return TodayPlan(PlanKind.FINISHED, weekCount = weeks.size, totalTrainingDays = slots.size, trainingDayNumber = slots.size, programComplete = true)
        }

        val slot = slots[pos]
        val week = weeks[slot.weekIndex]
        val gap = ChronoUnit.DAYS.between(lastDone ?: startDate, today).toInt().coerceAtLeast(0)
        val base = TodayPlan(
            kind = PlanKind.WORKOUT, weekNumber = slot.weekIndex + 1, dayNumber = slot.dayInWeek, weekCount = weeks.size,
            trainingDayNumber = pos + 1, totalTrainingDays = slots.size, gapDays = gap
        )
        if (isRestDay(week, today)) {
            return base.copy(kind = PlanKind.REST, next = nextDay(slot, weeks, today), gapDays = gap)
        }
        val items = itemsFor(slot, byDate[today].orEmpty())
        val done = items.all { it.complete }
        val last = pos == slots.size - 1
        return base.copy(
            items = items,
            dayComplete = done,
            programComplete = done && last,
            next = if (done && !last) nextDay(slots[pos + 1], weeks, today) else null
        )
    }

    /** The local date of a session: its start time shifted by the offset it was recorded with. */
    fun localDate(startedAtMs: Long, tzOffsetMinutes: Int): LocalDate =
        Instant.ofEpochMilli(startedAtMs).atOffset(ZoneOffset.ofTotalSeconds(tzOffsetMinutes * 60)).toLocalDate()

    private fun itemsFor(slot: Slot, sessions: List<DoneSession>): List<PlanItem> =
        slot.items.map { item -> PlanItem(item, sessions.filter { it.exerciseId == item.exerciseId }.sumOf { it.reps }) }

    /** Rest weekdays only count when they leave at least one day to train. */
    private fun isRestDay(week: ProgramWeek, date: LocalDate): Boolean {
        val rest = week.restDays.filter { it in 0..6 }.toSet()
        return rest.size < 7 && (date.dayOfWeek.value - 1) in rest
    }

    private fun nextDay(slot: Slot, weeks: List<ProgramWeek>, after: LocalDate): NextDay {
        var date = after.plusDays(1)
        // At most a week: a week always keeps one training weekday (see isRestDay).
        repeat(7) { if (isRestDay(weeks[slot.weekIndex], date)) date = date.plusDays(1) }
        return NextDay(slot.weekIndex + 1, slot.dayInWeek, date)
    }
}
