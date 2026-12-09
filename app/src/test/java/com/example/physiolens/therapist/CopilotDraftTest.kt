package com.example.physiolens.therapist

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.aiAttributionText
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec 002 T014: inserting an AI draft, the review gate and the personal-details check (FR-012, FR-013, FR-015, FR-016). */
class CopilotDraftTest {

    private val blank = Exercise(id = "e1", authorUid = "t1", authorUsername = "physio_amy", title = "Mini squat", bodyArea = "KNEE")

    private val draft = ExerciseTextDraft(
        purpose = "Builds strength around the knee.",
        instructions = listOf("Stand tall.", "Bend your knees a little.", "Stand back up."),
        commonMistakes = listOf("Knees past the toes."),
        precautions = listOf("Stop if you feel sharp pain."),
        model = "gemini-3.8-flash"
    )

    @Test
    fun aDraftFillsEmptySectionsAndMarksTheExerciseAiAssistedAndUnreviewed() {
        val (next, inserted) = CopilotDraft.apply(blank, draft)
        assertEquals(CopilotSection.entries.toSet(), inserted)
        assertEquals("Builds strength around the knee.", next.purpose)
        assertEquals(3, next.instructions.size)
        assertEquals(listOf("Knees past the toes."), next.commonMistakes)
        assertEquals(listOf("Stop if you feel sharp pain."), next.precautions)
        assertTrue(next.aiAssisted)
        assertNull(next.aiReviewedAt)
    }

    @Test
    fun aDraftNeverOverwritesTheTherapistsTextWithoutTheirChoice() {
        val mine = blank.copy(purpose = "My purpose.", precautions = listOf("My precaution."))
        assertEquals(setOf(CopilotSection.PURPOSE, CopilotSection.PRECAUTIONS), CopilotDraft.conflicts(mine, draft))

        val (kept, insertedKeep) = CopilotDraft.apply(mine, draft) // "Keep mine"
        assertEquals("My purpose.", kept.purpose)
        assertEquals(listOf("My precaution."), kept.precautions)
        assertEquals(setOf(CopilotSection.INSTRUCTIONS, CopilotSection.COMMON_MISTAKES), insertedKeep)

        val (replaced, insertedReplace) = CopilotDraft.apply(mine, draft, replace = setOf(CopilotSection.PURPOSE))
        assertEquals("Builds strength around the knee.", replaced.purpose)
        assertEquals(listOf("My precaution."), replaced.precautions)
        assertTrue(CopilotSection.PURPOSE in insertedReplace)
        assertFalse(CopilotSection.PRECAUTIONS in insertedReplace)
    }

    @Test
    fun blankEntriesDoNotCountAsTheTherapistsText() {
        val withBlanks = blank.copy(purpose = "  ", instructions = listOf("", " "))
        assertEquals(emptySet<CopilotSection>(), CopilotDraft.conflicts(withBlanks, draft))
    }

    @Test
    fun keepingAllOfTheTherapistsTextChangesNothing() {
        val full = blank.copy(purpose = "P", instructions = listOf("I"), commonMistakes = listOf("M"), precautions = listOf("S"))
        val (next, inserted) = CopilotDraft.apply(full, draft)
        assertEquals(full, next)
        assertTrue(inserted.isEmpty())
        assertFalse(next.aiAssisted)
    }

    @Test
    fun withheldSectionsAreNeverFilled() {
        val partial = draft.copy(commonMistakes = null, withheld = setOf(CopilotSection.COMMON_MISTAKES))
        val (next, inserted) = CopilotDraft.apply(blank, partial)
        assertTrue(next.commonMistakes.isEmpty())
        assertFalse(CopilotSection.COMMON_MISTAKES in inserted)
    }

