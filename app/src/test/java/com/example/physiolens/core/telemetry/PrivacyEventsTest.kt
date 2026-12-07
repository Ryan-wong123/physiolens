package com.example.physiolens.core.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Analytics must carry no pain, notes, conditions or exercise-session details (FR-062, constitution II). */
class PrivacyEventsTest {

    /** Health-related keys that must be dropped, however they are spelled. */
    private val forbiddenKeys = listOf(
        "pain", "pain_level", "PainScore", "note", "notes", "session_note", "condition", "diagnosis",
        "injury", "surgery_type", "symptoms", "medication", "reps", "rep_count", "form_score", "formScore",
        "rom_degrees", "romDegrees", "exercise_id", "exerciseId", "session_id", "sessionId",
        "enrollment_id", "program_id", "body_area", "therapist_uid", "patient_uid", "comment",
        "message", "email", "phone", "licence_ref"
    )

    @Test
    fun everyForbiddenKeyIsDropped() {
        forbiddenKeys.forEach { key ->
            assertTrue("$key should be forbidden", TelemetryPrivacy.isForbidden(key))
            assertEquals(emptyMap<String, Any?>(), TelemetryPrivacy.sanitizeParams(mapOf(key to 3)))
        }
    }

    @Test
    fun harmlessKeysSurvive() {
        val params = mapOf("method" to "email", "mode" to "live", "duration_s" to 42, "visibility" to "public")
        assertEquals(params, TelemetryPrivacy.sanitizeParams(params))
    }

    @Test
    fun mixedParamsKeepOnlyTheSafeOnes() {
        val out = TelemetryPrivacy.sanitizeParams(mapOf("method" to "google", "pain_level" to 7, "mode" to "timer"))
        assertEquals(mapOf("method" to "google", "mode" to "timer"), out)
    }

    @Test
    fun nestedValuesAreDropped() {
        val out = TelemetryPrivacy.sanitizeParams(
            mapOf("extra" to mapOf("pain" to 5), "list" to listOf(1, 2), "ok" to 1)
        )
        assertEquals(mapOf("ok" to 1), out)
    }

    @Test
    fun forbiddenEventNamesAreRejected() {
        assertFalse(TelemetryPrivacy.isSafeEventName("pain_logged"))
        assertFalse(TelemetryPrivacy.isSafeEventName("session_note_added"))
        assertFalse(TelemetryPrivacy.isSafeEventName("bad name"))
        assertFalse(TelemetryPrivacy.isSafeEventName(""))
        assertTrue(TelemetryPrivacy.isSafeEventName("sign_up"))
    }

    @Test
    fun everyDeclaredEventAndParameterNameIsClean() {
        val constants = AnalyticsEvents::class.java.declaredFields
            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.isAccessible = true; it.get(null) as String }
        assertTrue(constants.isNotEmpty())
        constants.forEach { assertFalse("$it is a forbidden telemetry name", TelemetryPrivacy.isForbidden(it)) }
        constants.filter { it.contains('_') && it.all { c -> c.isLowerCase() || c == '_' } && !it.startsWith("param") }
            .forEach { assertTrue(it, TelemetryPrivacy.isSafeEventName(it)) }
    }
}
