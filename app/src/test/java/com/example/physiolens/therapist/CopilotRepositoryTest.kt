package com.example.physiolens.therapist

import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec 002 T011: the copilot repository's request, response parsing and error messages. */
class CopilotRepositoryTest {

    private class FakeBackend(var answer: Map<String, Any?> = emptyMap(), var error: Exception? = null) : CopilotBackend {
        val calls = mutableListOf<Pair<String, Map<String, Any?>>>()
        override suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> {
            calls += name to data
            error?.let { throw it }
            return answer
        }
    }

    private val request = ExerciseTextRequest(title = " Mini squat ", bodyArea = "KNEE", goal = "strength", notes = " knees behind toes ")

    private val answer = mapOf(
        "purpose" to "Builds strength.",
        "instructions" to listOf("Stand tall.", "Bend a little."),
        "commonMistakes" to listOf("Rushing."),
        "precautions" to listOf("Stop if you feel sharp pain."),
        "withheld" to emptyList<String>(),
        "precautionAdded" to true,
        "model" to "gemini-3.8-flash"
    )

    @Test
    fun sendsTheTrimmedRequestToDraftExerciseText() = runTest {
        val backend = FakeBackend(answer)
        CopilotRepository(backend).draftExerciseText(request)
        val (name, data) = backend.calls.single()
        assertEquals("draftExerciseText", name)
        assertEquals("Mini squat", data["title"])
        assertEquals("KNEE", data["bodyArea"])
        assertEquals("knees behind toes", data["notes"])
        assertEquals(listOf("purpose", "instructions", "commonMistakes", "precautions"), data["sections"])
    }

    @Test
    fun onlyTheChosenSectionsAreRequested() = runTest {
        val backend = FakeBackend(answer)
        CopilotRepository(backend).draftExerciseText(request.copy(sections = setOf(CopilotSection.PRECAUTIONS, CopilotSection.PURPOSE)))
        assertEquals(listOf("purpose", "precautions"), backend.calls.single().second["sections"])
    }

    @Test
    fun readsADraft() = runTest {
        val r = CopilotRepository(FakeBackend(answer)).draftExerciseText(request) as CopilotResult.Ok
        assertEquals("Builds strength.", r.value.purpose)
        assertEquals(listOf("Stand tall.", "Bend a little."), r.value.instructions)
        assertTrue(r.value.precautionAdded)
        assertEquals("gemini-3.8-flash", r.value.model)
        assertEquals(CopilotSection.entries.toSet(), r.value.drafted)
    }

    @Test
    fun withheldSectionsComeBackEmptyAndListed() = runTest {
        val partial = answer + mapOf("purpose" to "", "commonMistakes" to emptyList<String>(), "withheld" to listOf("purpose", "commonMistakes"))
        val r = CopilotRepository(FakeBackend(partial)).draftExerciseText(request) as CopilotResult.Ok
        assertNull(r.value.purpose)
        assertNull(r.value.commonMistakes)
        assertEquals(setOf(CopilotSection.PURPOSE, CopilotSection.COMMON_MISTAKES), r.value.withheld)
        assertEquals(setOf(CopilotSection.INSTRUCTIONS, CopilotSection.PRECAUTIONS), r.value.drafted)
    }

    @Test
    fun anAnswerOfTheWrongShapeIsUnavailable() = runTest {
        val r = CopilotRepository(FakeBackend(mapOf("oops" to 1))).draftExerciseText(request)
        assertEquals(CopilotResult.Error(CopilotError.UNAVAILABLE), r)
    }

    @Test
    fun eachServerReasonMapsToItsError() = runTest {
        val cases = mapOf(
            "limit-reached" to CopilotError.LIMIT_REACHED,
            "model-timeout" to CopilotError.UNAVAILABLE,
            "model-error" to CopilotError.UNAVAILABLE,
            "bad-model-output" to CopilotError.UNAVAILABLE,
            "personal-details" to CopilotError.PERSONAL_DETAILS,
            "ai-not-allowed" to CopilotError.AI_NOT_ALLOWED,
            "nothing-shared" to CopilotError.NOTHING_SHARED,
            "nothing-to-summarise" to CopilotError.NOTHING_SHARED,
            "access-ended" to CopilotError.NO_ACCESS,
            "no-link" to CopilotError.NO_ACCESS,
            "not-verified" to CopilotError.NOT_VERIFIED,
            "invalid-input" to CopilotError.INVALID,
            "something-new" to CopilotError.UNAVAILABLE
        )
        for ((reason, error) in cases) {
            val backend = FakeBackend(error = CopilotBackendException(reason, resetsAt = 42L))
            val r = CopilotRepository(backend).draftExerciseText(request) as CopilotResult.Error
            assertEquals(reason, error, r.error)
            assertEquals(42L, r.resetsAt)
        }
        val other = CopilotRepository(FakeBackend(error = IllegalStateException("offline"))).draftExerciseText(request)
        assertEquals(CopilotResult.Error(CopilotError.UNAVAILABLE), other)
    }

