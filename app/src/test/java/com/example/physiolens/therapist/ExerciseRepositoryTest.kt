package com.example.physiolens.therapist

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseChangeNotice
import com.example.physiolens.exercise.ExerciseSessionViewModel
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T063 (publish, unpublish, delete with the verified-claim check and version bump; FR-091,
 * FR-092, FR-095) and T066 (change notes; sessions keep their started version).
 */
class ExerciseRepositoryTest {

    private val store = FakeContentStore()
    private val media = FakeMediaUploader()
    private val claims = FakeClaims(therapist = true)
    private var now = 1_000L
    private val repo = ExerciseRepository(store, media, claims) { now }

    private fun draft(id: String = "e1", extra: Exercise.() -> Exercise = { this }) = Exercise(
        id = id, authorUid = "t1", authorUsername = "physio_amy", title = "Sit to stand", bodyArea = "KNEE",
        goal = "strength", difficulty = 1, purpose = "Leg strength", instructions = listOf("Sit", "Stand"),
        precautions = listOf("Stop if sharp pain"), demoVideoPath = "exerciseMedia/t1/$id/demo.mp4"
    ).extra()

    private fun doc(id: String = "e1") = store.docs["exercises/$id"]!!

    private suspend fun publishedE1() {
        repo.save(draft())
        repo.publish("e1", "t1")
    }

    // ---- create ----

    @Test
    fun newExerciseIsADraftAtVersion1WithServerFieldsAtDefaults() = runTest {
        val r = repo.save(draft { copy(version = 7, status = PublishStatus.PUBLISHED, likeCount = 9) })
        assertTrue(r is ContentResult.Ok)
        val d = doc()
        assertEquals(1L, d["version"])
        assertEquals("draft", d["status"])
        assertEquals(false, d["hidden"])
        assertEquals(0L, d["likeCount"])
        assertEquals(0L, d["commentCount"])
        assertEquals(1_000L, d["createdAt"])
        assertEquals(d["createdAt"], d["updatedAt"])
        assertFalse("the id is not a field", d.containsKey("id"))
    }

    @Test
    fun anUnverifiedAccountCanSaveAPrivateDraftButNotAPublicOne() = runTest {
        claims.therapist = false
        assertTrue(repo.save(draft()) is ContentResult.Ok)
        assertEquals(ContentResult.NeedsVerification, repo.save(draft("e2") { copy(visibility = Visibility.PUBLIC) }))
        assertNull(store.docs["exercises/e2"])
    }

    @Test
    fun invalidContentIsRefusedBeforeAnyWrite() = runTest {
        val r = repo.save(draft { copy(title = "", difficulty = 5, instructions = List(13) { "s" }) })
        assertTrue(r is ContentResult.Invalid)
        assertEquals(3, (r as ContentResult.Invalid).problems.size)
        assertTrue(store.writes.isEmpty())
    }

    // ---- publish (FR-091, US8 scenarios 1-2) ----

    @Test
    fun publishNeedsTheVerifiedClaimOnAFreshToken() = runTest {
        repo.save(draft())
        claims.therapist = false
        assertEquals(ContentResult.NeedsVerification, repo.publish("e1", "t1"))
        assertEquals("draft", doc()["status"])
        claims.therapist = true
        val before = claims.refreshes
        assertTrue(repo.publish("e1", "t1") is ContentResult.Ok)
        assertEquals("published", doc()["status"])
        assertTrue("token refreshed", claims.refreshes > before)
    }

    @Test
    fun publishNeedsAPrecautionAndADemoAndForLiveAReference() = runTest {
        repo.save(draft { copy(precautions = emptyList(), demoVideoPath = null) })
        val r = repo.publish("e1", "t1") as ContentResult.Invalid
        assertTrue(r.problems.any { "precaution" in it })
        assertTrue(r.problems.any { "demo" in it })
        repo.save(draft("e2") { copy(feedbackMode = FeedbackMode.LIVE) })
        assertTrue((repo.publish("e2", "t1") as ContentResult.Invalid).problems.any { "reference" in it })
    }

    @Test
    fun onlyTheAuthorCanPublishUnpublishOrDelete() = runTest {
        repo.save(draft())
        assertEquals(ContentResult.NotAuthor, repo.publish("e1", "t2"))
        assertEquals(ContentResult.NotAuthor, repo.unpublish("e1", "t2"))
        assertEquals(ContentResult.NotAuthor, repo.delete("e1", "t2"))
        assertEquals(ContentResult.NotFound, repo.delete("nope", "t1"))
        assertTrue(store.docs.containsKey("exercises/e1"))
    }

