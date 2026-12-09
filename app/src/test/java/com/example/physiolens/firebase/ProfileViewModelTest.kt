package com.example.physiolens.firebase

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.exercise.LikedExercisesRepository
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.firebase.viewmodel.ProfileViewModel
import com.example.physiolens.program.Program
import com.example.physiolens.progress.ConsistencyRecord
import com.example.physiolens.progress.ConsistencyRepository
import com.example.physiolens.progress.PainLogRecord
import com.example.physiolens.progress.PainLogRepository
import com.example.physiolens.progress.RewardsRecord
import com.example.physiolens.progress.RewardsRepository
import com.example.physiolens.therapist.ContentResult
import com.example.physiolens.therapist.ExerciseRepository
import com.example.physiolens.therapist.LinkRepository
import com.example.physiolens.therapist.LinkResult
import com.example.physiolens.therapist.LinkStatus
import com.example.physiolens.therapist.ProgramRepository
import com.example.physiolens.therapist.SharedCategories
import com.example.physiolens.therapist.TherapistLink
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The profile keeps its activity numbers and lists, now from physiotherapy data only (FR-070):
 * a patient's sessions, streak and pain entries; a physiotherapist's exercises, programs and patients.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val sessions = mockk<ExerciseSessionRepository>()
    private val pain = mockk<PainLogRepository>()
    private val consistency = mockk<ConsistencyRepository>()
    private val exercises = mockk<ExerciseRepository>()
    private val programs = mockk<ProgramRepository>()
    private val links = mockk<LinkRepository>()
    private val rewards = mockk<RewardsRepository>()
    private val liked = mockk<LikedExercisesRepository>()
    private val claims = mockk<com.example.physiolens.therapist.TherapistClaims>()
    private val catalog = mockk<com.example.physiolens.exercise.ExerciseCatalog>()

    @Before fun stubs() {
        every { rewards.record(any()) } returns MutableStateFlow(null)
        coEvery { consistency.refresh() } returns Unit
        coEvery { liked.idsFor(any()) } returns emptyList()
        coEvery { claims.isVerifiedTherapist(any()) } returns false
        coEvery { catalog.demoUrl(any()) } returns null
    }

    private fun vm() = ProfileViewModel(sessions, pain, consistency, exercises, programs, links, rewards, liked, claims, catalog)

    private fun session(id: String, at: Long) = ExerciseSessionRecord(
        sessionId = id, ownerUid = "u1", exerciseId = "e1", exerciseVersion = 1, startedAt = at,
        tzOffsetMinutes = 0, durationMs = 60_000, mode = SessionMode.LIVE, repsTotal = 10, repsGood = 8, formScore = 0.8
    )

    private fun exercise(id: String, visibility: Visibility, status: PublishStatus) =
        Exercise(id = id, authorUid = "t1", title = "Exercise $id", visibility = visibility, status = status)

    private fun link(id: String, status: LinkStatus) = TherapistLink(
        id = id, therapistUid = "t1", patientUid = "p-$id", status = status, shared = SharedCategories(),
        alertsOptIn = false, therapistUsername = "thera", patientUsername = "pat$id", createdAt = 1L
    )

    @Test
    fun patient_getsSessionCountNewestFirstStreakAndPain() = runTest(dispatcher) {
        every { sessions.sessions("u1") } returns MutableStateFlow(listOf(session("a", 100), session("b", 300), session("c", 200)))
        every { pain.logs("u1") } returns MutableStateFlow(
            listOf(PainLogRecord("p1", "u1", 3, "sore", null, 10), PainLogRecord("p2", "u1", 5, null, null, 20))
        )
        every { consistency.record("u1") } returns MutableStateFlow(ConsistencyRecord(4, 9, 5, 3, emptyList()))

        val vm = vm()
        vm.bind("u1", UserRole.PATIENT)
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.loading)
        assertEquals(3, s.sessionCount)
        assertEquals(listOf("b", "c", "a"), s.recentSessions.map { it.sessionId })
        assertEquals(listOf("p2", "p1"), s.recentPain.map { it.painId })
        assertEquals(4, s.streak)
        assertEquals(3, s.weekCompleted)
        assertEquals(5, s.weekPlanned)
    }

    @Test
    fun patient_onlyShowsTheLatestTen() = runTest(dispatcher) {
        every { sessions.sessions("u1") } returns MutableStateFlow((1..25).map { session("s$it", it.toLong()) })
        every { pain.logs("u1") } returns MutableStateFlow(emptyList())
        every { consistency.record("u1") } returns MutableStateFlow(null)

        val vm = vm()
        vm.bind("u1", UserRole.PATIENT)
        advanceUntilIdle()

        assertEquals(25, vm.state.value.sessionCount)
        assertEquals(10, vm.state.value.recentSessions.size)
        assertEquals("s25", vm.state.value.recentSessions.first().sessionId)
        assertEquals(0, vm.state.value.streak)
    }

    @Test
    fun therapist_getsExercisesProgramsAndActivePatientsOnly() = runTest(dispatcher) {
        coEvery { exercises.myExercises("t1") } returns ContentResult.Ok(
            listOf(
                exercise("pub", Visibility.PUBLIC, PublishStatus.PUBLISHED),
                exercise("draft", Visibility.PUBLIC, PublishStatus.DRAFT),
                exercise("priv", Visibility.PRIVATE, PublishStatus.PUBLISHED)
            )
        )
        coEvery { programs.myPrograms("t1") } returns ContentResult.Ok(listOf(mockk<Program>(), mockk<Program>()))
        coEvery { links.therapistLinks("t1") } returns LinkResult.Ok(
            listOf(link("1", LinkStatus.ACTIVE), link("2", LinkStatus.ENDED))
        )

        val vm = vm()
        vm.bind("t1", UserRole.THERAPIST)
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.loading)
        assertFalse(s.loadFailed)
        assertEquals(3, s.exercises.size)
        assertEquals(listOf("pub"), s.publicExercises.map { it.id })
        assertFalse(s.verified)
        assertEquals(2, s.programCount)
        assertEquals(listOf("1"), s.patients.map { it.id })
    }

    @Test
    fun therapist_aFailedReadKeepsTheRestAndFlagsIt() = runTest(dispatcher) {
        coEvery { exercises.myExercises("t1") } returns ContentResult.Ok(listOf(exercise("pub", Visibility.PUBLIC, PublishStatus.PUBLISHED)))
        coEvery { programs.myPrograms("t1") } returns ContentResult.Failed("offline")
        coEvery { links.therapistLinks("t1") } returns LinkResult.Ok(emptyList())

        val vm = vm()
        vm.bind("t1", UserRole.THERAPIST)
        advanceUntilIdle()

        assertTrue(vm.state.value.loadFailed)
        assertEquals(1, vm.state.value.exercises.size)
        assertEquals(0, vm.state.value.programCount)
    }

    @Test
    fun therapist_refreshKeepsPreviousDataWhenTheReadFails() = runTest(dispatcher) {
        coEvery { exercises.myExercises("t1") } returnsMany listOf(
            ContentResult.Ok(listOf(exercise("pub", Visibility.PUBLIC, PublishStatus.PUBLISHED))),
            ContentResult.Failed("offline")
        )
        coEvery { programs.myPrograms("t1") } returns ContentResult.Ok(emptyList())
        coEvery { links.therapistLinks("t1") } returns LinkResult.Ok(emptyList())

        val vm = vm()
        vm.bind("t1", UserRole.THERAPIST)
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()

        assertTrue(vm.state.value.loadFailed)
        assertEquals("the earlier list stays on screen", 1, vm.state.value.exercises.size)
    }

    @Test
    fun everyone_getsPointsBadgesAndTheWeekFromTheServerRecord() = runTest(dispatcher) {
        every { sessions.sessions("u1") } returns MutableStateFlow(emptyList())
        every { pain.logs("u1") } returns MutableStateFlow(emptyList())
        every { consistency.record("u1") } returns MutableStateFlow(null)
        every { rewards.record("u1") } returns MutableStateFlow(RewardsRecord(620, 8, 6, 0b0001011, listOf("FIRST_SESSION", "DEDICATED")))

        val vm = vm()
        vm.bind("u1", UserRole.PATIENT)
        advanceUntilIdle()

        val r = vm.state.value.rewards
        assertEquals(620, r.totalPoints)
        assertEquals(3, r.weekDays)
        assertEquals(listOf("FIRST_SESSION", "DEDICATED"), r.badges)
    }

    @Test
    fun likedExercises_areLoadedNewestFirst_andOnesThatCannotBeOpenedAreSkipped() = runTest(dispatcher) {
        every { sessions.sessions("u1") } returns MutableStateFlow(emptyList())
        every { pain.logs("u1") } returns MutableStateFlow(emptyList())
        every { consistency.record("u1") } returns MutableStateFlow(null)
        coEvery { liked.idsFor("u1") } returns listOf("b", "gone", "a", "hid")
        coEvery { exercises.get("a") } returns ContentResult.Ok(exercise("a", Visibility.PUBLIC, PublishStatus.PUBLISHED))
        coEvery { exercises.get("b") } returns ContentResult.Ok(exercise("b", Visibility.PUBLIC, PublishStatus.PUBLISHED))
        coEvery { exercises.get("gone") } returns ContentResult.NotFound
        coEvery { exercises.get("hid") } returns ContentResult.Ok(exercise("hid", Visibility.PUBLIC, PublishStatus.PUBLISHED).copy(hidden = true))

        val vm = vm()
        vm.bind("u1", UserRole.PATIENT)
        advanceUntilIdle()

        assertEquals(listOf("b", "a"), vm.state.value.likedExercises.map { it.id })
    }

    @Test
    fun likedExercises_aFailedQueryLeavesTheListEmptyWithoutCrashing() = runTest(dispatcher) {
        every { sessions.sessions("u1") } returns MutableStateFlow(emptyList())
        every { pain.logs("u1") } returns MutableStateFlow(emptyList())
        every { consistency.record("u1") } returns MutableStateFlow(null)
        coEvery { liked.idsFor("u1") } throws IllegalStateException("offline")

        val vm = vm()
        vm.bind("u1", UserRole.PATIENT)
        advanceUntilIdle()

        assertTrue(vm.state.value.likedExercises.isEmpty())
    }

    @Test
    fun therapist_verifiedAccountIsFlagged_andPublishedExercisesGetPreviewAddresses() = runTest(dispatcher) {
        val withVideo = exercise("pub", Visibility.PUBLIC, PublishStatus.PUBLISHED).copy(demoVideoPath = "exerciseMedia/t1/pub/demo.mp4")
        val noVideo = exercise("novid", Visibility.PUBLIC, PublishStatus.PUBLISHED)
        val draft = exercise("draft", Visibility.PUBLIC, PublishStatus.DRAFT).copy(demoVideoPath = "exerciseMedia/t1/draft/demo.mp4")
        coEvery { exercises.myExercises("t1") } returns ContentResult.Ok(listOf(withVideo, noVideo, draft))
        coEvery { programs.myPrograms("t1") } returns ContentResult.Ok(emptyList())
        coEvery { links.therapistLinks("t1") } returns LinkResult.Ok(emptyList())
        coEvery { claims.isVerifiedTherapist(any()) } returns true
        coEvery { catalog.demoUrl(withVideo) } returns "https://video/pub.mp4"

        val vm = vm()
        vm.bind("t1", UserRole.THERAPIST)
        advanceUntilIdle()

        assertTrue(vm.state.value.verified)
        assertEquals(mapOf("pub" to "https://video/pub.mp4"), vm.state.value.mediaUrls)
    }

    @Test
    fun therapist_deleteRemovesTheExerciseAndReloads_aFailureShowsAMessage() = runTest(dispatcher) {
        val first = exercise("a", Visibility.PUBLIC, PublishStatus.PUBLISHED)
        coEvery { exercises.myExercises("t1") } returnsMany listOf(
            ContentResult.Ok(listOf(first)), ContentResult.Ok(emptyList()), ContentResult.Ok(emptyList())
        )
        coEvery { programs.myPrograms("t1") } returns ContentResult.Ok(emptyList())
        coEvery { links.therapistLinks("t1") } returns LinkResult.Ok(emptyList())
        coEvery { exercises.delete("a", "t1") } returns ContentResult.Ok(Unit)
        coEvery { exercises.delete("b", "t1") } returns ContentResult.NotFound

        val vm = vm()
        vm.bind("t1", UserRole.THERAPIST)
        advanceUntilIdle()
        vm.deleteExercise("a")
        advanceUntilIdle()
        assertTrue(vm.state.value.exercises.isEmpty())
        org.junit.Assert.assertNull(vm.state.value.message)

        vm.deleteExercise("b")
        advanceUntilIdle()
        org.junit.Assert.assertNotNull(vm.state.value.message)
        vm.dismissMessage()
        org.junit.Assert.assertNull(vm.state.value.message)
    }
}

