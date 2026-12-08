package com.example.physiolens.program

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseCatalog
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.ReferenceParseResult
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.notification.ReminderPlan
import com.example.physiolens.notification.ReminderPlanSink
import com.example.physiolens.testing.MainDispatcherRule
import com.example.physiolens.therapist.FakeContentStore
import com.example.physiolens.therapist.ProgramMapper
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** T074: the Home program screens' logic (FR-031, FR-032, FR-034, FR-035; SC-006). */
class EnrollmentViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val uid = "u1"
    private val store = FakeEnrollmentStore()
    private val content = FakeContentStore()
    private var now = 1_000L
    private var today = LocalDate.of(2026, 12, 7) // a Monday
    private val sessions = MutableStateFlow<List<ExerciseSessionRecord>>(emptyList())
    private var catalogFails = false

    private val catalog = object : ExerciseCatalog {
        override suspend fun exercises(): List<Exercise> {
            if (catalogFails) throw IllegalStateException("offline")
            return listOf(
                Exercise(id = "e1", authorUid = "t1", title = "Knee bend"),
                Exercise(id = "e2", authorUid = "t1", title = "Hip bridge"),
                Exercise(id = "e3", authorUid = "t1", title = "Heel raise")
            )
        }
        override suspend fun reference(exercise: Exercise): ReferenceParseResult? = null
    }

    private val repo = EnrollmentRepository(store, content, { now }, { today })
    private lateinit var vm: EnrollmentViewModel

    private val day1 = ProgramDay(listOf(ProgramItem("e1", 1, sets = 3, reps = 10), ProgramItem("e2", 1, sets = 2, reps = 8, holdSeconds = 5)))
    private val day2 = ProgramDay(listOf(ProgramItem("e3", 1, sets = 1, reps = 12)))
    private val week = ProgramWeek(days = listOf(day1, day2), restDays = listOf(6))

    private fun program(id: String = "p1", extra: Program.() -> Program = { this }) = Program(
        id = id, authorUid = "t1", authorUsername = "physio_amy", title = "Knee basics", targetAudience = "After knee surgery",
        bodyArea = "KNEE", durationWeeks = 2, weeks = listOf(week, week), visibility = Visibility.PUBLIC,
        status = PublishStatus.PUBLISHED, version = 1
    ).extra()

    private fun seed(p: Program) {
        content.docs["programs/${p.id}"] = ProgramMapper.toMap(p, forCreate = true).toMutableMap().also { it["hidden"] = p.hidden }
    }

    @Before
    fun setUp() {
        val history = mockk<ExerciseSessionRepository>()
        every { history.sessions(uid) } returns sessions
        vm = EnrollmentViewModel(repo, catalog, history, ReminderPlanSink { reminderPlans += it }) { today }
    }

    private val reminderPlans = mutableListOf<ReminderPlan>()

    private fun did(date: LocalDate, exerciseId: String, reps: Int) = ExerciseSessionRecord.create(
        ownerUid = uid, exerciseId = exerciseId, exerciseVersion = 1,
        startedAt = date.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), durationMs = 60_000, mode = SessionMode.TIMER,
        repsTotal = reps, repsGood = 0, formScore = 0.0, romDegrees = null, painEvents = emptyList(), tzOffsetMinutes = 0
    )

    private fun start(p: Program = program()) {
        seed(p)
        vm.bind(uid)
        vm.startProgram(vm.state.value.programs.first { it.id == p.id })
    }

    // ── First time: choose a program ─────────────────────────────────────────

    @Test
    fun withNoProgramThePersonIsOfferedTheAvailableOnes() = runTest {
        seed(program())
        seed(program("p2") { copy(title = "Hip basics", status = PublishStatus.DRAFT) })
        vm.bind(uid)
        val s = vm.state.value
        assertFalse(s.loading)
        assertNull(s.enrollment)
        assertTrue(s.showBrowse)
        assertEquals(listOf("p1"), s.programs.map { it.id })
        assertEquals("Knee bend", s.titles["e1"])
    }

    @Test
    fun startingAProgramShowsTodaysPlanWithTargets() = runTest {
        start()
        val s = vm.state.value
        assertEquals(EnrollmentStatus.ACTIVE, s.enrollment!!.status)
        assertFalse(s.showBrowse)
        val plan = s.plan!!
        assertEquals(PlanKind.WORKOUT, plan.kind)
        assertEquals(listOf(30, 16), plan.items.map { it.targetReps })
        assertEquals("Knee bend", s.enrollment!!.titleOf("e1"))
    }

    @Test
    fun savingASessionUpdatesTheProgressAtOnce() = runTest {
        start()
        sessions.value = listOf(did(today, "e1", 30))
        val items = vm.state.value.plan!!.items
        assertTrue(items[0].complete)
        assertFalse(items[1].complete)
        assertFalse(vm.state.value.plan!!.dayComplete)
        sessions.value = sessions.value + did(today, "e2", 16)
        assertTrue(vm.state.value.plan!!.dayComplete)
        assertEquals(2, vm.state.value.plan!!.next!!.dayNumber)
    }

    @Test
    fun aNewDayShowsTheNextTrainingDayWhenTheScreenComesBack() = runTest {
        start()
        sessions.value = listOf(did(today, "e1", 30), did(today, "e2", 16))
        assertEquals(1, vm.state.value.plan!!.dayNumber)
        today = today.plusDays(1)
        vm.onResume()
        assertEquals(2, vm.state.value.plan!!.dayNumber)
        assertFalse(vm.state.value.plan!!.dayComplete)
    }

    @Test
    fun missedDaysResumeWithoutAnyPenalty() = runTest {
        start()
        today = today.plusDays(9) // a Wednesday, nothing was done in between
        vm.onResume()
        val plan = vm.state.value.plan!!
        assertEquals(1, plan.dayNumber)
        assertTrue(plan.returningAfterBreak)
    }

    // ── Pause, resume, restart, stop, switch ─────────────────────────────────

    @Test
    fun pausingHidesThePlanAndResumingBringsBackTheSameOne() = runTest {
        start()
        sessions.value = listOf(did(today, "e1", 30))
        vm.pause()
        assertEquals(EnrollmentStatus.PAUSED, vm.state.value.enrollment!!.status)
        assertNull(vm.state.value.plan)
        today = today.plusDays(21) // three weeks later, a Monday
        vm.resume()
        val plan = vm.state.value.plan!!
        assertEquals(1, plan.dayNumber)
        assertTrue(plan.returningAfterBreak)
    }

    @Test
    fun restartingBeginsTheScheduleAgainFromToday() = runTest {
        start()
        sessions.value = listOf(did(today, "e1", 30), did(today, "e2", 16))
        today = today.plusDays(1)
        vm.onResume()
        assertEquals(2, vm.state.value.plan!!.dayNumber)
        now = 2_000
        vm.restart()
        val s = vm.state.value
        assertEquals(1, s.plan!!.dayNumber)
        assertEquals(today, s.enrollment!!.startDate)
        assertEquals(listOf(0, 0), s.plan!!.items.map { it.repsDone })
        assertEquals(1, store.docs.values.count { it["status"] == "ended" })
    }

    @Test
    fun stoppingLeavesNoProgramAndShowsTheListAgain() = runTest {
        start()
        vm.stop()
        val s = vm.state.value
        assertNull(s.enrollment)
        assertNull(s.plan)
        assertTrue(s.showBrowse)
        assertEquals(listOf("p1"), s.programs.map { it.id })
        assertEquals("ended", store.docs.values.single()["status"])
    }

    @Test
    fun switchingProgramsEndsTheOldOneAfterTheNewOneStarts() = runTest {
        start()
        seed(program("p2") { copy(title = "Hip basics") })
        vm.openBrowse()
        assertTrue(vm.state.value.showBrowse)
        assertNotNull(vm.state.value.enrollment) // the current one stays until the new one starts
        vm.startProgram(vm.state.value.programs.first { it.id == "p2" })
        assertEquals("Hip basics", vm.state.value.enrollment!!.programTitle)
        assertEquals(1, store.docs.values.count { it["status"] == "ended" })
        assertEquals(1, store.docs.values.count { it["status"] == "active" })
    }

    @Test
    fun closingTheListReturnsToThePlan() = runTest {
        start()
        vm.openBrowse()
        vm.closeBrowse()
        assertFalse(vm.state.value.showBrowse)
        assertNotNull(vm.state.value.plan)
    }

    // ── Finishing ────────────────────────────────────────────────────────────

    @Test
    fun theProgramIsMarkedCompletedOnceItsLastDayIsDone() = runTest {
        val short = program { copy(durationWeeks = 1, weeks = listOf(ProgramWeek(days = listOf(day2)))) }
        start(short)
        sessions.value = listOf(did(today, "e3", 12))
        assertTrue(vm.state.value.plan!!.programComplete)
        assertEquals("active", store.docs.values.single()["status"]) // finishing day: still shown as today's plan
        today = today.plusDays(1)
        vm.onResume()
        assertEquals(PlanKind.FINISHED, vm.state.value.plan!!.kind)
        assertEquals("completed", store.docs.values.single()["status"])
        vm.onResume()
        assertEquals(1, store.ops.count { it.startsWith("status") && it.endsWith("completed") })
    }

    // ── Program changes (FR-034) ─────────────────────────────────────────────

    @Test
    fun aNewVersionWithDifferentTargetsIsExplainedBeforeTheSession() = runTest {
        start()
        val bigger = ProgramDay(listOf(ProgramItem("e1", 1, sets = 4, reps = 10), ProgramItem("e2", 1, sets = 2, reps = 8, holdSeconds = 5)))
        seed(program { copy(version = 2, changeNote = "More squats", weeks = listOf(week.copy(days = listOf(bigger, day2)), week)) })
        vm.load()
        val s = vm.state.value
        val up = s.update!!
        assertTrue(s.updateNoticeOpen)
        assertEquals(listOf("Week 1, day 1: Knee bend 3 × 10 → 4 × 10"), up.lines)
        assertEquals("More squats", up.changeNote)
        assertEquals(1, s.enrollment!!.programVersion) // today's plan is still the one they started
        assertEquals(listOf(30, 16), s.plan!!.items.map { it.targetReps })
    }

    @Test
    fun acceptingTheChangeMovesToTheNewTargetsAndKeepsThePlace() = runTest {
        start()
        sessions.value = listOf(did(today, "e1", 30), did(today, "e2", 16))
        today = today.plusDays(1)
        val bigger = ProgramDay(listOf(ProgramItem("e3", 1, sets = 2, reps = 12)))
        seed(program { copy(version = 2, weeks = listOf(week.copy(days = listOf(day1, bigger)), week)) })
        vm.load()
        assertNotNull(vm.state.value.update)
        vm.acceptUpdate()
        val s = vm.state.value
        assertNull(s.update)
        assertEquals(2, s.enrollment!!.programVersion)
        assertEquals(2, s.plan!!.dayNumber) // still on day 2, now with the new target
        assertEquals(24, s.plan!!.items.single().targetReps)
    }

    @Test
    fun choosingLaterKeepsTheBannerAndTheCurrentPlan() = runTest {
        start()
        seed(program { copy(version = 2, weeks = listOf(week.copy(days = listOf(day1.copy(items = day1.items.take(1)), day2)), week)) })
        vm.load()
        vm.dismissUpdateNotice()
        assertFalse(vm.state.value.updateNoticeOpen)
        assertNotNull(vm.state.value.update)
        assertEquals(1, vm.state.value.enrollment!!.programVersion)
    }

    @Test
    fun aNewVersionWithTheSameTargetsIsNotMentioned() = runTest {
        start()
        seed(program { copy(version = 2, title = "Knee basics (clearer wording)", targetAudience = "Updated text") })
        vm.load()
        assertNull(vm.state.value.update)
    }

    @Test
    fun aHiddenOrWithdrawnNewVersionIsNotOffered() = runTest {
        start()
        val bigger = ProgramDay(listOf(ProgramItem("e1", 1, sets = 9, reps = 10)))
        seed(program { copy(version = 2, hidden = true, weeks = listOf(week.copy(days = listOf(bigger)))) })
        vm.load()
        assertNull(vm.state.value.update)
    }

    // ── Failures ─────────────────────────────────────────────────────────────

    @Test
    fun aFailedLoadIsShownAsAnErrorNotAsNoProgramAndCanBeRetried() = runTest {
        seed(program())
        store.failNext = IllegalStateException("offline")
        vm.bind(uid)
        assertTrue(vm.state.value.loadFailed)
        assertFalse(vm.state.value.showBrowse)
        vm.load()
        assertFalse(vm.state.value.loadFailed)
        assertTrue(vm.state.value.showBrowse)
    }

    @Test
    fun aFailedStartKeepsThePersonOnTheListWithAMessage() = runTest {
        seed(program())
        vm.bind(uid)
        store.failNext = IllegalStateException("offline")
        vm.startProgram(vm.state.value.programs.single())
        val s = vm.state.value
        assertNull(s.enrollment)
        assertTrue(s.showBrowse)
        assertNotNull(s.message)
        assertFalse(s.busy)
        vm.clearMessage()
        assertNull(vm.state.value.message)
    }

    @Test
    fun aProgramThatWasHiddenMeanwhileIsRefusedAndTheListIsRefreshed() = runTest {
        seed(program())
        vm.bind(uid)
        val shown = vm.state.value.programs.single()
        seed(shown.copy(hidden = true))
        vm.startProgram(shown)
        val s = vm.state.value
        assertNull(s.enrollment)
        assertTrue(s.programs.isEmpty())
        assertEquals("That program is no longer available. Please pick another.", s.message)
    }

    @Test
    fun theListStillOpensWhenExerciseNamesCannotBeLoaded() = runTest {
        catalogFails = true
        seed(program())
        vm.bind(uid)
        assertEquals(listOf("p1"), vm.state.value.programs.map { it.id })
        assertTrue(vm.state.value.titles.isEmpty())
    }

    @Test
    fun aFailedBrowseIsShownSoItCanBeRetried() = runTest {
        content.failNext = IllegalStateException("offline")
        vm.bind(uid)
        assertTrue(vm.state.value.programsFailed)
        vm.openBrowse()
        assertFalse(vm.state.value.programsFailed)
    }

    @Test
    fun sessionsOfOtherDaysOrExercisesDoNotMarkTodaysItemsDone() = runTest {
        start()
        sessions.value = listOf(did(today.minusDays(1), "e1", 30), did(today, "e3", 99))
        assertEquals(listOf(0, 0), vm.state.value.plan!!.items.map { it.repsDone })
    }

    @Test
    fun startingTheProgramThePersonAlreadyFollowsJustShowsThePlan() = runTest {
        seed(program())
        vm.bind(uid)
        val p = vm.state.value.programs.single()
        vm.startProgram(p)
        vm.openBrowse()
        vm.startProgram(p)
        assertEquals(1, store.docs.size)
        assertFalse(vm.state.value.showBrowse)
        assertNotNull(vm.state.value.plan)
    }

    @Test
    fun theReminderFollowsTheProgramAndSkipsADayThatIsDone() = runTest {
        seed(program())
        vm.bind(uid)
        // No program yet: the person's own every-day reminder.
        assertEquals(ReminderPlan.Daily, reminderPlans.last())
        vm.startProgram(vm.state.value.programs.single())
        // Monday, week 1 rests on Sunday (6); nothing done yet.
        assertEquals(ReminderPlan.Program(setOf(6)), reminderPlans.last())
        // Finishing day 1 (3x10 of e1 and 2x8 of e2) marks today done.
        sessions.value = listOf(did(today, "e1", 30), did(today, "e2", 16))
        assertEquals(ReminderPlan.Program(setOf(6), today), reminderPlans.last())
    }
}
