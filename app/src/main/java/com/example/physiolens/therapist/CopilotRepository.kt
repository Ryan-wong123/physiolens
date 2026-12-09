package com.example.physiolens.therapist

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/**
 * The therapist AI copilot (specs/002-therapist-copilot; contracts/copilot-functions.md).
 * All AI requests go through the app's Cloud Functions: no AI credential is in the app (FR-030).
 * Nothing here keeps or logs the notes or the drafts (FR-033).
 */

/** The four exercise text sections the copilot can draft (data-model.md "Exercise text request and draft"). */
enum class CopilotSection(val wire: String, val label: String) {
    PURPOSE("purpose", "Purpose"),
    INSTRUCTIONS("instructions", "Steps"),
    COMMON_MISTAKES("commonMistakes", "Common mistakes"),
    PRECAUTIONS("precautions", "Precautions");

    companion object {
        fun fromWire(value: String?): CopilotSection? = entries.firstOrNull { it.wire == value }
    }
}

/** What the therapist asks for. [sections] defaults to all four. */
data class ExerciseTextRequest(
    val title: String,
    val bodyArea: String,
    val goal: String,
    val notes: String,
    val sections: Set<CopilotSection> = CopilotSection.entries.toSet()
)

/**
 * A draft from `draftExerciseText`. A section is null when it was not requested or was
 * withheld by the safety check (listed in [withheld]); a withheld section is never filled in.
 */
data class ExerciseTextDraft(
    val purpose: String? = null,
    val instructions: List<String>? = null,
    val commonMistakes: List<String>? = null,
    val precautions: List<String>? = null,
    val withheld: Set<CopilotSection> = emptySet(),
    val precautionAdded: Boolean = false,
    val model: String = ""
) {
    /** Sections that came back with text. */
    val drafted: Set<CopilotSection>
        get() = buildSet {
            if (!purpose.isNullOrBlank()) add(CopilotSection.PURPOSE)
            if (!instructions.isNullOrEmpty()) add(CopilotSection.INSTRUCTIONS)
            if (!commonMistakes.isNullOrEmpty()) add(CopilotSection.COMMON_MISTAKES)
            if (!precautions.isNullOrEmpty()) add(CopilotSection.PRECAUTIONS)
        }
}

/** One section of a progress note: a shared category and what the figures show. */
data class NoteSection(val category: ShareCategory, val text: String)

/**
 * A progress note from `draftProgressNote` (spec 002 US2). Never stored (FR-025): it lives only in
 * the screen's state. [withheld] names parts removed by the safety or figure check
 * ("summary", a category's wire name, or "pointsToDiscuss").
 */
data class ProgressNoteDraft(
    val summary: String,
    val sections: List<NoteSection>,
    val pointsToDiscuss: List<String>,
    val covered: List<ShareCategory>,
    val from: String,
    val to: String,
    val withheld: Set<String> = emptySet(),
    val model: String = ""
) {
    /** The note as plain text for the editor, copying and sharing. */
    fun asText(): String = buildString {
        append("Progress note, ${noteDate(from)} to ${noteDate(to)}\n")
        append("Covers: ${covered.joinToString(", ") { it.label }}\n")
        if (summary.isNotBlank()) append("\n$summary\n")
        sections.forEach { append("\n${it.category.label}\n${it.text}\n") }
        if (pointsToDiscuss.isNotEmpty()) {
            append("\nPoints to discuss\n")
            pointsToDiscuss.forEach { append("• $it\n") }
        }
    }.trimEnd()

    companion object {
        /** "10 Nov 2026" from "2026-11-10"; the text as it is when it is not a date. */
        fun noteDate(iso: String): String = runCatching {
            val d = java.time.LocalDate.parse(iso)
            "${d.dayOfMonth} ${d.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)} ${d.year}"
        }.getOrDefault(iso)
    }
}

/** The reasons the copilot functions report (contracts/copilot-functions.md "App error messages"). */
enum class CopilotError {
    LIMIT_REACHED, UNAVAILABLE, PERSONAL_DETAILS, AI_NOT_ALLOWED, NOTHING_SHARED, NO_ACCESS, NOT_VERIFIED, INVALID;

    companion object {
        /** Maps a server reason (HttpsError details.reason) to an error; unknown reasons are UNAVAILABLE. */
        fun fromReason(reason: String?): CopilotError = when (reason) {
            "limit-reached" -> LIMIT_REACHED
            "model-timeout", "model-error", "bad-model-output" -> UNAVAILABLE
            "personal-details" -> PERSONAL_DETAILS
            "ai-not-allowed" -> AI_NOT_ALLOWED
            "nothing-shared", "nothing-to-summarise" -> NOTHING_SHARED
            "access-ended", "no-link" -> NO_ACCESS
            "not-verified" -> NOT_VERIFIED
            "invalid-input" -> INVALID
            else -> UNAVAILABLE
        }
    }
}

sealed interface CopilotResult<out T> {
    data class Ok<T>(val value: T) : CopilotResult<T>

    /** [resetsAt] (ms) is set for [CopilotError.LIMIT_REACHED]. */
    data class Error(val error: CopilotError, val resetsAt: Long? = null) : CopilotResult<Nothing>
}

/** A refused or failed call, with the server's reason when it gave one. */
class CopilotBackendException(val reason: String?, val resetsAt: Long? = null, cause: Throwable? = null) :
    Exception(reason ?: "copilot call failed", cause)

/** Calls a copilot Cloud Function. Throws [CopilotBackendException] on any failure. */
interface CopilotBackend {
    suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?>
}