    @Test
    fun messagesMatchTheContract() {
        val resets = 1_765_324_800_000L // 2025-12-10 00:00 UTC
        assertEquals(
            "You've used today's 50 AI drafts. You can draft again after 12:00 AM.".replace(" ", " "),
            CopilotMessages.forError(CopilotError.LIMIT_REACHED, resets, ZoneOffset.UTC, Locale.US).replace(" ", " ")
        )
        assertEquals(
            "The AI draft isn't available right now. Your text is unchanged; try again or write it yourself.",
            CopilotMessages.forError(CopilotError.UNAVAILABLE)
        )
        assertEquals(
            "Remove contact details from your notes. Notes for exercise drafts must not include patient information.",
            CopilotMessages.forError(CopilotError.PERSONAL_DETAILS)
        )
        assertEquals("This patient hasn't allowed AI-assisted notes.", CopilotMessages.forError(CopilotError.AI_NOT_ALLOWED))
        assertEquals("There's nothing this patient shares to summarise yet.", CopilotMessages.forError(CopilotError.NOTHING_SHARED))
        assertEquals("You no longer have access to this patient's data.", CopilotMessages.forError(CopilotError.NO_ACCESS))
        assertEquals(
            "Some parts weren't drafted because they didn't pass the safety check. Please write them yourself.",
            CopilotMessages.WITHHELD
        )
    }

    // ── Spec 002 US2: progress notes ──

    private val noteAnswer = mapOf(
        "summary" to "Completed 18 of 20 planned days.",
        "sections" to listOf(
            mapOf("category" to "adherence", "text" to "18 of 20 planned days, streak of 6."),
            mapOf("category" to "painTrend", "text" to "Pain fell from 6 to 3."),
            mapOf("category" to "recovery", "text" to "Not a category."),
            mapOf("category" to "formQuality", "text" to "Not covered.")
        ),
        "pointsToDiscuss" to listOf("Ask how the exercises feel."),
        "coveredCategories" to listOf("adherence", "painTrend"),
        "from" to "2026-11-10", "to" to "2026-12-09", "withheld" to listOf("pointsToDiscuss"), "model" to "gemini-3.8-flash"
    )

    @Test
    fun aProgressNoteIsRequestedByLinkIdOnly() = runTest {
        val backend = FakeBackend(noteAnswer)
        CopilotRepository(backend).draftProgressNote("t1_p1")
        assertEquals("draftProgressNote" to mapOf<String, Any?>("linkId" to "t1_p1"), backend.calls.single())
    }

    @Test
    fun readsANoteKeepingOnlyCoveredCategories() = runTest {
        val r = CopilotRepository(FakeBackend(noteAnswer)).draftProgressNote("t1_p1") as CopilotResult.Ok
        val note = r.value
        assertEquals(listOf(ShareCategory.ADHERENCE, ShareCategory.PAIN_TREND), note.covered)
        assertEquals(listOf(ShareCategory.ADHERENCE, ShareCategory.PAIN_TREND), note.sections.map { it.category })
        assertEquals(setOf("pointsToDiscuss"), note.withheld)
        assertEquals(
            "Progress note, 10 Nov 2026 to 9 Dec 2026\nCovers: Adherence, Pain trend\n\nCompleted 18 of 20 planned days.\n\n" +
                "Adherence\n18 of 20 planned days, streak of 6.\n\nPain trend\nPain fell from 6 to 3.\n\n" +
                "Points to discuss\n• Ask how the exercises feel.",
            note.asText()
        )
    }

    @Test
    fun aNoteCoveringNothingIsUnavailable() = runTest {
        val r = CopilotRepository(FakeBackend(noteAnswer + ("coveredCategories" to emptyList<String>()))).draftProgressNote("t1_p1")
        assertEquals(CopilotResult.Error(CopilotError.UNAVAILABLE), r)
    }

    @Test
    fun noteRefusalsMapToTheirMessages() = runTest {
        for ((reason, message) in mapOf(
            "ai-not-allowed" to CopilotMessages.AI_NOT_ALLOWED,
            "nothing-to-summarise" to CopilotMessages.NOTHING_SHARED,
            "access-ended" to CopilotMessages.NO_ACCESS,
            "no-link" to CopilotMessages.NO_ACCESS
        )) {
            val r = CopilotRepository(FakeBackend(error = CopilotBackendException(reason))).draftProgressNote("t1_p1") as CopilotResult.Error
            assertEquals(reason, message, CopilotMessages.forError(r.error))
        }
    }
}
