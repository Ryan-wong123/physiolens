package com.example.physiolens.therapist

import com.example.physiolens.exercise.Exercise

/** Personal details the app warns about before sending exercise notes (spec 002 FR-016, research C10). */
enum class PersonalDetail { EMAIL, PHONE, DATE }

/**
 * Inserting an AI draft into the exercise editor (spec 002 data-model.md "State: AI draft in the
 * exercise editor"; FR-012, FR-013, FR-016). Pure, so it is tested without Android.
 */
object CopilotDraft {

    /** Sections where the therapist already has text. */
    fun sectionsWithText(e: Exercise): Set<CopilotSection> = buildSet {
        if (e.purpose.isNotBlank()) add(CopilotSection.PURPOSE)
        if (e.instructions.any { it.isNotBlank() }) add(CopilotSection.INSTRUCTIONS)
        if (e.commonMistakes.any { it.isNotBlank() }) add(CopilotSection.COMMON_MISTAKES)
        if (e.precautions.any { it.isNotBlank() }) add(CopilotSection.PRECAUTIONS)
    }

    /** Drafted sections that would replace the therapist's own text: these need their choice first (FR-012). */
    fun conflicts(e: Exercise, draft: ExerciseTextDraft): Set<CopilotSection> = draft.drafted intersect sectionsWithText(e)

    /**
     * Puts the draft into the exercise. Sections the therapist left empty are filled; sections
     * with their text are replaced only when listed in [replace]. When anything is inserted, the
     * exercise is marked AI-assisted and its review time cleared, so it cannot be published until
     * the therapist confirms the review again (FR-013).
     *
     * @return the updated exercise and the sections that now hold AI text.
     */
    fun apply(e: Exercise, draft: ExerciseTextDraft, replace: Set<CopilotSection> = emptySet()): Pair<Exercise, Set<CopilotSection>> {
        val mine = sectionsWithText(e)
        val inserted = draft.drafted.filter { it !in mine || it in replace }.toSet()
        if (inserted.isEmpty()) return e to emptySet()
        var next = e
        for (section in inserted) {
            next = when (section) {
                CopilotSection.PURPOSE -> next.copy(purpose = draft.purpose!!.take(Exercise.MAX_PURPOSE))
                CopilotSection.INSTRUCTIONS -> next.copy(instructions = draft.instructions!!.take(Exercise.MAX_INSTRUCTIONS))
                CopilotSection.COMMON_MISTAKES -> next.copy(commonMistakes = draft.commonMistakes!!.take(Exercise.MAX_MISTAKES))
                CopilotSection.PRECAUTIONS -> next.copy(precautions = draft.precautions!!.take(Exercise.MAX_PRECAUTIONS))
            }
        }
        return next.copy(aiAssisted = true, aiReviewedAt = null) to inserted
    }

    /** The therapist ticked "I have reviewed the AI-drafted text": publishing is allowed again. */
    fun confirmReview(e: Exercise, now: Long): Exercise = if (e.aiAssisted) e.copy(aiReviewedAt = now) else e

    /** The therapist unticked the review before saving. */
    fun withdrawReview(e: Exercise): Exercise = if (e.aiAssisted) e.copy(aiReviewedAt = null) else e

    private val EMAIL = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")
    private val PHONE_CANDIDATE = Regex("""\+?\d[\d\s().-]{6,}\d""")
    private const val MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec"
    private val NUMERIC_DATE = Regex("""\b\d{1,2}[/.-]\d{1,2}[/.-](\d{4}|\d{2})\b""")
    private val WORD_DATE = Regex("""\b\d{1,2}(st|nd|rd|th)?\s+($MONTHS)[a-z]*\.?,?\s+\d{4}\b""", RegexOption.IGNORE_CASE)

    /** Personal details found in exercise notes. Names cannot be found reliably, so the warning text asks for none. */
    fun personalDetails(text: String): Set<PersonalDetail> = buildSet {
        if (EMAIL.containsMatchIn(text)) add(PersonalDetail.EMAIL)
        if (PHONE_CANDIDATE.findAll(text).any { m -> m.value.count { it.isDigit() } >= 8 }) add(PersonalDetail.PHONE)
        if (NUMERIC_DATE.containsMatchIn(text) || WORD_DATE.containsMatchIn(text)) add(PersonalDetail.DATE)
    }

    /** The server refuses notes with an email or phone number, so these block sending. A date only warns. */
    fun blocksSending(found: Set<PersonalDetail>): Boolean = PersonalDetail.EMAIL in found || PersonalDetail.PHONE in found
}
