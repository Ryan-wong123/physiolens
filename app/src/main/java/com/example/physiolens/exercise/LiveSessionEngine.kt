package com.example.physiolens.exercise

/** The state of a live session as the screen shows it. */
enum class SessionStatus {
    /** Waiting until the required joints have been in view long enough. */
    FRAMING,

    /** Counting repetitions. */
    COUNTING,

    /** Required joints went out of view while counting; counting is paused until they return. */
    TRACKING_LOST,

    /** Paused by the user, a pain report or an interruption (call, app switch). */
    PAUSED,

    ENDED
}

data class LiveSessionState(
    val status: SessionStatus = SessionStatus.FRAMING,
    /** Advice for getting into view; empty when nothing needs saying. */
    val framingMessage: String = "",
    val severalPeople: Boolean = false,
    val repsTotal: Int = 0,
    val repsGood: Int = 0,
    val phase: RepPhase = RepPhase.WAITING_FOR_START,
    val lastCue: FormCue? = null,
    /** Time left in the current hold, or null when the exercise has no hold or the user is not holding. */
    val holdRemainingMs: Long? = null,
    val smoothedAngleDeg: Double? = null,
    /** What to draw over the camera: the followed person's joints and any that break a rule; null when nobody is in view. */
    val overlay: PoseOverlay? = null
)

/** What happened on a frame that the screen or audio may announce. */
sealed interface SessionEvent {
    data object ReadyToCount : SessionEvent
    data class RepCounted(val total: Int, val good: Int, val goodForm: Boolean) : SessionEvent
    data class Cue(val cue: FormCue) : SessionEvent
    data class TrackingLost(val message: String) : SessionEvent
    data object TrackingResumed : SessionEvent
    data object HoldComplete : SessionEvent
    data object NotFarEnough : SessionEvent
    data object TooFast : SessionEvent
    data object HoldTooShort : SessionEvent
}

/** The numbers saved for a session (data-model.md, Exercise session). */
data class SessionSummary(
    val repsTotal: Int,
    val repsGood: Int,
    /** Good-form share 0..1; 0 when no repetition was counted. */
    val formScore: Double,
    val activeDurationMs: Long,
    val romDegrees: Double?,
    val averageRomDegrees: Double?,
    /** The reps grouped over time and the cues shown (T197). */
    val timeline: SessionTimeline = SessionTimeline.EMPTY
)

/**
 * The live session logic, free of Android so it can be tested with recorded landmarks:
 * framing gate (FR-020), rep counting (FR-021), form cues and good-form reps (FR-022, FR-023),
 * pause on lost tracking (US1 scenario 4), range of motion (FR-028) and pauses for
 * interruptions and pain (T046, US3). Feed it one frame of detected people at a time.
 */
