package com.example.physiolens.program

import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.therapist.FakeContentStore
import com.example.physiolens.therapist.ProgramMapper
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory `users/{uid}/enrollments`, behaving like Firestore with the rules of T076. */
class FakeEnrollmentStore : EnrollmentStore {
    val docs = linkedMapOf<String, MutableMap<String, Any?>>() // "uid/id" -> data
    val ops = mutableListOf<String>()
    var failNext: Exception? = null
    private var ids = 0

    private fun maybeFail() { failNext?.let { failNext = null; throw it } }

    override fun newId(uid: String) = "en${++ids}"
    override suspend fun list(uid: String): List<Pair<String, Map<String, Any?>>> {
        maybeFail()
        return docs.filterKeys { it.startsWith("$uid/") }.map { (k, v) -> k.substringAfter('/') to v.toMap() }
    }
    override suspend fun create(uid: String, id: String, data: Map<String, Any?>) {
        maybeFail()
        check(!docs.containsKey("$uid/$id")) { "exists" }
        ops += "create $id"
        docs["$uid/$id"] = data.toMutableMap()
    }
    override suspend fun updateStatus(uid: String, id: String, status: String, updatedAt: Long) {
        maybeFail()
        ops += "status $id $status"
        docs["$uid/$id"]!!.also { it["status"] = status; it["updatedAt"] = updatedAt }
    }
}

/** T071, T074: enrolling, switching, pausing and restarting, with the schedule snapshot (research R5). */
class EnrollmentRepositoryTest {

    private val uid = "u1"
    private val store = FakeEnrollmentStore()
    private val content = FakeContentStore()
    private var now = 5_000L
    private var today = LocalDate.of(2026, 12, 8)
    private val repo = EnrollmentRepository(store, content, { now }, { today })

    private val week = ProgramWeek(
        days = listOf(ProgramDay(listOf(ProgramItem("e1", 2, sets = 3, reps = 10), ProgramItem("e2", 1, sets = 2, reps = 8, holdSeconds = 5)))),
        restDays = listOf(6)
    )

    private fun program(id: String = "p1", extra: Program.() -> Program = { this }) = Program(
        id = id, authorUid = "t1", authorUsername = "physio_amy", title = "Knee basics", targetAudience = "After knee surgery",
        bodyArea = "KNEE", durationWeeks = 2, weeks = listOf(week, week), progressionNote = "Add a set in week 2",
        visibility = Visibility.PUBLIC, status = PublishStatus.PUBLISHED, version = 3
    ).extra()

    private fun seed(p: Program) {
        content.docs["programs/${p.id}"] = ProgramMapper.toMap(p, forCreate = true).toMutableMap().also { it["hidden"] = p.hidden }
    }
    private val titles = mapOf("e1" to "Knee bend", "e2" to "Hip bridge")

    private suspend fun enroll(p: Program = program()): Enrollment {
        seed(p)
        return (repo.enroll(uid, p, titles) as EnrollmentResult.Ok).value
    }

    // ── Snapshot ─────────────────────────────────────────────────────────────

    @Test
    fun enrollingSnapshotsTheScheduleVersionAndTitles() = runTest {
        val e = enroll()
        assertEquals("p1", e.programId)
        assertEquals(3, e.programVersion)
        assertEquals("Knee basics", e.programTitle)
        assertEquals(listOf(week, week), e.weeks)
        assertEquals(titles, e.exerciseTitles)
        assertEquals(LocalDate.of(2026, 12, 8), e.startDate)
        assertEquals(EnrollmentStatus.ACTIVE, e.status)
        assertEquals(EnrollmentSource.SELF, e.source)
        val stored = store.docs["u1/${e.id}"]!!
        assertEquals("2026-12-08", stored["startDate"])
        assertEquals("self", stored["source"])
        assertEquals("active", stored["status"])
    }

