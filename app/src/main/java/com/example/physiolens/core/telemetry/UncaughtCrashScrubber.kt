package com.example.physiolens.core.telemetry

/**
 * Sits in front of the crash reporter's uncaught-exception handler and passes it a scrubbed
 * copy of the failure (type and stack, no message or cause), so health or personal text in an
 * exception message never reaches crash reports (spec FR-062, constitution II).
 */
class UncaughtCrashScrubber(private val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, error: Throwable) {
        val safe = runCatching { TelemetryPrivacy.scrub(error) }.getOrDefault(error)
        next?.uncaughtException(thread, safe)
    }

    companion object {
        /** Wraps the current default handler once; calling it again does nothing. */
        fun install() {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is UncaughtCrashScrubber) return
            Thread.setDefaultUncaughtExceptionHandler(UncaughtCrashScrubber(current))
        }
    }
}