object CopilotMessages {
    const val WITHHELD = "Some parts weren't drafted because they didn't pass the safety check. Please write them yourself."
    const val UNAVAILABLE = "The AI draft isn't available right now. Your text is unchanged; try again or write it yourself."
    const val PERSONAL_DETAILS = "Remove contact details from your notes. Notes for exercise drafts must not include patient information."
    const val AI_NOT_ALLOWED = "This patient hasn't allowed AI-assisted notes."
    const val NOTHING_SHARED = "There's nothing this patient shares to summarise yet."
    const val NO_ACCESS = "You no longer have access to this patient's data."
    const val NOT_VERIFIED = "The AI draft is available to verified physiotherapists."
    const val INVALID = "Check the title and notes, then try again."

    /** The message for [error]; the limit message names the local time the limit resets. */
    fun forError(
        error: CopilotError,
        resetsAt: Long? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): String = when (error) {
        CopilotError.LIMIT_REACHED -> {
            val time = resetsAt?.let {
                DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(Instant.ofEpochMilli(it))
            }
            if (time == null) "You've used today's 50 AI drafts. You can draft again tomorrow."
            else "You've used today's 50 AI drafts. You can draft again after $time."
        }
        CopilotError.UNAVAILABLE -> UNAVAILABLE
        CopilotError.PERSONAL_DETAILS -> PERSONAL_DETAILS
        CopilotError.AI_NOT_ALLOWED -> AI_NOT_ALLOWED
        CopilotError.NOTHING_SHARED -> NOTHING_SHARED
        CopilotError.NO_ACCESS -> NO_ACCESS
        CopilotError.NOT_VERIFIED -> NOT_VERIFIED
        CopilotError.INVALID -> INVALID
    }
}

/** The copilot callables, with typed results. */
@Singleton
class CopilotRepository @Inject constructor(private val backend: CopilotBackend) {

    suspend fun draftExerciseText(request: ExerciseTextRequest): CopilotResult<ExerciseTextDraft> = guard {
        val data = mapOf(
            "title" to request.title.trim(),
            "bodyArea" to request.bodyArea,
            "goal" to request.goal.trim(),
            "notes" to request.notes.trim(),
            "sections" to CopilotSection.entries.filter { it in request.sections }.map { it.wire }
        )
        val out = backend.call(DRAFT_EXERCISE_TEXT, data)
        parseExerciseDraft(out)?.let { CopilotResult.Ok(it) } ?: CopilotResult.Error(CopilotError.UNAVAILABLE)
    }

    /** Drafts a 30-day progress note for a linked patient who allows AI-assisted notes (spec 002 FR-020). */
    suspend fun draftProgressNote(linkId: String): CopilotResult<ProgressNoteDraft> = guard {
        val out = backend.call(DRAFT_PROGRESS_NOTE, mapOf("linkId" to linkId))
        parseProgressNote(out)?.let { CopilotResult.Ok(it) } ?: CopilotResult.Error(CopilotError.UNAVAILABLE)
    }

    private inline fun <T> guard(block: () -> CopilotResult<T>): CopilotResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: CopilotBackendException) {
        CopilotResult.Error(CopilotError.fromReason(e.reason), e.resetsAt)
    } catch (e: Exception) {
        CopilotResult.Error(CopilotError.UNAVAILABLE)
    }

    companion object {
        const val DRAFT_EXERCISE_TEXT = "draftExerciseText"
        const val DRAFT_PROGRESS_NOTE = "draftProgressNote"

        private fun category(wire: Any?): ShareCategory? = ShareCategory.entries.firstOrNull { it.wire == wire }

        /** Reads a `draftProgressNote` response; null when it is not the expected shape or covers nothing. */
        fun parseProgressNote(m: Map<String, Any?>): ProgressNoteDraft? {
            val covered = (m["coveredCategories"] as? List<*>).orEmpty().mapNotNull(::category)
            if (covered.isEmpty()) return null
            val sections = (m["sections"] as? List<*>).orEmpty().mapNotNull { raw ->
                val s = raw as? Map<*, *> ?: return@mapNotNull null
                val c = category(s["category"])?.takeIf { it in covered } ?: return@mapNotNull null
                val text = (s["text"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                NoteSection(c, text)
            }
            return ProgressNoteDraft(
                summary = m["summary"] as? String ?: "",
                sections = sections,
                pointsToDiscuss = (m["pointsToDiscuss"] as? List<*>).orEmpty().filterIsInstance<String>().filter { it.isNotBlank() },
                covered = covered,
                from = m["from"] as? String ?: "",
                to = m["to"] as? String ?: "",
                withheld = (m["withheld"] as? List<*>).orEmpty().filterIsInstance<String>().toSet(),
                model = m["model"] as? String ?: ""
            )
        }

        /** Reads a `draftExerciseText` response; null when it is not the expected shape. */
        fun parseExerciseDraft(m: Map<String, Any?>): ExerciseTextDraft? {
            fun list(key: String): List<String>? = (m[key] as? List<*>)?.filterIsInstance<String>()?.filter { it.isNotBlank() }
            val withheld = (m["withheld"] as? List<*>).orEmpty().mapNotNull { CopilotSection.fromWire(it as? String) }.toSet()
            val draft = ExerciseTextDraft(
                purpose = (m["purpose"] as? String)?.takeIf { it.isNotBlank() && CopilotSection.PURPOSE !in withheld },
                instructions = list("instructions")?.takeIf { CopilotSection.INSTRUCTIONS !in withheld },
                commonMistakes = list("commonMistakes")?.takeIf { CopilotSection.COMMON_MISTAKES !in withheld },
                precautions = list("precautions")?.takeIf { CopilotSection.PRECAUTIONS !in withheld },
                withheld = withheld,
                precautionAdded = m["precautionAdded"] as? Boolean ?: false,
                model = m["model"] as? String ?: ""
            )
            return draft.takeIf { it.drafted.isNotEmpty() || it.withheld.isNotEmpty() }
        }
    }
}
