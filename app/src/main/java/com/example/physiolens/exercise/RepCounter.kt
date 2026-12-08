package com.example.physiolens.exercise

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Where the user is within one repetition. */
enum class RepPhase {
    /** Not yet seen in the start position. */
    WAITING_FOR_START,

    /** In the start position, ready for the next repetition. */
    AT_START,

    /** Moving from the start toward the peak. */
    MOVING_TO_PEAK,

    /** At (or beyond) the peak, or holding it. */
    AT_PEAK,

    /** Coming back from the peak toward the start. */
    RETURNING;

    /** True while a repetition is under way (form rules for the rep apply). */
    val inRep: Boolean get() = this == MOVING_TO_PEAK || this == AT_PEAK || this == RETURNING
}

/** One counted repetition. Angles are the smoothed primary angle. */
data class CountedRep(
    val index: Int,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val minAngleDeg: Double,
    val maxAngleDeg: Double
) {
    val durationMs: Long get() = endedAtMs - startedAtMs

    /** Range of motion of this repetition (contract: difference between the extreme angles). */
    val romDeg: Double get() = maxAngleDeg - minAngleDeg
}

/** Something the counter noticed on a sample. */
sealed interface RepEvent {
    data class Counted(val rep: CountedRep) : RepEvent

    /** Back at the start without reaching the peak. */
    data class NotFarEnough(val atMs: Long) : RepEvent

    /** Peak reached and back again faster than [RepModel.minRepDurationMs]; not counted. */
    data class TooFast(val atMs: Long, val durationMs: Long) : RepEvent

    /** Left the peak before [RepModel.holdMs] had passed; not counted. */
    data class HoldTooShort(val atMs: Long, val heldMs: Long) : RepEvent

    /** The required hold time at the peak has just been reached. */
    data class HoldComplete(val atMs: Long) : RepEvent
}

/**
 * Counts repetitions from the primary joint angle (FR-021), per the reference contract:
 * a rep goes from within the tolerance of the start angle to within the tolerance of the peak
 * angle (or beyond it) and back, takes at least the minimum time, and with a hold the peak must
 * be held that long.
 *
 * Works in either direction (peak angle below or above the start angle). The angle is smoothed
 * with a moving average of the last [RepModel.smoothingWindow] valid samples. Pure Kotlin, one
 * instance per session, not thread-safe.
 */