    // ---- edits and versions (FR-095, US8 scenario 5) ----

    @Test
    fun editingAPublishedExerciseRaisesTheVersionAndNeedsAChangeNote() = runTest {
        publishedE1()
        now = 2_000L
        val edited = draft { copy(instructions = listOf("Sit tall", "Stand")) }
        assertEquals(ContentResult.NeedsChangeNote, repo.save(edited))
        assertEquals(ContentResult.NeedsChangeNote, repo.save(edited, changeNote = "   "))
        assertEquals(1L, doc()["version"])
        val ok = repo.save(edited, changeNote = "Clearer first step") as ContentResult.Ok
        assertEquals(2, ok.value.version)
        assertEquals(2L, doc()["version"])
        assertEquals("Clearer first step", doc()["changeNote"])
        assertEquals("published", doc()["status"])
        assertEquals(1_000L, doc()["createdAt"])
        assertEquals(2_000L, doc()["updatedAt"])
    }

    @Test
    fun draftEditsAndUnchangedPublishedSavesKeepTheVersion() = runTest {
        repo.save(draft())
        repo.save(draft { copy(title = "New title") })
        assertEquals(1L, doc()["version"])
        repo.publish("e1", "t1")
        assertTrue(repo.save(draft { copy(title = "New title") }) is ContentResult.Ok)
        assertEquals(1L, doc()["version"])
    }

    @Test
    fun anEditCannotTakeOverServerFieldsOrTheAuthor() = runTest {
        repo.save(draft())
        store.docs["exercises/e1"]!!.putAll(mapOf("likeCount" to 5L, "hidden" to false))
        repo.save(draft { copy(likeCount = 99, hidden = true, version = 9, createdAt = 1) })
        assertEquals(5L, doc()["likeCount"])
        assertEquals(1L, doc()["version"])
        assertEquals(1_000L, doc()["createdAt"])
        assertEquals(ContentResult.NotAuthor, repo.save(draft { copy(authorUid = "t2") }))
    }

    @Test
    fun aChangeNoteOver200CharactersIsRefused() = runTest {
        publishedE1()
        val r = repo.save(draft { copy(purpose = "Changed") }, changeNote = "x".repeat(201))
        assertTrue(r is ContentResult.Invalid)
    }

    // ---- unpublish, visibility, delete ----

    @Test
    fun unpublishReturnsToDraftAndWithoutTheClaimAlsoMakesItPrivate() = runTest {
        repo.save(draft { copy(visibility = Visibility.PUBLIC) })
        repo.publish("e1", "t1")
        claims.therapist = false // suspended
        val r = repo.unpublish("e1", "t1") as ContentResult.Ok
        assertEquals(PublishStatus.DRAFT, r.value.status)
        assertEquals(Visibility.PRIVATE, r.value.visibility)
        assertEquals("private", doc()["visibility"])
    }

    @Test
    fun makingPublicNeedsTheClaim() = runTest {
        repo.save(draft())
        claims.therapist = false
        assertEquals(ContentResult.NeedsVerification, repo.setVisibility("e1", "t1", Visibility.PUBLIC))
        claims.therapist = true
        assertTrue(repo.setVisibility("e1", "t1", Visibility.PUBLIC) is ContentResult.Ok)
        assertEquals("public", doc()["visibility"])
    }

    @Test
    fun deleteRemovesTheDocumentEvenWithoutTheClaim() = runTest {
        repo.save(draft())
        claims.therapist = false
        assertEquals(ContentResult.Ok(Unit), repo.delete("e1", "t1"))
        assertNull(store.docs["exercises/e1"])
    }

    // ---- media and reference ----

    @Test
    fun demoUploadNeedsTheClaimAndGoesToTheAuthorsFolder() = runTest {
        claims.therapist = false
        assertEquals(ContentResult.NeedsVerification, repo.uploadDemo("e1", "t1", mockk(relaxed = true)))
        claims.therapist = true
        assertEquals(ContentResult.Ok("exerciseMedia/t1/e1/demo.mp4"), repo.uploadDemo("e1", "t1", mockk(relaxed = true)))
        assertEquals("exerciseMedia/t1/e1/demo.mp4" to "video/mp4", media.uploads.single())
    }