class LiveSessionEngine(
    private val reference: ExerciseReference,
    private val readyHoldMs: Long = 1_000L,
    private val lostGraceMs: Long = 700L,
    private val resumeHoldMs: Long = 500L,
    visibilityThreshold: Float = PoseSample.DEFAULT_VISIBILITY
) {
    private val model = reference.repModel
    private val framing = FramingChecker(reference.framing.requiredJoints, visibilityThreshold)
    private val counter = RepCounter(model)
    private val evaluator = FormRuleEvaluator(
        rules = reference.formRules,
        stopRules = reference.stopRules,
        primaryJoints = model.primaryJoints,
        visibilityThreshold = visibilityThreshold
    )
    private val rom = RangeOfMotionTracker()
    private val threshold = visibilityThreshold

    private var mirrored = model.side == BodySide.RIGHT && model.primaryJoints.all { it.name.startsWith("LEFT_") }
    private var sideLocked = model.side != BodySide.EITHER

    var state: LiveSessionState = LiveSessionState()
        private set

    private var statusBeforePause = SessionStatus.FRAMING
    private var firstFrameMs: Long? = null
    private var lastFrameMs: Long? = null
    private var pausedAtMs: Long? = null
    private var pausedTotalMs = 0L
    private var readySinceMs: Long? = null
    private var lostSinceMs: Long? = null
    private val repLog = mutableListOf<RepMark>()
    private val cueLog = mutableListOf<TimelineCue>()

    /** Active session time at [tMs]: since the first frame, with the pauses left out. */
    private fun activeAt(tMs: Long): Long {
        val start = firstFrameMs ?: return 0L
        return (tMs - start - pausedTotalMs).coerceAtLeast(0L)
    }

    /** True when the session is reading the joints on the other body side from the reference. */
    val usesMirroredSide: Boolean get() = mirrored

    /**
     * Processes one camera frame. [people] holds the flattened landmarks of every detected person;
     * [aspectRatio] is the image width divided by its height.
     */
    fun onFrame(tMs: Long, people: List<List<Float>>, aspectRatio: Float = 1f): List<SessionEvent> {
        if (state.status == SessionStatus.PAUSED || state.status == SessionStatus.ENDED) return emptyList()
        if (firstFrameMs == null) firstFrameMs = tMs
        lastFrameMs = tMs
        return when (state.status) {
            SessionStatus.FRAMING -> onFraming(tMs, people, holdMs = readyHoldMs, resumed = false, aspectRatio = aspectRatio)
            SessionStatus.TRACKING_LOST -> onFraming(tMs, people, holdMs = resumeHoldMs, resumed = true, aspectRatio = aspectRatio)
            SessionStatus.COUNTING -> onCounting(tMs, people, aspectRatio)
            else -> emptyList()
        }
    }

    private fun onFraming(tMs: Long, people: List<List<Float>>, holdMs: Long, resumed: Boolean, aspectRatio: Float): List<SessionEvent> {
        var result = framing.check(people, mirrored)
        if (!sideLocked && result.sample != null) {
            val preferMirror = framing.preferMirror(result.sample!!, model.primaryJoints)
            if (preferMirror != mirrored) {
                mirrored = preferMirror
                result = framing.check(people, mirrored)
            }
        }
        val neutral = result.sample?.let { PoseOverlay(it.landmarks, aspectRatio) }
        if (!result.ready) {
            readySinceMs = null
            state = state.copy(framingMessage = result.message, severalPeople = result.severalPeople, overlay = neutral)
            return emptyList()
        }
        val since = readySinceMs ?: tMs.also { readySinceMs = it }
        state = state.copy(framingMessage = "", severalPeople = result.severalPeople, overlay = neutral)
        if (tMs - since < holdMs) return emptyList()

        readySinceMs = null
        lostSinceMs = null
        sideLocked = true
        evaluator.mirrored = mirrored
        state = state.copy(status = SessionStatus.COUNTING, framingMessage = "")
        return listOf(if (resumed) SessionEvent.TrackingResumed else SessionEvent.ReadyToCount)
    }

    private fun onCounting(tMs: Long, people: List<List<Float>>, aspectRatio: Float): List<SessionEvent> {
        val result = framing.check(people, mirrored)
        val sample = result.sample
        if (sample == null || !framing.stillVisible(sample, mirrored)) {
            val since = lostSinceMs ?: tMs.also { lostSinceMs = it }
            if (tMs - since < lostGraceMs) return emptyList()
            counter.abortCurrentRep()
            evaluator.resetTimers()
            lostSinceMs = null
            val message = result.message.ifEmpty { FramingChecker.MSG_GENERIC }
            state = state.copy(
                status = SessionStatus.TRACKING_LOST,
                framingMessage = message,
                phase = counter.phase,
                holdRemainingMs = null,
                overlay = sample?.let { PoseOverlay(it.landmarks, aspectRatio) }
            )
            return listOf(SessionEvent.TrackingLost(message))
        }
        lostSinceMs = null

        val joints = if (mirrored) model.primaryJoints.map { it.mirrored() } else model.primaryJoints
        val angle = JointAngles.angleDeg(joints, sample, threshold, aspectRatio)
        val wasInRep = counter.phase.inRep
        val repEvents = counter.onSample(tMs, angle)
        if (!wasInRep && counter.phase.inRep) evaluator.startRep()

        val events = mutableListOf<SessionEvent>()
        var lastCue = state.lastCue
        evaluator.evaluate(tMs, sample, counter.phase, aspectRatio).forEach { cue ->
            lastCue = cue
            TimelineBuilder.addCue(cueLog, activeAt(tMs), cue.text)
            events += SessionEvent.Cue(cue)
        }

        var total = state.repsTotal
        var good = state.repsGood
        for (event in repEvents) {
            when (event) {
                is RepEvent.Counted -> {
                    val form = evaluator.finishRep()
                    total += 1
                    if (form.goodForm) good += 1
                    repLog += RepMark(activeAt(tMs), form.goodForm)
                    rom.onRep(event.rep)
                    events += SessionEvent.RepCounted(total, good, form.goodForm)
                }
                is RepEvent.NotFarEnough -> {
                    evaluator.finishRep()
                    events += SessionEvent.NotFarEnough
                }
                is RepEvent.TooFast -> {
                    evaluator.finishRep()
                    events += SessionEvent.TooFast
                }
                is RepEvent.HoldTooShort -> {
                    evaluator.finishRep()
                    events += SessionEvent.HoldTooShort
                }
                is RepEvent.HoldComplete -> events += SessionEvent.HoldComplete
            }
        }
        val holdRemaining = if (model.holdMs > 0 && counter.phase == RepPhase.AT_PEAK) {
            (model.holdMs - counter.holdElapsedMs(tMs)).coerceAtLeast(0L)
        } else null
        state = state.copy(
            repsTotal = total,
            repsGood = good,
            phase = counter.phase,
            lastCue = lastCue,
            holdRemainingMs = holdRemaining,
            smoothedAngleDeg = counter.smoothedAngleDeg,
            severalPeople = result.severalPeople,
            overlay = PoseOverlay(sample.landmarks, aspectRatio, evaluator.flaggedJoints, judging = true)
        )
        return events
    }

    /** Pauses counting (user, pain report, call or app switch). A half-done rep is dropped. */
    fun pause(tMs: Long) {
        if (state.status == SessionStatus.PAUSED || state.status == SessionStatus.ENDED) return
        statusBeforePause = state.status
        pausedAtMs = tMs
        counter.abortCurrentRep()
        evaluator.resetTimers()
        readySinceMs = null
        lostSinceMs = null
        state = state.copy(status = SessionStatus.PAUSED, phase = counter.phase, holdRemainingMs = null, overlay = null)
    }

    /** Resumes after [pause]; the user must be in view again before counting continues. */
    fun resume(tMs: Long) {
        if (state.status != SessionStatus.PAUSED) return
        pausedAtMs?.let { pausedTotalMs += (tMs - it).coerceAtLeast(0L) }
        pausedAtMs = null
        state = state.copy(status = SessionStatus.FRAMING, framingMessage = "")
    }

    /** Ends the session and returns what is saved. */
    fun finish(tMs: Long): SessionSummary {
        if (state.status == SessionStatus.PAUSED) {
            pausedAtMs?.let { pausedTotalMs += (tMs - it).coerceAtLeast(0L) }
            pausedAtMs = null
        }
        state = state.copy(status = SessionStatus.ENDED, holdRemainingMs = null)
        return summary(tMs)
    }

    fun summary(nowMs: Long): SessionSummary {
        val start = firstFrameMs
        val pausedNow = pausedAtMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        val active = if (start == null) 0L else (nowMs - start - pausedTotalMs - pausedNow).coerceAtLeast(0L)
        val total = state.repsTotal
        return SessionSummary(
            repsTotal = total,
            repsGood = state.repsGood,
            formScore = if (total == 0) 0.0 else state.repsGood.toDouble() / total,
            activeDurationMs = active,
            romDegrees = rom.sessionRomDegrees(),
            averageRomDegrees = rom.averageDeg,
            timeline = TimelineBuilder.build(repLog, cueLog)
        )
    }
}
