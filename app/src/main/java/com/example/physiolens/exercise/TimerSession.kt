package com.example.physiolens.exercise

/**
 * Timer-only and manual-log sessions (FR-026, FR-014; T044), without Android so they can be
 * tested. A timer session measures active time (pauses excluded) while the user counts reps
 * with large +/- buttons; a manual log takes reps and minutes typed in afterwards.
 */
class TimerSession {

    var running: Boolean = false
        private set
    var started: Boolean = false
        private set
    var reps: Int = 0
        private set
    private var activeMs = 0L
    private var runningSinceMs: Long? = null
    private val pain = mutableListOf<PainEvent>()

    val painEvents: List<PainEvent> get() = pain.toList()

    fun start(tMs: Long) {
        if (running) return
        started = true
        running = true
        runningSinceMs = tMs
    }

    fun pause(tMs: Long) {
        val since = runningSinceMs ?: return
        activeMs += (tMs - since).coerceAtLeast(0L)
        runningSinceMs = null
        running = false
    }

    fun elapsedMs(tMs: Long): Long = activeMs + (runningSinceMs?.let { (tMs - it).coerceAtLeast(0L) } ?: 0L)

    fun addRep() {
        reps = (reps + 1).coerceAtMost(ExerciseSessionRecord.MAX_REPS)
    }

    fun removeRep() {
        reps = (reps - 1).coerceAtLeast(0)
    }

    fun recordPain(level: Int) {
        pain += PainEvent(atRep = reps, level = level.coerceIn(0, 10))
    }

    /** The record of a finished timer session. Every rep counts as "good form": nobody checked it. */
    fun toRecord(ownerUid: String, exercise: Exercise, wallStartMs: Long, tMs: Long, enrollmentId: String? = null): ExerciseSessionRecord {
        pause(tMs)
        return ExerciseSessionRecord.create(
            ownerUid = ownerUid,
            exerciseId = exercise.id,
            exerciseVersion = exercise.version,
            startedAt = wallStartMs,
            durationMs = activeMs,
            mode = SessionMode.TIMER,
            repsTotal = reps,
            repsGood = 0,
            formScore = 0.0,
            romDegrees = null,
            painEvents = pain,
            enrollmentId = enrollmentId
        )
    }

    companion object {
        /**
         * A session logged afterwards with no camera or timer. [minutes] and [reps] come from the
         * user; form is unknown, so good reps and score are 0 (never claimed).
         */
        fun manualRecord(
            ownerUid: String,
            exercise: Exercise,
            reps: Int,
            minutes: Int,
            doneAtMs: Long,
            painLevel: Int? = null,
            enrollmentId: String? = null
        ): ExerciseSessionRecord {
            val durationMs = minutes.coerceIn(0, 360) * 60_000L
            return ExerciseSessionRecord.create(
                ownerUid = ownerUid,
                exerciseId = exercise.id,
                exerciseVersion = exercise.version,
                startedAt = (doneAtMs - durationMs).coerceAtLeast(1L),
                durationMs = durationMs,
                mode = SessionMode.MANUAL,
                repsTotal = reps,
                repsGood = 0,
                formScore = 0.0,
                romDegrees = null,
                painEvents = painLevel?.let { listOf(PainEvent(atRep = reps, level = it)) }.orEmpty(),
                enrollmentId = enrollmentId
            )
        }

        /** Formats active time as m:ss. */
        fun format(ms: Long): String {
            val total = (ms / 1000).coerceAtLeast(0)
            return "%d:%02d".format(total / 60, total % 60)
        }
    }
}
