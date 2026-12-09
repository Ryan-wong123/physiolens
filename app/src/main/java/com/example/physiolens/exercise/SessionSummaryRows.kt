package com.example.physiolens.exercise

import com.example.physiolens.safety.PainStopFlow
import kotlin.math.roundToInt

/** What the summary shows, worked out from the saved record. */
data class SummaryRows(
    val headline: String,
    val rows: List<Pair<String, String>>,
    val savedNote: String,
    val painNote: String?
) {
    companion object {
        fun from(saved: SavedSession): SummaryRows {
            val r = saved.record
            val rows = buildList {
                add("Reps" to "${r.repsTotal}")
                if (r.mode == SessionMode.LIVE) add("Good form" to "${r.repsGood} of ${r.repsTotal}")
                add("Time" to TimerSession.format(r.durationMs))
                r.romDegrees?.let { add("Range of motion" to "${it.roundToInt()}°") }
                if (r.mode != SessionMode.LIVE) add("Mode" to if (r.mode == SessionMode.TIMER) "Timer" else "Logged afterwards")
            }
            val headline = when {
                saved.endedByPain -> "Session stopped"
                r.repsTotal == 0 -> "Session saved"
                else -> "Nice work"
            }
            val maxPain = r.painEvents.maxOfOrNull { it.level }
            val painNote = when {
                maxPain == null -> null
                PainStopFlow.isSevere(maxPain) || saved.endedByPain ->
                    "You reported pain. If it is severe or does not settle, contact a healthcare professional."
                else -> "You reported pain at level $maxPain. Take it easy and stop if it gets worse."
            }
            val savedNote = when {
                SeedExerciseIndex.isDemoId(r.exerciseId) -> "Demo exercise: saved on this phone only, not uploaded."
                saved.synced -> "Saved to your account"
                else -> "Saved on this phone. It will sync when you are online."
            }
            return SummaryRows(headline, rows, savedNote, painNote)
        }
    }
}