class RepCounter(
    private val model: RepModel,
    /** A gap in samples longer than this clears the smoothing window, so stale angles are not mixed in. */
    private val maxGapMs: Long = 1_500L
) {
    private val span = model.peakAngleDeg - model.startAngleDeg
    private val toleranceFraction = model.toleranceDeg / abs(span)
    private val window = ArrayDeque<Double>()
    private var lastSampleMs: Long? = null

    var phase: RepPhase = RepPhase.WAITING_FOR_START
        private set
    var count: Int = 0
        private set

    /** The latest smoothed angle, or null before any valid sample. */
    var smoothedAngleDeg: Double? = null
        private set

    private var lastAtStartMs = 0L
    private var lastStartAngle = Double.NaN
    private var repStartMs = 0L
    private var peakEnteredMs = 0L
    private var holdSatisfied = false
    private var peakReached = false
    private var repMin = Double.MAX_VALUE
    private var repMax = -Double.MAX_VALUE

    /** How long the current hold has lasted, or 0 when not at the peak. */
    fun holdElapsedMs(nowMs: Long): Long = if (phase == RepPhase.AT_PEAK) nowMs - peakEnteredMs else 0L

    /**
     * Feeds one sample. [angleDeg] null means the joints were not visible: the sample is skipped.
     * Returns what happened on this sample (usually nothing).
     */
    fun onSample(tMs: Long, angleDeg: Double?): List<RepEvent> {
        if (angleDeg == null || angleDeg.isNaN()) return emptyList()
        val previous = lastSampleMs
        if (previous != null && tMs - previous > maxGapMs) window.clear()
        lastSampleMs = tMs
        window.addLast(angleDeg)
        while (window.size > model.smoothingWindow) window.removeFirst()
        val angle = window.average()
        smoothedAngleDeg = angle
        return step(tMs, angle)
    }

    /** Forgets a half-finished repetition (tracking was lost); the count is kept. */
    fun abortCurrentRep() {
        phase = RepPhase.WAITING_FOR_START
        window.clear()
        lastSampleMs = null
        lastStartAngle = Double.NaN
        resetRep()
    }

    private fun step(t: Long, angle: Double): List<RepEvent> {
        val p = (angle - model.startAngleDeg) / span
        val atStart = p <= toleranceFraction
        val atPeak = p >= 1.0 - toleranceFraction
        val events = mutableListOf<RepEvent>()

        if (phase.inRep) {
            repMin = min(repMin, angle)
            repMax = max(repMax, angle)
        }

        when (phase) {
            RepPhase.WAITING_FOR_START -> if (atStart) {
                phase = RepPhase.AT_START
                lastAtStartMs = t
                lastStartAngle = angle
            }

            RepPhase.AT_START -> if (atStart) {
                lastAtStartMs = t
                // Keep the angle farthest from the peak seen while resting: that is where the rep starts.
                if (lastStartAngle.isNaN() || abs(angle - model.peakAngleDeg) > abs(lastStartAngle - model.peakAngleDeg)) {
                    lastStartAngle = angle
                }
            } else {
                phase = RepPhase.MOVING_TO_PEAK
                resetRep()
                repStartMs = lastAtStartMs
                // The rep's range runs from the start position the user rested in.
                repMin = if (lastStartAngle.isNaN()) angle else min(angle, lastStartAngle)
                repMax = if (lastStartAngle.isNaN()) angle else max(angle, lastStartAngle)
                if (atPeak) enterPeak(t, events)
            }

            RepPhase.MOVING_TO_PEAK -> when {
                atPeak -> enterPeak(t, events)
                atStart -> {
                    events += RepEvent.NotFarEnough(t)
                    backAtStart(t)
                }
            }

            RepPhase.AT_PEAK -> {
                if (model.holdMs > 0 && !holdSatisfied && t - peakEnteredMs >= model.holdMs) {
                    holdSatisfied = true
                    events += RepEvent.HoldComplete(t)
                }
                if (!atPeak) {
                    phase = RepPhase.RETURNING
                    if (atStart) finishRep(t, events)
                }
            }

            RepPhase.RETURNING -> when {
                atStart -> finishRep(t, events)
                atPeak -> {
                    // Went back down: with a hold that was not yet complete, the hold restarts.
                    phase = RepPhase.AT_PEAK
                    if (!holdSatisfied) peakEnteredMs = t
                }
            }
        }
        return events
    }

    private fun enterPeak(t: Long, events: MutableList<RepEvent>) {
        phase = RepPhase.AT_PEAK
        peakReached = true
        peakEnteredMs = t
        if (model.holdMs <= 0) {
            holdSatisfied = true
        } else if (t - peakEnteredMs >= model.holdMs) {
            holdSatisfied = true
            events += RepEvent.HoldComplete(t)
        }
    }

    private fun finishRep(t: Long, events: MutableList<RepEvent>) {
        val duration = t - repStartMs
        when {
            !peakReached -> events += RepEvent.NotFarEnough(t)
            !holdSatisfied -> events += RepEvent.HoldTooShort(t, t - peakEnteredMs)
            duration < model.minRepDurationMs -> events += RepEvent.TooFast(t, duration)
            else -> {
                count += 1
                events += RepEvent.Counted(
                    CountedRep(
                        index = count,
                        startedAtMs = repStartMs,
                        endedAtMs = t,
                        minAngleDeg = repMin,
                        maxAngleDeg = repMax
                    )
                )
            }
        }
        backAtStart(t)
    }

    private fun backAtStart(t: Long) {
        phase = RepPhase.AT_START
        lastAtStartMs = t
        lastStartAngle = smoothedAngleDeg ?: Double.NaN
        resetRep()
    }

    private fun resetRep() {
        holdSatisfied = false
        peakReached = false
        repMin = Double.MAX_VALUE
        repMax = -Double.MAX_VALUE
    }
}
