package com.example.physiolens.safety

import com.example.physiolens.firebase.UserRole

/**
 * Safety notice, readiness check and pain rules (spec FR-002 to FR-008).
 *
 * Nothing here diagnoses, prescribes or assesses. The copy states what the app is not and
 * sends people to a professional whenever pain or doubt is involved.
 */

/** Version of the notice text. Raise it when the wording changes so people re-acknowledge. */
const val SAFETY_NOTICE_VERSION = 1

/** Pain level (0-10) at or above which the app advises stopping. Pending physiotherapist review (FR-007). */
const val SEVERE_PAIN_LEVEL = 8

object SafetyCopy {
    const val TITLE = "Before you start"

    val NOTICE_POINTS: List<String> = listOf(
        "PhysioLens is not medical advice. It does not diagnose, treat or assess any condition.",
        "It guides exercises you or your clinician choose. It cannot replace a physiotherapist or doctor.",
        "Stop at once if you feel sharp, severe or unusual pain, dizziness, chest pain or numbness, and get professional help.",
        "Mild effort or stretching is common. Pain that is getting worse is not."
    )

    /** The notice a physiotherapist sees: their professional responsibilities, not a patient's readiness. */
    val THERAPIST_NOTICE_POINTS: List<String> = listOf(
        "PhysioLens supports your work. It does not replace your clinical judgement or your assessment of a patient.",
        "Exercises and programs you publish are general guidance. Patients may follow them without you present, so state clear precautions and when to stop.",
        "Only publish exercises you are qualified to recommend. PhysioLens does not check clinical accuracy for you.",
        "Live camera feedback is a guide to form and repetition counts, not a clinical measurement.",
        "Patient details you can see are private. Use them only to support that patient's care and do not share them."
    )

    /** The notice text for [role]: patients and physiotherapists are told different things. */
    fun noticePoints(role: UserRole): List<String> = if (role == UserRole.THERAPIST) THERAPIST_NOTICE_POINTS else NOTICE_POINTS

    const val READINESS_QUESTION = "Has a doctor or physiotherapist said it is OK for you to exercise?"
    const val UNDERSTAND_LABEL = "I have read this and understand PhysioLens is not medical advice"
    const val THERAPIST_UNDERSTAND_LABEL = "I have read this and understand my responsibilities as a physiotherapist on PhysioLens"

    fun understandLabel(role: UserRole): String = if (role == UserRole.THERAPIST) THERAPIST_UNDERSTAND_LABEL else UNDERSTAND_LABEL

    const val NOT_CLEARED_ADVICE =
        "Please check with a doctor or physiotherapist before you begin, especially after surgery or an injury."

    const val PAIN_PAUSED_TITLE = "Session paused"
    const val PAIN_RATE_PROMPT = "How strong is the pain right now? (0 none, 10 worst)"
    const val PAIN_MILD_ADVICE = "You can rest and see how it feels, or stop for today. Only continue if the pain has eased."
    const val PAIN_SEVERE_ADVICE =
        "Stop exercising now. Severe pain needs a professional. Please contact a doctor or physiotherapist, and urgent care if you feel unwell."
}

/** The answer to "has a clinician cleared you to exercise?". */
enum class Readiness(val label: String, val needsAdvice: Boolean) {
    YES("Yes", false),
    NOT_SURE("Not sure", true),
    NO("No", true)
}

/** Allowed body areas for the recovery context. Names match the Firestore rules list. */
enum class BodyArea(val label: String) {
    KNEE("Knee"),
    HIP("Hip"),
    ANKLE_FOOT("Ankle or foot"),
    SHOULDER("Shoulder"),
    ELBOW_WRIST("Elbow or wrist"),
    BACK("Back"),
    NECK("Neck"),
    OTHER("Other")
}

/** What the person has recorded about their recovery (data-model.md `Recovery context`). */
data class RecoveryContext(
    val bodyAreas: List<BodyArea> = emptyList(),
    val conditionLabel: String = "",
    val clinicianCleared: Boolean = false
) {
    /** Problems that would make the Firestore write fail; empty when valid. */
    fun problems(): List<String> = buildList {
        if (conditionLabel.length > MAX_LABEL) add("conditionLabel must be <= $MAX_LABEL characters")
        if (bodyAreas.size > BodyArea.entries.size) add("too many body areas")
    }

    companion object {
        const val MAX_LABEL = 100
    }
}
