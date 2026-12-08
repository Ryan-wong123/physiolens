package com.example.physiolens.program

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T067: today's plan from an enrollment's schedule snapshot (FR-032, FR-033, FR-035).
 *
 * Progress follows what was done, not the calendar: the next unfinished training day is the
 * plan, so missing days costs nothing and nobody is pushed ahead of the exercises they did.
 * Calendar dates only decide rest days (weekday 0 = Monday) and "today".
 */
class ScheduleResolverTest {

    // 2026-12-07 is a Monday.
    private val mon = LocalDate.of(2026, 12, 7)
    private fun day(offset: Int) = mon.plusDays(offset.toLong())

    private val squat = ProgramItem("squat", 1, sets = 3, reps = 10)
    private val bridge = ProgramItem("bridge", 2, sets = 2, reps = 8, holdSeconds = 5)
    private val raise = ProgramItem("raise", 1, sets = 1, reps = 12)

    // Two training days a week, Sunday is a rest day.
    private val week1 = ProgramWeek(days = listOf(ProgramDay(listOf(squat, bridge)), ProgramDay(listOf(raise))), restDays = listOf(6))
    private val week2 = ProgramWeek(days = listOf(ProgramDay(listOf(squat.copy(reps = 12), bridge)), ProgramDay(listOf(raise))), restDays = listOf(5, 6))

    private fun resolve(
        today: LocalDate,
        sessions: List<DoneSession> = emptyList(),
        weeks: List<ProgramWeek> = listOf(week1, week2),
        start: LocalDate = mon
    ) = ScheduleResolver.resolve(weeks, start, today, sessions)

    private fun did(date: LocalDate, id: String, reps: Int) = DoneSession(date, id, reps)
    private fun fullDay1(date: LocalDate) = listOf(did(date, "squat", 30), did(date, "bridge", 16))

    @Test
    fun firstDayShowsTheFirstTrainingDayWithItsTargets() {
        val plan = resolve(today = mon)
        assertEquals(PlanKind.WORKOUT, plan.kind)
        assertEquals(1, plan.weekNumber)
        assertEquals(1, plan.dayNumber)
        assertEquals(listOf("squat", "bridge"), plan.items.map { it.item.exerciseId })
        assertEquals(listOf(30, 16), plan.items.map { it.targetReps })
        assertEquals(listOf(0, 0), plan.items.map { it.repsDone })
        assertFalse(plan.dayComplete)
        assertFalse(plan.items.any { it.complete })
    }

    @Test
    fun finishingOneExerciseUpdatesItsProgressOnly() {
        val plan = resolve(today = mon, sessions = listOf(did(mon, "squat", 30)))
        assertTrue(plan.items[0].complete)
        assertFalse(plan.items[1].complete)
        assertFalse(plan.dayComplete)
        assertEquals(30, plan.items[0].repsDone)
    }

    @Test
    fun aPartialExerciseCountsItsRepsAndAddsUpAcrossSessions() {
        val plan = resolve(today = mon, sessions = listOf(did(mon, "squat", 10), did(mon, "squat", 12)))
        assertEquals(22, plan.items[0].repsDone)
        assertFalse(plan.items[0].complete)
        assertEquals(8, plan.items[0].remainingReps)
    }

    @Test
    fun doingMoreRepsThanTheTargetStillCompletesTheItem() {
        val plan = resolve(today = mon, sessions = listOf(did(mon, "squat", 45)))
        assertTrue(plan.items[0].complete)
        assertEquals(0, plan.items[0].remainingReps)
    }

    @Test
    fun sessionsOfOtherExercisesDoNotCount() {
        val plan = resolve(today = mon, sessions = listOf(did(mon, "raise", 99)))
        assertEquals(listOf(0, 0), plan.items.map { it.repsDone })
    }

    @Test
    fun theDayIsCompleteWhenEveryItemIsDoneAndTheNextDayIsShownWithItsDate() {
        val plan = resolve(today = mon, sessions = fullDay1(mon))
        assertEquals(PlanKind.WORKOUT, plan.kind)
        assertTrue(plan.dayComplete)
        assertFalse(plan.programComplete)
        val next = plan.next!!
        assertEquals(1, next.weekNumber)
        assertEquals(2, next.dayNumber)
        assertEquals(day(1), next.date)
    }

