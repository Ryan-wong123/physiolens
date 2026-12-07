package com.example.physiolens.core.telemetry

/**
 * Privacy filter for analytics and crash reports (spec FR-062, constitution II).
 *
 * Health data (pain, notes, conditions, exercise-session details) never leaves
 * the device through telemetry. Events carry ids, counts and enum-like strings
 * only, and crash reports carry the failure's type and stack, never its message.
 */
object TelemetryPrivacy {

    /**
     * Key or event-name fragments that must never appear in telemetry. Matching is
     * case-insensitive and by substring, so `pain_level` and `PainScore` are both caught.
     */
    val FORBIDDEN_FRAGMENTS: List<String> = listOf(
        "pain", "note", "condition", "diagnos", "injur", "surg", "symptom", "medic",
        "rep_count", "reps", "form_score", "formscore", "rom_", "romdegrees",
        "exercise_id", "exerciseid", "session_id", "sessionid", "enrollment", "program_id",
        "body_area", "bodyarea", "therapist", "patient", "comment", "message",
        "email", "phone", "address", "licen"
    )

    /** True when [name] contains a forbidden fragment. */
    fun isForbidden(name: String): Boolean {
        val lower = name.lowercase()
        return FORBIDDEN_FRAGMENTS.any { lower.contains(it) }
    }

    /**
     * Returns [params] without forbidden keys and without values that are not plain
     * numbers, booleans or strings, so nested health data cannot be tucked inside one.
     */
    fun sanitizeParams(params: Map<String, Any?>): Map<String, Any?> =
        params.filter { (key, value) ->
            !isForbidden(key) && (value == null || value is String || value is Number || value is Boolean)
        }

    /** An event is sent only if its name is clean; the caller drops it otherwise. */
    fun isSafeEventName(name: String): Boolean = name.matches(EVENT_NAME) && !isForbidden(name)

    /**
     * A copy of [error] that keeps its type and stack trace but not its message or cause,
     * because messages are free text that can echo user input or document contents.
     */
    fun scrub(error: Throwable): Throwable =
        ScrubbedException("Handled error of type ${error.javaClass.name}").also {
            it.stackTrace = error.stackTrace
        }

    /** The `where` label of a handled error, or a fixed placeholder if it is not a plain identifier. */
    fun safeWhere(where: String): String = if (where.matches(WHERE)) where else "unknown"

    private val EVENT_NAME = Regex("[A-Za-z][A-Za-z0-9_]{0,39}")
    private val WHERE = Regex("[A-Za-z][A-Za-z0-9_.]{0,59}")

    /** Carries only the original exception's type name and stack into Crashlytics. */
    class ScrubbedException(message: String) : RuntimeException(message)
}