    @Test
    fun approvingAReferenceOnADraftKeepsTheVersionAndMarksLiveFeedback() = runTest {
        repo.save(draft())
        val r = repo.approveReference("e1", "t1") { v -> "ref v$v".toByteArray() } as ContentResult.Ok
        assertEquals(FeedbackMode.LIVE, r.value.feedbackMode)
        assertEquals("exerciseRefs/e1/v1.json", r.value.referencePath)
        assertEquals("application/json", media.uploads.single().second)
        assertEquals("ref v1", String(media.bytes["exerciseRefs/e1/v1.json"]!!))
        assertEquals("live", doc()["feedbackMode"])
    }

    @Test
    fun approvingAReferenceOnAPublishedExerciseIsANewVersionWithANote() = runTest {
        publishedE1()
        val r = repo.approveReference("e1", "t1") { v -> "v$v".toByteArray() } as ContentResult.Ok
        assertEquals(2, r.value.version)
        assertEquals("exerciseRefs/e1/v2.json", r.value.referencePath)
        assertEquals(ExerciseRepository.NOTE_LIVE_ADDED, doc()["changeNote"])
    }

    @Test
    fun timerOnlyDropsTheReference() = runTest {
        repo.save(draft())
        repo.approveReference("e1", "t1") { "x".toByteArray() }
        val r = repo.markTimerOnly("e1", "t1") as ContentResult.Ok
        assertEquals(FeedbackMode.TIMER, r.value.feedbackMode)
        assertNull(r.value.referencePath)
        assertNull(doc()["referencePath"])
    }

    @Test
    fun aNetworkFailureIsReportedNotThrown() = runTest {
        store.failNext = RuntimeException("UNAVAILABLE: secret title")
        val r = repo.save(draft())
        assertTrue(r is ContentResult.Failed)
        assertFalse((r as ContentResult.Failed).message.contains("secret"))
    }

    @Test
    fun myExercisesListsOnlyTheAuthorsNewestFirst() = runTest {
        repo.save(draft("a"))
        now = 5_000L
        repo.save(draft("b"))
        store.docs["exercises/x"] = ExerciseMapper.toMap(draft("x") { copy(authorUid = "t9") }, true).toMutableMap()
        val list = (repo.myExercises("t1") as ContentResult.Ok).value
        assertEquals(listOf("b", "a"), list.map { it.id })
    }

    // ---- mapper round trip ----

    @Test
    fun mapperRoundTripsEveryAuthorField() {
        val e = draft {
            copy(thumbPath = "exerciseMedia/t1/e1/thumb.jpg", commonMistakes = listOf("Knees in"), feedbackMode = FeedbackMode.LIVE,
                referencePath = "exerciseRefs/e1/v3.json", version = 3, visibility = Visibility.PUBLIC,
                status = PublishStatus.PUBLISHED, changeNote = "note", createdAt = 5, updatedAt = 6)
        }
        val back = ExerciseMapper.fromMap("e1", ExerciseMapper.toMap(e, forCreate = true))!!
        assertEquals(e, back)
    }

    // ---- T066: change notes and sessions keep their version ----

    @Test
    fun patientsWhoDidAnEarlierVersionSeeTheChangeNote() {
        val v2 = draft { copy(version = 2, changeNote = "Added a precaution") }
        assertEquals("Added a precaution", ExerciseChangeNotice.noteFor(v2, lastSeenVersion = 1))
        assertNull("first time: nothing to compare", ExerciseChangeNotice.noteFor(v2, lastSeenVersion = null))
        assertNull("already seen", ExerciseChangeNotice.noteFor(v2, lastSeenVersion = 2))
        assertEquals(ExerciseChangeNotice.FALLBACK, ExerciseChangeNotice.noteFor(v2.copy(changeNote = " "), lastSeenVersion = 1))
    }

    @Test
    fun aRunningSessionKeepsTheVersionItStartedWith() {
        val v1 = draft()
        val v2 = draft { copy(version = 2, instructions = listOf("Changed")) }
        assertTrue(ExerciseSessionViewModel.keepsCurrentSession(v1, "p1", v2, "p1"))
        assertFalse("another exercise", ExerciseSessionViewModel.keepsCurrentSession(v1, "p1", draft("e2"), "p1"))
        assertFalse("another user", ExerciseSessionViewModel.keepsCurrentSession(v1, "p1", v2, "p2"))
        assertFalse("nothing open", ExerciseSessionViewModel.keepsCurrentSession(null, null, v2, "p1"))
    }
}
