package com.example.physiolens.core.telemetry

import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.every
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Crash reports carry no custom keys, logs or messages with health fields (FR-062, constitution II). */
class CrashReportingPrivacyTest {
    private val analytics = mockk<FirebaseAnalytics>(relaxed = true)
    private val crashlytics = mockk<FirebaseCrashlytics>(relaxed = true)
    private val telemetry = FirebaseTelemetry(analytics, crashlytics)

    private val healthMessage = "Pain level 8 saved with note 'knee surgery, ACL' for exercise ex-77 reps 12"

    @Test
    fun recordedExceptionDropsTheOriginalMessageAndCause() {
        val captured = slot<Throwable>()
        every { crashlytics.recordException(capture(captured)) } returns Unit

        val error = IllegalStateException(healthMessage, RuntimeException("note: $healthMessage"))
        telemetry.recordError(error, "saveSession")

        val sent = captured.captured
        assertFalse(sent.message.orEmpty().contains("Pain", ignoreCase = true))
        assertFalse(sent.message.orEmpty().contains("knee"))
        assertTrue(sent.message.orEmpty().contains("java.lang.IllegalStateException"))
        assertNull(sent.cause)
    }

    @Test
    fun stackTraceIsKeptForDebugging() {
        val captured = slot<Throwable>()
        every { crashlytics.recordException(capture(captured)) } returns Unit
        val error = IllegalArgumentException(healthMessage)
        telemetry.recordError(error, "saveSession")
        assertEquals(error.stackTrace.toList(), captured.captured.stackTrace.toList())
    }

    @Test
    fun onlyTheWhereKeyAndAFixedLogLineAreWritten() {
        val keys = mutableListOf<String>()
        val logs = mutableListOf<String>()
        every { crashlytics.setCustomKey(capture(keys), any<String>()) } returns Unit
        every { crashlytics.log(capture(logs)) } returns Unit

        telemetry.recordError(RuntimeException(healthMessage), "preparePracticeItem")

        assertEquals(listOf("last_error_where"), keys)
        assertEquals(listOf("Handled error in preparePracticeItem"), logs)
    }

    @Test
    fun aWhereLabelThatIsNotAnIdentifierIsReplaced() {
        val logs = mutableListOf<String>()
        every { crashlytics.log(capture(logs)) } returns Unit

        telemetry.recordError(RuntimeException("x"), "Pain 9 after knee note")

        assertEquals(listOf("Handled error in unknown"), logs)
        verify(exactly = 0) { crashlytics.setCustomKey("last_error_where", "Pain 9 after knee note") }
    }

    @Test
    fun onlyTheUserIdIsAttachedToReports() {
        telemetry.setUserId("uid-1")
        verify(exactly = 1) { crashlytics.setUserId("uid-1") }
        verify(exactly = 0) { crashlytics.setCustomKey(any<String>(), any<String>()) }
    }

    @Test
    fun scrubbingKeepsTheTypeNameOfNestedFailures() {
        val scrubbed = TelemetryPrivacy.scrub(java.io.IOException(healthMessage))
        assertTrue(scrubbed is TelemetryPrivacy.ScrubbedException)
        assertTrue(scrubbed.message!!.endsWith("java.io.IOException"))
    }

    @Test
    fun analyticsEventWithForbiddenNameIsNeverSent() {
        telemetry.logEvent("pain_logged", mapOf("level" to 7))
        verify(exactly = 0) { analytics.logEvent(any(), any()) }
    }
}
