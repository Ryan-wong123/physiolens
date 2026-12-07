package com.example.physiolens.core.telemetry

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UncaughtCrashScrubberTest {
    private val original = Thread.getDefaultUncaughtExceptionHandler()

    @After
    fun restore() = Thread.setDefaultUncaughtExceptionHandler(original)

    @Test
    fun forwardsTypeAndStackButNotMessageOrCause() {
        var seen: Throwable? = null
        val scrubber = UncaughtCrashScrubber { _, e -> seen = e }
        val failure = IllegalStateException("pain level 9 in left knee", RuntimeException("note: surgery"))
        scrubber.uncaughtException(Thread.currentThread(), failure)

        val got = seen!!
        assertTrue(got is TelemetryPrivacy.ScrubbedException)
        assertTrue(got.message!!.contains("IllegalStateException"))
        assertFalse(got.message!!.contains("knee"))
        assertNull(got.cause)
        assertEquals(failure.stackTrace.toList(), got.stackTrace.toList())
    }

    @Test
    fun worksWithNoNextHandler() {
        UncaughtCrashScrubber(null).uncaughtException(Thread.currentThread(), RuntimeException("x"))
    }

    @Test
    fun installWrapsOnceAndKeepsTheOriginalBehind() {
        var seen: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, e -> seen = e }
        UncaughtCrashScrubber.install()
        UncaughtCrashScrubber.install()
        val h = Thread.getDefaultUncaughtExceptionHandler()
        assertTrue(h is UncaughtCrashScrubber)
        h!!.uncaughtException(Thread.currentThread(), RuntimeException("secret text"))
        assertFalse(seen!!.message!!.contains("secret"))
    }
}
