package com.example.physiolens.exercise

/** How an exercise is performed in Practice (data-model.md, Exercise.feedbackMode). */
enum class FeedbackMode(val wire: String) {
    LIVE("live"), TIMER("timer");

    companion object {
        fun fromWire(value: String?): FeedbackMode? = entries.firstOrNull { it.wire == value }
    }
}

/** Who can see an exercise or program (Exercise.visibility). */
enum class Visibility(val wire: String) {
    PUBLIC("public"), PRIVATE("private");

    companion object {
        fun fromWire(value: String?): Visibility? = entries.firstOrNull { it.wire == value }
    }
}

/** Publishing state (Exercise.status). */
enum class PublishStatus(val wire: String) {
    DRAFT("draft"), PUBLISHED("published");

    companion object {
        fun fromWire(value: String?): PublishStatus? = entries.firstOrNull { it.wire == value }
    }
}

/**
 * A therapist-authored exercise, mirroring data-model.md `Exercise` (Firestore `exercises/{exerciseId}`).
 * Limits are the canonical ones: title <= 80, difficulty 1-3, instructions <= 12,
 * commonMistakes <= 8, and a published exercise needs a precaution and a demo video.
 * [likeCount] and [commentCount] are written only by Cloud Functions.
 */
data class Exercise(
    val id: String,
    val authorUid: String,
    val authorUsername: String = "",
    val title: String,
    val bodyArea: String = "",
    val goal: String = "",
    val difficulty: Int = 1,
    val purpose: String = "",
    val instructions: List<String> = emptyList(),
    val commonMistakes: List<String> = emptyList(),
    val precautions: List<String> = emptyList(),
    val demoVideoPath: String? = null,
    val thumbPath: String? = null,
    val feedbackMode: FeedbackMode = FeedbackMode.TIMER,
    val referencePath: String? = null,
    val version: Int = 1,
    val visibility: Visibility = Visibility.PRIVATE,
    val status: PublishStatus = PublishStatus.DRAFT,
    val likeCount: Int = 0,
    val commentCount: Int = 0,
    val hidden: Boolean = false,
    /** Why a server function hid it (`suspension`, `unverified`, `report`); author-facing only. */
    val hiddenReason: String? = null,
    /** What changed in the latest published version, shown to patients (FR-095); <= 200 characters. */
    val changeNote: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Some text was drafted with the AI copilot (spec 002 FR-015); stays true after later edits. */
    val aiAssisted: Boolean = false,
    /** When the author confirmed they reviewed the AI-drafted text; null while unreviewed (spec 002 FR-013). */
    val aiReviewedAt: Long? = null
) {
    /** AI-drafted text the author has not yet confirmed reviewing: it cannot be published. */
    val needsAiReview: Boolean get() = aiAssisted && aiReviewedAt == null

    /** Problems that block saving the exercise at all; empty when it is valid as a draft. */
    fun draftProblems(): List<String> = buildList {
        if (title.isBlank() || title.length > MAX_TITLE) add("title must be 1-$MAX_TITLE characters")
        if (difficulty !in 1..3) add("difficulty must be 1-3")
        if (instructions.size > MAX_INSTRUCTIONS) add("at most $MAX_INSTRUCTIONS instructions")
        if (commonMistakes.size > MAX_MISTAKES) add("at most $MAX_MISTAKES common mistakes")
        if (version < 1) add("version must be at least 1")
        if (purpose.length > MAX_PURPOSE) add("purpose must be <= $MAX_PURPOSE characters")
        if (precautions.size > MAX_PRECAUTIONS) add("at most $MAX_PRECAUTIONS precautions")
        if ((changeNote?.length ?: 0) > MAX_CHANGE_NOTE) add("change note must be <= $MAX_CHANGE_NOTE characters")
    }

    /** Problems that block publishing: the draft rules plus a precaution and a demo video. */
    fun publishProblems(): List<String> = draftProblems() + buildList {
        if (precautions.none { it.isNotBlank() }) add("at least one precaution is required")
        if (demoVideoPath.isNullOrBlank()) add("a demo video is required")
        if (feedbackMode == FeedbackMode.LIVE && referencePath.isNullOrBlank()) {
            add("live feedback needs an approved pose reference")
        }
        if (needsAiReview) add(AI_REVIEW_PROBLEM)
    }

    companion object {
        const val MAX_TITLE = 80
        const val MAX_INSTRUCTIONS = 12
        const val MAX_MISTAKES = 8
        const val MAX_PRECAUTIONS = 10
        const val MAX_PURPOSE = 500
        const val MAX_GOAL = 60
        const val MAX_STEP = 300
        const val MAX_CHANGE_NOTE = 200
        const val AI_REVIEW_PROBLEM = "confirm you have reviewed the AI-drafted text"
    }
}

/**
 * The line patients see on an exercise drafted with the AI copilot (spec 002 FR-015):
 * "Drafted with AI assistance, reviewed by @physio_amy on 12 Mar 2026". Null for other exercises.
 */
fun aiAttributionText(e: Exercise, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String? {
    val reviewedAt = e.aiReviewedAt ?: return null
    if (!e.aiAssisted || reviewedAt <= 0L) return null
    val date = java.time.Instant.ofEpochMilli(reviewedAt).atZone(zone).toLocalDate()
    val month = date.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
    val who = if (e.authorUsername.isNotBlank()) "@${e.authorUsername}" else "the physiotherapist"
    return "Drafted with AI assistance, reviewed by $who on ${date.dayOfMonth} $month ${date.year}"
}