    @Test
    fun theNextDayBecomesTodaysPlanTheFollowingDay() {
        val plan = resolve(today = day(1), sessions = fullDay1(mon))
        assertEquals(1, plan.weekNumber)
        assertEquals(2, plan.dayNumber)
        assertEquals(listOf("raise"), plan.items.map { it.item.exerciseId })
        assertFalse(plan.dayComplete)
    }

    @Test
    fun aRestDayShowsRestAndWhenTrainingResumes() {
        // Week 1 has Sunday off. Both days done Monday and Tuesday; Sunday is a rest day.
        val sessions = fullDay1(mon) + did(day(1), "raise", 12)
        val plan = resolve(today = day(6), sessions = sessions)
        assertEquals(PlanKind.REST, plan.kind)
        assertEquals(2, plan.weekNumber)
        assertEquals(day(7), plan.next!!.date) // Monday
        assertEquals(1, plan.next!!.dayNumber)
        assertTrue(plan.items.isEmpty())
    }

    @Test
    fun sessionsDoneOnARestDayDoNotMoveTheProgramOn() {
        val sessions = listOf(did(day(6), "squat", 30), did(day(6), "bridge", 16))
        val plan = resolve(today = day(7), sessions = sessions)
        assertEquals(1, plan.weekNumber)
        assertEquals(1, plan.dayNumber)
        assertEquals(listOf(0, 0), plan.items.map { it.repsDone })
    }

    @Test
    fun theRestDaysOfTheCurrentWeekApplyNotTheFirstWeeksOnes() {
        // Week 2 rests Saturday and Sunday; week 1 only Sunday. Finish week 1 on the first two days.
        val sessions = fullDay1(mon) + did(day(1), "raise", 12)
        val saturdayOfWeek2 = day(12)
        assertEquals(PlanKind.REST, resolve(today = saturdayOfWeek2, sessions = sessions).kind)
        // The same Saturday would be a training day if the user were still in week 1.
        assertEquals(PlanKind.WORKOUT, resolve(today = day(5)).kind)
    }

    @Test
    fun missedDaysCostNothingTheProgramWaitsOnTheSameDay() {
        val plan = resolve(today = day(5)) // nothing done for five days
        assertEquals(1, plan.dayNumber)
        assertEquals(1, plan.weekNumber)
        assertEquals(5, plan.gapDays)
        assertTrue(plan.returningAfterBreak)
    }

    @Test
    fun aShortGapIsNotABreakAndASessionTodayIsNeverOne() {
        assertFalse(resolve(today = day(1), sessions = fullDay1(mon)).returningAfterBreak)
        assertFalse(resolve(today = day(2)).returningAfterBreak) // 2 days: the normal rhythm
        assertTrue(resolve(today = day(3)).returningAfterBreak)
    }

    @Test
    fun comingBackAfterABreakResumesWhereTheUserStoppedNotWhereTheCalendarIs() {
        val plan = resolve(today = day(21), sessions = fullDay1(mon)) // three weeks later, a Monday
        assertEquals(1, plan.weekNumber)
        assertEquals(2, plan.dayNumber)
        assertEquals(21, plan.gapDays)
        assertTrue(plan.returningAfterBreak)
    }

    @Test
    fun completingAllTrainingDaysOfAWeekMovesToTheNextWeekWithItsOwnTargets() {
        val sessions = fullDay1(mon) + did(day(1), "raise", 12)
        val plan = resolve(today = day(7), sessions = sessions)
        assertEquals(2, plan.weekNumber)
        assertEquals(1, plan.dayNumber)
        assertEquals(36, plan.items[0].targetReps) // week 2 squat: 3 x 12
    }

    @Test
    fun yesterdaysPartialDayDoesNotCountToday() {
        val plan = resolve(today = day(1), sessions = listOf(did(mon, "squat", 30)))
        assertEquals(1, plan.dayNumber)
        assertEquals(listOf(0, 0), plan.items.map { it.repsDone })
    }