    @Test
    fun aChangeToTheProgramLaterDoesNotChangeTheEnrollment() = runTest {
        val e = enroll()
        seed(program { copy(version = 4, weeks = listOf(week.copy(days = listOf(ProgramDay(listOf(ProgramItem("e1", 2, sets = 5, reps = 10))))))) })
        val back = (repo.current(uid) as EnrollmentResult.Ok).value!!
        assertEquals(e.weeks, back.weeks)
        assertEquals(3, back.programVersion)
    }

    @Test
    fun theStoredDocumentHoldsOnlyTheFieldsTheRulesAllow() = runTest {
        val e = enroll()
        val allowed = setOf("programId", "programVersion", "programTitle", "source", "durationWeeks", "weeks",
            "exerciseTitles", "startDate", "status", "createdAt", "updatedAt")
        assertEquals(allowed, store.docs["u1/${e.id}"]!!.keys)
    }

    @Test
    fun anEnrollmentReadsBackExactly() = runTest {
        val e = enroll()
        assertEquals(e, (repo.current(uid) as EnrollmentResult.Ok).value)
    }

    // ── Which programs can be started ────────────────────────────────────────

    @Test
    fun onlyPublicPublishedVisiblePlayableProgramsCanBeStartedBySelf() = runTest {
        for (bad in listOf(
            program { copy(visibility = Visibility.PRIVATE) },
            program { copy(status = PublishStatus.DRAFT) },
            program { copy(hidden = true) },
            program { copy(weeks = emptyList()) }
        )) {
            seed(bad)
            assertEquals(EnrollmentResult.Unavailable, repo.enroll(uid, bad, titles))
        }
        assertTrue(store.docs.isEmpty())
    }

    @Test
    fun theProgramIsReadAgainBeforeEnrollingSoAHiddenOrChangedOneIsNotStarted() = runTest {
        val p = program()
        seed(p.copy(hidden = true)) // a function hid it after the list was loaded
        assertEquals(EnrollmentResult.Unavailable, repo.enroll(uid, p, titles))
        seed(p.copy(version = 9)) // newer than the one the screen showed: the new one is what gets stored
        val e = (repo.enroll(uid, p, titles) as EnrollmentResult.Ok).value
        assertEquals(9, e.programVersion)
    }

    @Test
    fun browseListsPublicPublishedProgramsWithExercisesSortedByTitle() = runTest {
        seed(program("b") { copy(title = "Shoulder start") })
        seed(program("a"))
        seed(program("c") { copy(status = PublishStatus.DRAFT) })
        seed(program("d") { copy(weeks = emptyList()) })
        seed(program("e") { copy(visibility = Visibility.PRIVATE) })
        val list = (repo.browse() as EnrollmentResult.Ok).value
        assertEquals(listOf("a", "b"), list.map { it.id })
    }

    // ── One program at a time ────────────────────────────────────────────────

    @Test
    fun startingAnotherProgramEndsTheCurrentOneAndKeepsItsHistory() = runTest {
        val first = enroll()
        now = 6_000
        val second = enroll(program("p2") { copy(title = "Hip basics") })
        val all = store.docs.values.map { it["status"] }
        assertEquals(2, all.size)
        assertEquals("ended", store.docs["u1/${first.id}"]!!["status"])
        assertEquals("active", store.docs["u1/${second.id}"]!!["status"])
        assertEquals(second.id, (repo.current(uid) as EnrollmentResult.Ok).value!!.id)
    }

    @Test
    fun theNewProgramIsCreatedBeforeTheOldOneIsEndedSoAFailureLeavesTheOldOneRunning() = runTest {
        val first = enroll()
        seed(program("p2"))
        store.failNext = IllegalStateException("offline")
        assertTrue(repo.enroll(uid, program("p2"), titles) is EnrollmentResult.Failed)
        assertEquals("active", store.docs["u1/${first.id}"]!!["status"])
        assertEquals(1, store.docs.size)
    }

