package com.example.physiolens.exercise

/** How often camera frames are sent to the pose model. */
enum class InferenceLevel(val minIntervalMs: Long) {
    FULL(0L),
    REDUCED(150L),
    LOW(300L)
}

/** A change the screen should tell the user about. */
sealed interface GovernorNotice {
    /** Feedback was slowed down to keep the phone responsive. */
    data object Slowed : GovernorNotice

    /** Even the lowest rate cannot keep up; suggest the timer-only mode. */
    data object SuggestTimerMode : GovernorNotice

    /** The phone caught up and full-rate feedback is back. */
    data object Restored : GovernorNotice
}

/**
 * Keeps the live screen responsive on slower phones by lowering the inference rate instead of
 * freezing (plan risk "low-end devices"; tasks T045). It watches the time each pose detection
 * takes: when the average is too slow, it steps down a level and says so once; when detection is
 * comfortably fast again for a while, it steps back up. Frames arriving faster than the current
 * level allows are skipped ([shouldProcess]).
 *
 * Baseline measured on a mid-range phone (progress.md T003): about 80 ms per detection, 10 per
 * second. The thresholds keep that phone at [InferenceLevel.FULL].
 */
class PerformanceGovernor(
    gpuAvailable: Boolean,
    private val slowLatencyMs: Double = 180.0,
    private val fastLatencyMs: Double = 100.0,
    private val hopelessLatencyMs: Double = 600.0,
    private val sustainMs: Long = 3_000L,
    private val smoothing: Double = 0.2
) {
    /** Without a GPU delegate the CPU path is slower; start one level down. */
    var level: InferenceLevel = if (gpuAvailable) InferenceLevel.FULL else InferenceLevel.REDUCED
        private set

    var averageLatencyMs: Double? = null
        private set

    private var lastProcessedMs: Long? = null
    private var slowSinceMs: Long? = null
    private var fastSinceMs: Long? = null
    private var hopelessSinceMs: Long? = null
    private var suggestedTimer = false
    private var announcedSlow = false

    /** True when a frame arriving at [tMs] should be analysed at the current level. */
    fun shouldProcess(tMs: Long): Boolean {
        val last = lastProcessedMs
        if (last != null && tMs - last < level.minIntervalMs) return false
        lastProcessedMs = tMs
        return true
    }

    /** Records how long the detection of the frame at [tMs] took; returns a notice when the level changes. */
    fun onDetection(tMs: Long, latencyMs: Long): GovernorNotice? {
        val avg = averageLatencyMs?.let { it + smoothing * (latencyMs - it) } ?: latencyMs.toDouble()
        averageLatencyMs = avg

        if (avg > hopelessLatencyMs && level == InferenceLevel.LOW) {
            val since = hopelessSinceMs ?: tMs.also { hopelessSinceMs = it }
            if (!suggestedTimer && tMs - since >= sustainMs) {
                suggestedTimer = true
                return GovernorNotice.SuggestTimerMode
            }
        } else {
            hopelessSinceMs = null
        }

        if (avg > slowLatencyMs) {
            fastSinceMs = null
            val since = slowSinceMs ?: tMs.also { slowSinceMs = it }
            if (tMs - since >= sustainMs && level != InferenceLevel.LOW) {
                level = InferenceLevel.entries[level.ordinal + 1]
                slowSinceMs = null
                if (!announcedSlow) {
                    announcedSlow = true
                    return GovernorNotice.Slowed
                }
            }
        } else if (avg < fastLatencyMs) {
            slowSinceMs = null
            val since = fastSinceMs ?: tMs.also { fastSinceMs = it }
            if (tMs - since >= sustainMs && level != InferenceLevel.FULL) {
                level = InferenceLevel.entries[level.ordinal - 1]
                fastSinceMs = null
                if (level == InferenceLevel.FULL && announcedSlow) {
                    announcedSlow = false
                    return GovernorNotice.Restored
                }
            }
        } else {
            slowSinceMs = null
            fastSinceMs = null
        }
        return null
    }

    companion object {
        const val MSG_SLOWED = "Feedback slowed to keep your phone responsive"
        const val MSG_TIMER = "Live feedback is slow here. Try timer mode."
    }
}