    @Test
    fun theLastTrainingDayFinishesTheProgram() {
        val weeks = listOf(week1)
        val sessions = fullDay1(mon) + did(day(1), "raise", 12)
        val onTheDay = resolve(today = day(1), sessions = sessions, weeks = weeks)
        assertTrue(onTheDay.dayComplete)
        assertTrue(onTheDay.programComplete)
        assertNull(onTheDay.next)
        val later = resolve(today = day(3), sessions = sessions, weeks = weeks)
        assertEquals(PlanKind.FINISHED, later.kind)
    }

    @Test
    fun aProgramThatHasNotStartedYetSaysWhen() {
        val plan = resolve(today = mon, start = day(3))
        assertEquals(PlanKind.NOT_STARTED, plan.kind)
        assertEquals(day(3), plan.startsOn)
    }

    @Test
    fun sessionsBeforeTheStartDateAreIgnored() {
        val plan = resolve(today = day(7), start = day(7), sessions = fullDay1(mon))
        assertEquals(1, plan.dayNumber)
        assertEquals(listOf(0, 0), plan.items.map { it.repsDone })
    }

    @Test
    fun daysWithoutExercisesAreSkippedAndAnEmptyProgramSaysSo() {
        val withEmptyDay = listOf(ProgramWeek(days = listOf(ProgramDay(), ProgramDay(listOf(raise)))))
        val plan = resolve(today = mon, weeks = withEmptyDay)
        assertEquals(2, plan.dayNumber) // numbered as the builder labels it: "Training day 2"
        assertEquals(listOf("raise"), plan.items.map { it.item.exerciseId })
        assertEquals(PlanKind.EMPTY, resolve(today = mon, weeks = listOf(ProgramWeek())).kind)
        assertEquals(PlanKind.EMPTY, resolve(today = mon, weeks = emptyList()).kind)
    }

    @Test
    fun aWeekThatRestsEveryDayDoesNotHangTheResolver() {
        val allRest = listOf(ProgramWeek(days = listOf(ProgramDay(listOf(raise))), restDays = (0..6).toList()))
        val plan = resolve(today = mon, weeks = allRest)
        assertEquals(PlanKind.WORKOUT, plan.kind) // rest days are ignored when there would be no day left
        val done = resolve(today = mon, weeks = allRest, sessions = listOf(did(mon, "raise", 12)))
        assertTrue(done.dayComplete)
    }

    @Test
    fun theTotalsAreForTheWholeProgram() {
        val plan = resolve(today = mon)
        assertEquals(4, plan.totalTrainingDays)
        assertEquals(1, plan.trainingDayNumber)
        assertEquals(2, plan.weekCount)
        val later = resolve(today = day(8), sessions = fullDay1(mon) + did(day(1), "raise", 12))
        assertEquals(3, later.trainingDayNumber)
    }

    @Test
    fun sessionDatesUseTheTimeZoneTheSessionWasDoneIn() {
        // 2026-12-07 23:30 in UTC+8 is 15:30 UTC the same day; 07:30 in UTC+8 on the 8th is 23:30 UTC on the 7th.
        val lateEvening = ScheduleResolver.localDate(startedAtMs = 1_796_657_400_000L, tzOffsetMinutes = 480)
        assertEquals(LocalDate.of(2026, 12, 7), lateEvening)
        val earlyMorning = ScheduleResolver.localDate(startedAtMs = 1_796_657_400_000L + 8 * 3_600_000L, tzOffsetMinutes = 480)
        assertEquals(LocalDate.of(2026, 12, 8), earlyMorning)
        // The same instant, recorded in another zone, is another date: the session keeps its own.
        assertEquals(LocalDate.of(2026, 12, 7), ScheduleResolver.localDate(1_796_657_400_000L, -480))
        assertNotNull(lateEvening)
    }

    @Test
    fun resolvingManyYearsOfSessionsStaysFast() {
        val many = (0 until 4000).map { did(mon.plusDays(it.toLong()), "raise", 12) }
        val plan = resolve(today = mon.plusDays(5000), sessions = many, weeks = List(26) { week1 })
        assertTrue(plan.kind == PlanKind.FINISHED || plan.kind == PlanKind.WORKOUT)
    }
}
