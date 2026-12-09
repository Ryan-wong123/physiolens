package com.example.physiolens.therapist

/**
 * What a patient can choose to share with a linked therapist (spec FR-102, data-model.md
 * `Link.sharedCategories`). Nothing is shared unless the patient turns it on.
 */
enum class ShareCategory(val wire: String, val label: String, val explanation: String) {
    ADHERENCE("adherence", "Adherence", "Which days you planned and completed, and your streak."),
    PAIN_TREND("painTrend", "Pain trend", "The pain levels you record over time. Your notes are never shared."),
    FORM_QUALITY("formQuality", "Form quality", "The share of reps with good form each day."),
    SESSION_HISTORY("sessionHistory", "Session history", "Which exercises you did and how many reps.")
}

/** The four sharing switches. The default is everything off. */
data class SharedCategories(
    val adherence: Boolean = false,
    val painTrend: Boolean = false,
    val formQuality: Boolean = false,
    val sessionHistory: Boolean = false
) {
    operator fun get(category: ShareCategory): Boolean = when (category) {
        ShareCategory.ADHERENCE -> adherence
        ShareCategory.PAIN_TREND -> painTrend
        ShareCategory.FORM_QUALITY -> formQuality
        ShareCategory.SESSION_HISTORY -> sessionHistory
    }

    fun with(category: ShareCategory, on: Boolean): SharedCategories = when (category) {
        ShareCategory.ADHERENCE -> copy(adherence = on)
        ShareCategory.PAIN_TREND -> copy(painTrend = on)
        ShareCategory.FORM_QUALITY -> copy(formQuality = on)
        ShareCategory.SESSION_HISTORY -> copy(sessionHistory = on)
    }

    val any: Boolean get() = ShareCategory.entries.any { get(it) }

    /** Turning off the last category also turns AI-assisted notes off (spec 002 data-model.md). */
    fun allowsAiNotes(requested: Boolean): Boolean = requested && any

    fun toMap(): Map<String, Boolean> = ShareCategory.entries.associate { it.wire to get(it) }
}

enum class LinkStatus(val wire: String) {
    ACTIVE("active"), ENDED("ended");

    companion object {
        fun fromWire(v: String?): LinkStatus = entries.firstOrNull { it.wire == v } ?: ENDED
    }
}

/** The therapist's pointer to the patient's current assignment (the link carries it; enrollments are private). */
data class AssignmentInfo(
    val enrollmentId: String,
    val programId: String,
    val programTitle: String,
    val startDate: String,
    val status: String,
    val assignmentVersion: Int,
    val note: String?
) {
    val isOpen: Boolean get() = status == "active" || status == "paused"
}

/** `therapistLinks/{therapistUid}_{patientUid}` (data-model.md Link). */
data class TherapistLink(
    val id: String,
    val therapistUid: String,
    val patientUid: String,
    val status: LinkStatus,
    val shared: SharedCategories,
    val alertsOptIn: Boolean,
    val therapistUsername: String?,
    val patientUsername: String?,
    val createdAt: Long,
    val assignment: AssignmentInfo? = null,
    /** The patient lets the therapist use AI on the shared categories (spec 002 FR-026); off by default. */
    val aiNotesAllowed: Boolean = false
) {
    val isActive: Boolean get() = status == LinkStatus.ACTIVE
}

/** What the accept screen shows about a code before the patient commits. */
data class InvitePreview(val code: String, val therapistUsername: String?)

data class AdherenceSummary(val plannedDays: Int, val completedDays: Int, val streak: Int)
data class PainPoint(val date: String, val level: Int)
data class FormPoint(val date: String, val goodRepRate: Double)
/** [mode], [durationSec] and [romDegrees] are null in a summary made before they were included. */
data class SessionRow(
    val date: String, val exerciseId: String, val repsGood: Int, val repsTotal: Int,
    val mode: String? = null, val durationSec: Int? = null, val romDegrees: Double? = null,
    /** The camera session's breakdown over time, when the patient's phone recorded one (T197). */
    val segments: List<com.example.physiolens.exercise.TimelineSegment>? = null,
    val cues: List<com.example.physiolens.exercise.TimelineCue>? = null,
    /** Where the patient logged pain in the session; only present when the patient shares the pain trend too (T199). */
    val pain: List<com.example.physiolens.exercise.PainEvent>? = null,
    /** The time of day the session started, "14:30", in the patient's own time zone (T200); null in older summaries. */
    val time: String? = null
)

/**
 * What a therapist sees of a patient: only the categories the patient shares. A null field means
 * "not shared" (or nothing to show yet), never a value the patient did not agree to.
 */
data class PatientSummary(
    val adherence: AdherenceSummary? = null,
    val painTrend: List<PainPoint>? = null,
    val formQuality: List<FormPoint>? = null,
    val recentSessions: List<SessionRow>? = null,
    val updatedAt: Long = 0
)

/** One per-patient change to a copy of the program (the function checks the same limits). */
sealed interface Adjustment {
    data class Item(
        val week: Int, val day: Int, val exerciseId: String,
        val sets: Int? = null, val reps: Int? = null, val holdSeconds: Int? = null, val restSeconds: Int? = null
    ) : Adjustment

    data class RestDays(val week: Int, val restDays: List<Int>) : Adjustment

    fun toMap(): Map<String, Any> = when (this) {
        is Item -> buildMap {
            put("week", week); put("day", day); put("exerciseId", exerciseId)
            sets?.let { put("sets", it) }; reps?.let { put("reps", it) }
            holdSeconds?.let { put("holdSeconds", it) }; restSeconds?.let { put("restSeconds", it) }
        }
        is RestDays -> mapOf("week" to week, "restDays" to restDays)
    }
}

