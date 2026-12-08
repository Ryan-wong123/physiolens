package com.example.physiolens.exercise

/**
 * Range of motion for a session (FR-028). Each counted repetition contributes its own range
 * (the difference between the extreme smoothed primary angles during that rep, as the reference
 * contract defines it). The session value saved as `romDegrees` is the largest range reached in
 * a counted repetition, which is what a therapist reads as "how far did they get today".
 */
class RangeOfMotionTracker {

    private val reps = mutableListOf<Double>()

    /** Records a counted repetition. Ranges outside 0..180 degrees are measurement noise and ignored. */
    fun onRep(rep: CountedRep) {
        val rom = rep.romDeg
        if (rom.isFinite() && rom in 0.0..MAX_ROM_DEG) reps += rom
    }

    val repCount: Int get() = reps.size

    /** Largest range in a counted repetition, or null when no repetition was counted. */
    val bestDeg: Double? get() = reps.maxOrNull()

    /** Mean range over counted repetitions, or null when none were counted. */
    val averageDeg: Double? get() = if (reps.isEmpty()) null else reps.average()

    /** The value stored in `Exercise session.romDegrees`, rounded to one decimal place. */
    fun sessionRomDegrees(): Double? = bestDeg?.let { Math.round(it * 10.0) / 10.0 }

    fun reset() = reps.clear()

    companion object {
        const val MAX_ROM_DEG = 180.0
    }
}