    @Test
    fun ifEndingTheOldOneFailsTheNewestStillCountsAsCurrent() = runTest {
        enroll()
        now = 7_000
        seed(program("p2"))
        // create succeeds, then the status update of the old enrollment fails
        val failing = object : EnrollmentStore by store {
            override suspend fun updateStatus(uid: String, id: String, status: String, updatedAt: Long) = throw IllegalStateException("offline")
        }
        val r = EnrollmentRepository(failing, content, { now }, { today })
        val second = (r.enroll(uid, program("p2"), titles) as EnrollmentResult.Ok).value
        assertEquals(second.id, (repo.current(uid) as EnrollmentResult.Ok).value!!.id)
    }

    // ── Pause, resume, end, finish ───────────────────────────────────────────

    @Test
    fun pauseThenResumeKeepsTheScheduleAndTheStartDate() = runTest {
        val e = enroll()
        val paused = (repo.pause(uid, e) as EnrollmentResult.Ok).value
        assertEquals(EnrollmentStatus.PAUSED, paused.status)
        assertEquals(EnrollmentStatus.PAUSED, (repo.current(uid) as EnrollmentResult.Ok).value!!.status)
        val resumed = (repo.resume(uid, paused) as EnrollmentResult.Ok).value
        assertEquals(EnrollmentStatus.ACTIVE, resumed.status)
        assertEquals(e.startDate, resumed.startDate)
        assertEquals(e.weeks, resumed.weeks)
    }

    @Test
    fun onlyAnActiveProgramCanBePausedAndOnlyAPausedOneResumed() = runTest {
        val e = enroll()
        assertEquals(EnrollmentResult.Unavailable, repo.resume(uid, e))
        val paused = (repo.pause(uid, e) as EnrollmentResult.Ok).value
        assertEquals(EnrollmentResult.Unavailable, repo.pause(uid, paused))
    }

    @Test
    fun endingAProgramLeavesNoCurrentOneAndKeepsTheRecord() = runTest {
        val e = enroll()
        repo.end(uid, e)
        assertNull((repo.current(uid) as EnrollmentResult.Ok).value)
        assertEquals("ended", store.docs["u1/${e.id}"]!!["status"])
    }

    @Test
    fun finishingAProgramMarksItCompleted() = runTest {
        val e = enroll()
        repo.complete(uid, e)
        assertEquals("completed", store.docs["u1/${e.id}"]!!["status"])
        assertNull((repo.current(uid) as EnrollmentResult.Ok).value)
    }

    @Test
    fun anEndedOrCompletedProgramIsNotChangedAgain() = runTest {
        val e = enroll()
        repo.end(uid, e)
        val ended = e.copy(status = EnrollmentStatus.ENDED)
        assertEquals(EnrollmentResult.Unavailable, repo.complete(uid, ended))
        assertEquals(EnrollmentResult.Unavailable, repo.resume(uid, ended))
        assertEquals("ended", store.docs["u1/${e.id}"]!!["status"])
    }

    // ── Restart and new versions ─────────────────────────────────────────────

    @Test
    fun restartingStartsTheSameScheduleAgainFromTodayAndEndsTheOldRun() = runTest {
        val e = enroll()
        today = LocalDate.of(2027, 1, 20)
        now = 9_000
        val again = (repo.restart(uid, e) as EnrollmentResult.Ok).value
        assertEquals(LocalDate.of(2027, 1, 20), again.startDate)
        assertEquals(e.weeks, again.weeks)
        assertEquals(e.programVersion, again.programVersion)
        assertEquals("ended", store.docs["u1/${e.id}"]!!["status"])
        assertEquals(again.id, (repo.current(uid) as EnrollmentResult.Ok).value!!.id)
    }

    @Test
    fun aNewerVersionIsOfferedOnlyWhenItIsPublishedVisibleAndNewer() = runTest {
        val e = enroll() // version 3
        assertNull(repo.newerVersion(e)) // same version
        seed(program { copy(version = 4) })
        assertEquals(4, repo.newerVersion(e)!!.version)
        seed(program { copy(version = 5, status = PublishStatus.DRAFT) })
        assertNull(repo.newerVersion(e))
        seed(program { copy(version = 5, hidden = true) })
        assertNull(repo.newerVersion(e))
        content.docs.remove("programs/p1") // deleted by its author
        assertNull(repo.newerVersion(e))
    }