    @Test
    fun insertingANewDraftClearsAnEarlierReview() {
        val reviewed = CopilotDraft.confirmReview(CopilotDraft.apply(blank, draft).first, now = 1_000L)
        assertEquals(1_000L, reviewed.aiReviewedAt)
        val (again, _) = CopilotDraft.apply(reviewed.copy(purpose = ""), draft)
        assertTrue(again.aiAssisted)
        assertNull(again.aiReviewedAt)
    }

    @Test
    fun publishIsBlockedWhileAiTextIsUnreviewedAndAllowedAfterTheReview() {
        val ready = blank.copy(demoVideoPath = "exerciseMedia/t1/e1/demo.mp4")
        val drafted = CopilotDraft.apply(ready, draft).first
        assertTrue(drafted.needsAiReview)
        assertTrue(Exercise.AI_REVIEW_PROBLEM in drafted.publishProblems())
        assertTrue(drafted.draftProblems().isEmpty()) // saving a draft is still allowed

        val reviewed = CopilotDraft.confirmReview(drafted, now = 5L)
        assertFalse(reviewed.needsAiReview)
        assertEquals(emptyList<String>(), reviewed.publishProblems())

        assertTrue(CopilotDraft.withdrawReview(reviewed).needsAiReview)
    }

    @Test
    fun anExerciseWithoutAiTextHasNoReviewStep() {
        assertFalse(blank.needsAiReview)
        assertEquals(blank, CopilotDraft.confirmReview(blank, 5L))
        assertFalse(Exercise.AI_REVIEW_PROBLEM in blank.publishProblems())
    }

    @Test
    fun personalDetailsDetectorFlagsEmailsPhoneNumbersAndDates() {
        assertEquals(setOf(PersonalDetail.EMAIL), CopilotDraft.personalDetails("send to ann.lee@example.com"))
        assertEquals(setOf(PersonalDetail.PHONE), CopilotDraft.personalDetails("call +65 9123 4567 if worse"))
        assertEquals(setOf(PersonalDetail.PHONE), CopilotDraft.personalDetails("phone 91234567"))
        assertEquals(setOf(PersonalDetail.DATE), CopilotDraft.personalDetails("born 3/4/1980, knee"))
        assertEquals(setOf(PersonalDetail.DATE), CopilotDraft.personalDetails("DOB 12 March 1980"))
        assertEquals(setOf(PersonalDetail.DATE), CopilotDraft.personalDetails("seen on 1st Feb 2026"))
        assertTrue(CopilotDraft.blocksSending(setOf(PersonalDetail.EMAIL)))
        assertTrue(CopilotDraft.blocksSending(setOf(PersonalDetail.PHONE, PersonalDetail.DATE)))
        assertFalse(CopilotDraft.blocksSending(setOf(PersonalDetail.DATE)))
    }

    @Test
    fun exerciseNumbersAreNotPersonalDetails() {
        for (notes in listOf(
            "3 sets of 10-15 reps, 2-3 times a day",
            "hold 30 s, rest 60 s, 2 x 10",
            "knee bend 0-90 degrees, progress over 4-6 weeks",
            "keep knees behind toes, stop if sharp pain"
        )) {
            assertEquals(notes, emptySet<PersonalDetail>(), CopilotDraft.personalDetails(notes))
        }
    }

    @Test
    fun attributionLineNamesTheReviewerAndDateOnlyForReviewedAiText() {
        val utc = ZoneOffset.UTC
        val reviewed = blank.copy(aiAssisted = true, aiReviewedAt = 1_773_273_600_000L) // 12 Mar 2026
        assertEquals("Drafted with AI assistance, reviewed by @physio_amy on 12 Mar 2026", aiAttributionText(reviewed, utc))
        assertEquals(
            "Drafted with AI assistance, reviewed by the physiotherapist on 12 Mar 2026",
            aiAttributionText(reviewed.copy(authorUsername = ""), utc)
        )
        assertNull(aiAttributionText(blank, utc))
        assertNull(aiAttributionText(reviewed.copy(aiReviewedAt = null), utc))
        assertNull(aiAttributionText(reviewed.copy(aiAssisted = false), utc))
    }
}
