package com.example.physiolens.notification

import com.example.physiolens.program.Enrollment
import com.example.physiolens.program.EnrollmentSource
import com.example.physiolens.program.EnrollmentStatus
import com.example.physiolens.program.PlanKind
import com.example.physiolens.program.ProgramWeek
import com.example.physiolens.program.TodayPlan
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T101: the daily reminder follows the program's schedule (FR-050) and stays neutral (FR-053). */
class ReminderScheduleTest {

    private val zone = ZoneId.of("Asia/Singapore")
    // Tuesday 8 December 2026, 07:00.
    private val now = ZonedDateTime.of(2026, 12, 8, 7, 0, 0, 0, zone)

    private fun next(plan: ReminderPlan, hour: Int = 9, minute: Int = 0, from: ZonedDateTime = now) = plan.nextTrigger(from, hour, minute)

    @Test
    fun withNoProgramTheReminderIsEveryDay() {
        assertEquals(now.withHour(9), next(ReminderPlan.Daily))
        // 09:00 has passed: tomorrow.
        assertEquals(now.plusDays(1).withHour(9), next(ReminderPlan.Daily, from = now.withHour(10)))
    }

    @Test
    fun aTimeThatIsExactlyNowIsNotDueYet() {
        assertEquals(now.plusDays(1), next(ReminderPlan.Daily, hour = 7, minute = 0))
    }

    @Test
    fun restWeekdaysAreSkipped() {
        // Saturday (5) and Sunday (6) are rest days. From Friday evening the next reminder is Monday.
        val friday = ZonedDateTime.of(2026, 12, 11, 20, 0, 0, 0, zone)
        val plan = ReminderPlan.Program(setOf(5, 6))
        val at = next(plan, from = friday)!!
        assertEquals(DayOfWeek.MONDAY, at.dayOfWeek)
        assertEquals(LocalDate.of(2026, 12, 14), at.toLocalDate())
    }

    @Test
    fun todayIsSkippedOnceTodaysTrainingIsDone() {
        val done = ReminderPlan.Program(emptySet(), doneOn = LocalDate.of(2026, 12, 8))
        assertEquals(LocalDate.of(2026, 12, 9), next(done)!!.toLocalDate())
        // A "done" date from yesterday does not affect today.
        val yesterday = ReminderPlan.Program(emptySet(), doneOn = LocalDate.of(2026, 12, 7))
        assertEquals(LocalDate.of(2026, 12, 8), next(yesterday)!!.toLocalDate())
    }

    @Test
    fun doneTodayAndTomorrowIsRestMeansTheDayAfter() {
        val plan = ReminderPlan.Program(setOf(2), doneOn = LocalDate.of(2026, 12, 8)) // Wednesday rests
        assertEquals(LocalDate.of(2026, 12, 10), next(plan)!!.toLocalDate())
    }

    @Test
    fun aPausedOrFinishedProgramHasNoReminder() {
        assertNull(next(ReminderPlan.Off))
    }

    @Test
    fun theTimeFollowsThePhonesZone() {
        val auckland = now.withZoneSameInstant(ZoneId.of("Pacific/Auckland")).withHour(7).withMinute(0)
        val at = next(ReminderPlan.Daily, from = auckland)!!
        assertEquals(9, at.hour)
        assertEquals(ZoneId.of("Pacific/Auckland"), at.zone)
    }

    @Test
    fun theStoredFormRoundTripsAndUnreadableMeansEveryDay() {
        for (plan in listOf(
            ReminderPlan.Daily, ReminderPlan.Off, ReminderPlan.Program(emptySet()),
            ReminderPlan.Program(setOf(5, 6)), ReminderPlan.Program(setOf(0), LocalDate.of(2026, 12, 8))
        )) assertEquals(plan, ReminderPlan.decode(plan.encode()))
        assertEquals(ReminderPlan.Daily, ReminderPlan.decode(null))
        assertEquals(ReminderPlan.Daily, ReminderPlan.decode("garbage"))
        assertEquals(ReminderPlan.Program(setOf(5)), ReminderPlan.decode("program:5,9,x:not-a-date"))
    }

    // ── From the person's program ────────────────────────────────────────────

    private fun enrollment(status: EnrollmentStatus = EnrollmentStatus.ACTIVE, weeks: List<ProgramWeek>) = Enrollment(
        id = "e", programId = "p", programVersion = 1, programTitle = "Knee", source = EnrollmentSource.SELF, assignedBy = null,
        therapistNote = null, durationWeeks = weeks.size, weeks = weeks, exerciseTitles = emptyMap(),
        startDate = LocalDate.of(2026, 12, 7), status = status, createdAt = 0, updatedAt = 0
    )

    private val twoWeeks = listOf(ProgramWeek(restDays = listOf(6)), ProgramWeek(restDays = listOf(5, 6)))
    private val today = LocalDate.of(2026, 12, 8)

    @Test
    fun noProgramMeansEveryDay() {
        assertEquals(ReminderPlan.Daily, ReminderPlan.from(null, null, today))
        assertEquals(ReminderPlan.Daily, ReminderPlan.from(enrollment(EnrollmentStatus.ENDED, twoWeeks), null, today))
    }

    @Test
    fun anActiveProgramUsesTheRestDaysOfTheWeekThePlanIsIn() {
        val week1 = TodayPlan(PlanKind.WORKOUT, weekNumber = 1)
        val week2 = TodayPlan(PlanKind.WORKOUT, weekNumber = 2)
        assertEquals(ReminderPlan.Program(setOf(6)), ReminderPlan.from(enrollment(weeks = twoWeeks), week1, today))
        assertEquals(ReminderPlan.Program(setOf(5, 6)), ReminderPlan.from(enrollment(weeks = twoWeeks), week2, today))
    }

    @Test
    fun aFinishedDayIsRemembered() {
        val done = TodayPlan(PlanKind.WORKOUT, weekNumber = 1, dayComplete = true)
        assertEquals(ReminderPlan.Program(setOf(6), today), ReminderPlan.from(enrollment(weeks = twoWeeks), done, today))
    }

    @Test
    fun pausedFinishedOrCompleteProgramsGiveNoReminder() {
        assertEquals(ReminderPlan.Off, ReminderPlan.from(enrollment(EnrollmentStatus.PAUSED, twoWeeks), TodayPlan(PlanKind.WORKOUT, weekNumber = 1), today))
        assertEquals(ReminderPlan.Off, ReminderPlan.from(enrollment(weeks = twoWeeks), TodayPlan(PlanKind.FINISHED, programComplete = true), today))
        assertEquals(ReminderPlan.Off, ReminderPlan.from(enrollment(weeks = twoWeeks), TodayPlan(PlanKind.EMPTY), today))
    }

    @Test
    fun aWeekThatRestsEveryDayDoesNotSilenceTheReminder() {
        val all = listOf(ProgramWeek(restDays = (0..6).toList()))
        assertEquals(ReminderPlan.Program(emptySet()), ReminderPlan.from(enrollment(weeks = all), TodayPlan(PlanKind.WORKOUT, weekNumber = 1), today))
    }

    @Test
    fun aRestDayPlanIsNotMarkedDone() {
        val rest = TodayPlan(PlanKind.REST, weekNumber = 1, dayComplete = false)
        assertTrue((ReminderPlan.from(enrollment(weeks = twoWeeks), rest, today) as ReminderPlan.Program).doneOn == null)
    }
}