    @Test
    fun aVersionLookupThatFailsOffersNothingInsteadOfBreakingToday() = runTest {
        val e = enroll()
        content.failNext = IllegalStateException("offline")
        assertNull(repo.newerVersion(e))
    }

    @Test
    fun movingToTheNewVersionKeepsTheStartDateSoTheDayAfterThePlaceReachedStaysTheNextOne() = runTest {
        val e = enroll()
        today = LocalDate.of(2026, 12, 12)
        val biggerDay = ProgramDay(listOf(ProgramItem("e1", 2, sets = 4, reps = 10)))
        val newer = program { copy(version = 4, weeks = listOf(week.copy(days = listOf(biggerDay)))) }
        seed(newer)
        now = 8_000
        val moved = (repo.moveTo(uid, e, newer, titles) as EnrollmentResult.Ok).value
        assertEquals(4, moved.programVersion)
        assertEquals(e.startDate, moved.startDate)
        assertEquals(newer.weeks, moved.weeks)
        assertEquals("ended", store.docs["u1/${e.id}"]!!["status"])
        assertFalse(moved.id == e.id)
    }

    // ── Failures ─────────────────────────────────────────────────────────────

    @Test
    fun aFailedReadIsReportedNotShownAsNoProgram() = runTest {
        store.failNext = IllegalStateException("offline")
        assertTrue(repo.current(uid) is EnrollmentResult.Failed)
        assertTrue(repo.current(uid) is EnrollmentResult.Ok)
    }

    @Test
    fun aFailedBrowseIsReported() = runTest {
        content.failNext = IllegalStateException("offline")
        assertTrue(repo.browse() is EnrollmentResult.Failed)
    }

    @Test
    fun exerciseTitlesCoverOnlyTheProgramsExercisesAndAreKeptShort() = runTest {
        val p = program()
        seed(p)
        val known = (1..300).associate { "id$it" to "T".repeat(200) } + ("e1" to "K".repeat(200)) + ("e2" to "Hip bridge")
        val e = (repo.enroll(uid, p, known) as EnrollmentResult.Ok).value
        assertEquals(setOf("e1", "e2"), e.exerciseTitles.keys)
        assertTrue(e.exerciseTitles.values.all { it.length <= 80 })
    }

    @Test
    fun theMapperIgnoresUnknownFieldsAndSkipsUnreadableDocuments() {
        val good = EnrollmentMapper.toMap(
            Enrollment("x", "p1", 1, "T", EnrollmentSource.SELF, null, null, 1, listOf(week), emptyMap(),
                LocalDate.of(2026, 12, 8), EnrollmentStatus.ACTIVE, 1, 1)
        ) + ("somethingNew" to "ignored")
        assertEquals("p1", EnrollmentMapper.fromMap("x", good)!!.programId)
        assertNull(EnrollmentMapper.fromMap("x", good + ("status" to "weird")))
        assertNull(EnrollmentMapper.fromMap("x", good + ("startDate" to "yesterday")))
        assertNull(EnrollmentMapper.fromMap("x", good - "programId"))
    }

    @Test
    fun aTherapistEnrollmentReadsBackWithItsAssignerAndNote() {
        val m = mapOf<String, Any?>(
            "programId" to "p9", "programVersion" to 2L, "programTitle" to "Assigned", "source" to "therapist",
            "assignedBy" to "t1", "therapistNote" to "Go gently", "durationWeeks" to 4L, "startDate" to "2026-12-01",
            "status" to "active", "weeks" to ProgramMapperAccess.weeks(week), "createdAt" to 1L, "updatedAt" to 2L
        )
        val e = EnrollmentMapper.fromMap("z", m)!!
        assertEquals(EnrollmentSource.THERAPIST, e.source)
        assertEquals("t1", e.assignedBy)
        assertEquals("Go gently", e.therapistNote)
    }
}

private object ProgramMapperAccess {
    fun weeks(w: ProgramWeek) = com.example.physiolens.therapist.ProgramMapper.weeksToMaps(listOf(w))
}