/** Codes a therapist creates: 8 characters without 0, O, 1, I or L (the same alphabet as the function). */
object LinkCodes {
    const val LENGTH = 8
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /** Upper-cases and drops spaces and dashes; null when the result is not a well-formed code. */
    fun normalise(text: String?): String? {
        val code = text.orEmpty().filter { !it.isWhitespace() && it != '-' }.uppercase()
        return code.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }

    /** Reads a code out of what a QR holds (`physiolens-link:CODE`, a link ending in the code, or the bare code). */
    fun fromScanned(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        return normalise(text.substringAfterLast(':').substringAfterLast('/'))
    }

    /** What the QR shows. */
    fun qrText(code: String): String = "physiolens-link:$code"

    /** "ABCD-2345" for reading aloud. */
    fun display(code: String): String = if (code.length == LENGTH) "${code.take(4)}-${code.drop(4)}" else code
}

@Suppress("UNCHECKED_CAST")
object LinkMapper {
    private fun int(v: Any?): Int? = (v as? Number)?.toInt()
    private fun long(v: Any?): Long? = (v as? Number)?.toLong()

    fun shared(m: Any?): SharedCategories {
        val map = m as? Map<String, Any?> ?: return SharedCategories()
        return SharedCategories(
            adherence = map["adherence"] == true, painTrend = map["painTrend"] == true,
            formQuality = map["formQuality"] == true, sessionHistory = map["sessionHistory"] == true
        )
    }

    fun link(id: String, m: Map<String, Any?>): TherapistLink? {
        val therapistUid = m["therapistUid"] as? String ?: return null
        val patientUid = m["patientUid"] as? String ?: return null
        val a = m["assignment"] as? Map<String, Any?>
        val assignment = a?.let {
            AssignmentInfo(
                enrollmentId = it["enrollmentId"] as? String ?: return@let null,
                programId = it["programId"] as? String ?: "",
                programTitle = it["programTitle"] as? String ?: "",
                startDate = it["startDate"] as? String ?: "",
                status = it["status"] as? String ?: "active",
                assignmentVersion = int(it["assignmentVersion"]) ?: 1,
                note = it["note"] as? String
            )
        }
        return TherapistLink(
            id = id, therapistUid = therapistUid, patientUid = patientUid,
            status = LinkStatus.fromWire(m["status"] as? String), shared = shared(m["sharedCategories"]),
            alertsOptIn = m["alertsOptIn"] == true,
            therapistUsername = m["therapistUsername"] as? String, patientUsername = m["patientUsername"] as? String,
            createdAt = long(m["createdAt"]) ?: 0L, assignment = assignment,
            aiNotesAllowed = m["aiNotesAllowed"] == true
        )
    }

    fun summary(m: Map<String, Any?>): PatientSummary {
        val list = { key: String -> (m[key] as? List<Map<String, Any?>>) }
        return PatientSummary(
            adherence = (m["adherence"] as? Map<String, Any?>)?.let {
                AdherenceSummary(int(it["plannedDays"]) ?: 0, int(it["completedDays"]) ?: 0, int(it["streak"]) ?: 0)
            },
            painTrend = list("painTrend")?.mapNotNull { r ->
                PainPoint(r["date"] as? String ?: return@mapNotNull null, int(r["level"]) ?: return@mapNotNull null)
            },
            formQuality = list("formQuality")?.mapNotNull { r ->
                FormPoint(r["date"] as? String ?: return@mapNotNull null, (r["goodRepRate"] as? Number)?.toDouble() ?: return@mapNotNull null)
            },
            recentSessions = list("recentSessions")?.mapNotNull { r ->
                SessionRow(
                    r["date"] as? String ?: return@mapNotNull null, r["exerciseId"] as? String ?: return@mapNotNull null,
                    int(r["repsGood"]) ?: 0, int(r["repsTotal"]) ?: 0,
                    r["mode"] as? String, int(r["durationSec"]), (r["romDegrees"] as? Number)?.toDouble(),
                    com.example.physiolens.exercise.TimelineBuilder.segmentsFromList(r["segments"] as? List<*>).takeIf { it.isNotEmpty() },
                    com.example.physiolens.exercise.TimelineBuilder.cuesFromList(r["cues"] as? List<*>).takeIf { it.isNotEmpty() },
                    (r["pain"] as? List<*>).orEmpty().mapNotNull { e ->
                        val m = e as? Map<*, *> ?: return@mapNotNull null
                        com.example.physiolens.exercise.PainEvent(
                            (m["atRep"] as? Number)?.toInt() ?: return@mapNotNull null,
                            (m["level"] as? Number)?.toInt() ?: return@mapNotNull null
                        )
                    }.takeIf { it.isNotEmpty() },
                    time = r["time"] as? String
                )
            },
            updatedAt = long(m["updatedAt"]) ?: 0L
        )
    }
}

/** The plain-language explanation shown with the AI-assisted notes switch (spec 002 FR-027). */
object AiNotesConsent {
    const val LABEL = "AI-assisted notes"
    const val EXPLANATION =
        "Your physiotherapist may use AI to draft progress notes from the totals and trends you share above " +
            "(never your name or notes); it runs on the app's own cloud service, which does not keep or learn from them, " +
            "and your physiotherapist checks every note."
    const val NEEDS_SHARING = "Turn on something to share first."
}
