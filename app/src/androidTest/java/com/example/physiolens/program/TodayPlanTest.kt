package com.example.physiolens.program

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseCatalog
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.ReferenceParseResult
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.therapist.ContentStore
import com.example.physiolens.therapist.ProgramMapper
import com.example.physiolens.ui.theme.PhysioLensTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/**
 * T069: a first-time user chooses a program and then sees today's plan; finishing an exercise updates
 * the plan (FR-031, FR-032, FR-034, FR-035; SC-006). The real view model and repository run against
 * in-memory stores; the screen under test is the same one the Home tab shows.
 */
@RunWith(AndroidJUnit4::class)
class TodayPlanTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val uid = "u1"
    private val monday = LocalDate.of(2026, 12, 7)
    private var today = monday

    private class MemoryEnrollments : EnrollmentStore {
        val docs = linkedMapOf<String, MutableMap<String, Any?>>()
        private var n = 0
        override fun newId(uid: String) = "en${++n}"
        override suspend fun list(uid: String) = docs.filterKeys { it.startsWith("$uid/") }.map { (k, v) -> k.substringAfter('/') to v.toMap() }
        override suspend fun create(uid: String, id: String, data: Map<String, Any?>) { docs["$uid/$id"] = data.toMutableMap() }
        override suspend fun updateStatus(uid: String, id: String, status: String, updatedAt: Long) {
            docs["$uid/$id"]!!.also { it["status"] = status; it["updatedAt"] = updatedAt }
        }
    }

    private class MemoryContent : ContentStore {
        val docs = mutableMapOf<String, MutableMap<String, Any?>>()
        override fun newId(collection: String) = "x"
        override suspend fun get(collection: String, id: String) = docs["$collection/$id"]?.toMap()
        override suspend fun create(collection: String, id: String, data: Map<String, Any?>) { docs["$collection/$id"] = data.toMutableMap() }
        override suspend fun merge(collection: String, id: String, data: Map<String, Any?>) { docs.getOrPut("$collection/$id") { mutableMapOf() }.putAll(data) }
        override suspend fun delete(collection: String, id: String) { docs.remove("$collection/$id") }
        override suspend fun byAuthor(collection: String, authorUid: String) = emptyList<Pair<String, Map<String, Any?>>>()
        override suspend fun publicPublished(collection: String, limit: Long) = docs
            .filterKeys { it.startsWith("$collection/") }
            .filterValues { it["visibility"] == "public" && it["status"] == "published" && it["hidden"] == false }
            .map { (k, v) -> k.substringAfter('/') to v.toMap() }
    }

    private val enrollments = MemoryEnrollments()
    private val content = MemoryContent()
    private val sessions = MutableStateFlow<List<ExerciseSessionRecord>>(emptyList())
    private val started = mutableStateListOf<String>()
    private lateinit var vm: EnrollmentViewModel

    private val day1 = ProgramDay(listOf(ProgramItem("e1", 1, sets = 3, reps = 10), ProgramItem("e2", 1, sets = 2, reps = 8, holdSeconds = 5)))
    private val day2 = ProgramDay(listOf(ProgramItem("e3", 1, sets = 1, reps = 12)))
    private val week = ProgramWeek(days = listOf(day1, day2), restDays = listOf(6))

    private fun program(id: String = "p1", extra: Program.() -> Program = { this }) = Program(
        id = id, authorUid = "t1", authorUsername = "physio_amy", title = "Knee basics",
        targetAudience = "Adults after knee surgery who are cleared to exercise", bodyArea = "KNEE", durationWeeks = 2,
        weeks = listOf(week, week), progressionNote = "Add a set in week 2", visibility = Visibility.PUBLIC,
        status = PublishStatus.PUBLISHED, version = 1
    ).extra()

    private fun seed(p: Program) {
        content.docs["programs/${p.id}"] = ProgramMapper.toMap(p, forCreate = true).toMutableMap().also { it["hidden"] = p.hidden }
    }

    @Before
    fun setUp() {
        val catalog = object : ExerciseCatalog {
            override suspend fun exercises() = listOf(
                Exercise(id = "e1", authorUid = "t1", title = "Knee bend"),
                Exercise(id = "e2", authorUid = "t1", title = "Hip bridge"),
                Exercise(id = "e3", authorUid = "t1", title = "Heel raise")
            )
            override suspend fun reference(exercise: Exercise): ReferenceParseResult? = null
        }
        val history = mockk<ExerciseSessionRepository>()
        every { history.sessions(uid) } returns sessions
        vm = EnrollmentViewModel(EnrollmentRepository(enrollments, content, { 1_000L }, { today }), catalog, history) { today }
    }

    @After
    fun tearDown() = unmockkAll()

    private fun show(fontScale: Float? = null) {
        composeRule.setContent {
            val body: @androidx.compose.runtime.Composable () -> Unit = {
                PhysioLensTheme {
                    val state by vm.state.collectAsState()
                    LaunchedEffect(Unit) { vm.bind(uid) }
                    ProgramHomeScreen(
                        state = state,
                        onOpen = vm::select,
                        onCloseDetail = vm::closeDetail,
                        onStartProgram = vm::startProgram,
                        onCloseBrowse = vm::closeBrowse,
                        onRetryPrograms = vm::openBrowse,
                        onRetryLoad = vm::load,
                        actions = TodayPlanActions(
                            onStartExercise = { started += it.item.exerciseId },
                            onPause = vm::pause, onResume = vm::resume, onRestart = vm::restart, onStop = vm::stop,
                            onChooseAnother = vm::openBrowse, onShowUpdate = vm::showUpdateNotice, onClearMessage = vm::clearMessage
                        ),
                        onAcceptUpdate = vm::acceptUpdate,
                        onLaterUpdate = vm::dismissUpdateNotice
                    )
                }
            }
            if (fontScale != null) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), content = body)
            } else {
                body()
            }
        }
    }

    private fun did(date: LocalDate, exerciseId: String, reps: Int) = ExerciseSessionRecord.create(
        ownerUid = uid, exerciseId = exerciseId, exerciseVersion = 1,
        startedAt = date.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), durationMs = 60_000, mode = SessionMode.TIMER,
        repsTotal = reps, repsGood = 0, formScore = 0.0, romDegrees = null, painEvents = emptyList(), tzOffsetMinutes = 0
    )

    private fun chooseAndStart() {
        composeRule.onNodeWithTag("program_p1").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("startProgram").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("todayPlan").fetchSemanticsNodes().isNotEmpty() }
    }

    // ── First time ───────────────────────────────────────────────────────────

    @Test
    fun aFirstTimeUserIsOfferedProgramsThenSeesTodaysPlanAfterChoosingOne() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Choose a program").assertIsDisplayed()
        composeRule.onNodeWithText("Adults after knee surgery who are cleared to exercise").assertIsDisplayed()
        composeRule.onNodeWithText("Knee · 2 weeks · 3 exercises").assertIsDisplayed()
        composeRule.onAllNodesWithTag("todayPlan").assertCountEquals(0)

        composeRule.onNodeWithTag("program_p1").performClick()
        composeRule.onNodeWithTag("programDetail").assertIsDisplayed()
        composeRule.onNodeWithTag("programDisclaimer").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("startProgram").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()

        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("todayPlan").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("planProgramTitle").assertTextContains("Knee basics")
        composeRule.onNodeWithTag("planPosition").assertTextContains("Week 1 of 2 · Day 1")
        composeRule.onNodeWithText("Knee bend").assertIsDisplayed()
        composeRule.onNodeWithText("3 sets × 10 reps").assertIsDisplayed()
        composeRule.onNodeWithText("2 sets × 8 reps, hold 5 s").assertIsDisplayed()
        composeRule.onNodeWithTag("itemStatus_e1").assertTextContains("Not started: 30 reps to do")
        composeRule.onAllNodesWithTag("programBrowse").assertCountEquals(0)
    }

    @Test
    fun theStartButtonOpensTheExerciseFromThePlan() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        composeRule.onNodeWithTag("startExercise_e1").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("e1"), started.toList())
    }

    // ── Progress ─────────────────────────────────────────────────────────────

    @Test
    fun finishingAnExerciseTicksItAndUpdatesTheDaysProgress() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()

        sessions.value = listOf(did(today, "e1", 30))
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("itemDone_e1").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("itemStatus_e1").assertTextContains("Done: 30 of 30 reps")
        composeRule.onNodeWithTag("itemStatus_e2").performScrollTo().assertTextContains("Not started", substring = true)
        composeRule.onAllNodesWithTag("itemDone_e2").assertCountEquals(0)
        composeRule.onAllNodesWithTag("dayComplete").assertCountEquals(0)

        sessions.value = sessions.value + did(today, "e2", 10)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("itemStatus_e2").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("itemStatus_e2").performScrollTo().assertTextContains("10 of 16 reps done")
        composeRule.onNodeWithTag("startExercise_e2").assertTextContains("Continue")

        sessions.value = sessions.value + did(today, "e2", 6)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("dayComplete").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("dayComplete").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Today is done").assertIsDisplayed()
        composeRule.onNodeWithText("Next: week 1, day 2 on Tuesday 8 December", substring = true).assertIsDisplayed()
    }

    // ── Rest days, missed days, pause ────────────────────────────────────────

    @Test
    fun aRestDayShowsRestAndWhenTrainingResumes() {
        today = monday.plusDays(6) // Sunday: rest day of week 1
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        composeRule.onNodeWithTag("restDay").assertIsDisplayed()
        composeRule.onNodeWithText("Next: week 1, day 1 on Monday 14 December", substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag("startExercise_e1").assertCountEquals(0)
    }

    @Test
    fun comingBackAfterMissedDaysWelcomesWithoutBlame() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        today = monday.plusDays(9) // nothing was done for nine days
        vm.onResume()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("planWelcomeBack").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("planWelcomeBack").assertIsDisplayed()
        composeRule.onNodeWithText("Pick up where you left off", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("planPosition").assertTextContains("Day 1", substring = true)
        // No count of missed days, no warning words.
        composeRule.onAllNodesWithText("missed", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("behind", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("streak", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun pausingShowsAResumeCardAndResumingBringsThePlanBack() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        composeRule.onNodeWithTag("planPause").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programPaused").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodesWithTag("startExercise_e1").assertCountEquals(0)
        composeRule.onNodeWithTag("planResume").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("startExercise_e1").fetchSemanticsNodes().isNotEmpty() }
    }

    // ── Switching and stopping ───────────────────────────────────────────────

    @Test
    fun choosingADifferentProgramShowsTheListWithABackLinkToThePlan() {
        seed(program())
        seed(program("p2") { copy(title = "Hip basics", targetAudience = "After hip surgery") })
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        composeRule.onNodeWithTag("planChoose").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("program_p2").assertIsDisplayed()
        composeRule.onNodeWithTag("programBrowseClose").performClick()
        composeRule.onNodeWithTag("todayPlan").assertIsDisplayed()
    }

    @Test
    fun stoppingAskstoConfirmThenShowsTheListAgain() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        composeRule.onNodeWithTag("planStop").performScrollTo().performClick()
        composeRule.onNodeWithText("Stop this program?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithTag("todayPlan").assertIsDisplayed()
        composeRule.onNodeWithTag("planStop").performScrollTo().performClick()
        composeRule.onNodeWithTag("planStopConfirm").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(enrollments.docs.values.single()["status"] == "ended")
    }

    // ── Program changes (FR-034) ─────────────────────────────────────────────

    @Test
    fun aChangedTargetIsExplainedBeforeTheNextSessionAndCanBeAcceptedOrLeft() {
        seed(program())
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        chooseAndStart()
        val bigger = ProgramDay(listOf(ProgramItem("e1", 1, sets = 4, reps = 10), ProgramItem("e2", 1, sets = 2, reps = 8, holdSeconds = 5)))
        seed(program { copy(version = 2, changeNote = "More knee bends", weeks = listOf(week.copy(days = listOf(bigger, day2)), week)) })
        vm.load()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("changeNotice").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("From the author: More knee bends").assertIsDisplayed()
        composeRule.onNodeWithText("• Week 1, day 1: Knee bend 3 × 10 → 4 × 10").assertIsDisplayed()

        composeRule.onNodeWithTag("changeLater").performClick()
        composeRule.onAllNodesWithTag("changeNotice").assertCountEquals(0)
        composeRule.onNodeWithTag("planUpdateBanner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 sets × 10 reps").assertIsDisplayed() // the plan has not changed under them

        composeRule.onNodeWithTag("planUpdateOpen").performClick()
        composeRule.onNodeWithTag("changeAccept").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("4 sets × 10 reps").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodesWithTag("planUpdateBanner").assertCountEquals(0)
    }

    // ── Empty, error and large text ──────────────────────────────────────────

    @Test
    fun noPublishedProgramsShowsAnHonestEmptyState() {
        show()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programsEmpty").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("No programs yet").assertIsDisplayed()
    }

    @Test
    fun theStartButtonStaysReachableWithTheLargestSystemTextSize() {
        seed(program("p1") { copy(targetAudience = "A".repeat(150)) })
        show(fontScale = 2f)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("programBrowse").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("program_p1").performClick()
        composeRule.onNodeWithTag("startProgram").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("todayPlan").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("startExercise_e1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("planStop").performScrollTo().assertIsDisplayed()
    }
}
