package com.example.physiolens.exercise

import com.example.physiolens.safety.PainOutcome
import com.example.physiolens.safety.PainStopFlow
import com.example.physiolens.safety.PainStopState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Why a live session is paused, if it is. */
enum class PauseReason {
    /** The user tapped pause. */
    USER,

    /** "I'm in pain" was tapped, or the user chose to rest after a pain report. */
    PAIN,

    /** The app went to the background (call, app switch, screen off). */
    INTERRUPTION
}

/** Everything the live exercise screen draws. */
data class LiveExerciseUiState(
    val session: LiveSessionState = LiveSessionState(),
    val pausedFor: PauseReason? = null,
    /** True after an interruption, until the user picks resume or discard. */
    val askResumeOrDiscard: Boolean = false,
    /** A one-line notice from the performance governor, or null. */
    val notice: String? = null,
    /** True when the governor thinks live feedback is too slow here; the screen offers timer mode. */
    val suggestTimerMode: Boolean = false,
    val painEvents: List<PainEvent> = emptyList(),
    /** Set once the session ended; the screen moves to the summary. */
    val result: LiveSessionResult? = null,
    /** True when the session was discarded and nothing will be saved. */
    val discarded: Boolean = false
)

/** What a finished live session produced. */
data class LiveSessionResult(val summary: SessionSummary, val painEvents: List<PainEvent>, val endedByPain: Boolean)

/**
 * Runs one live session without any Android parts, so it can be tested: feeds detections to
 * the [LiveSessionEngine], applies the [PerformanceGovernor], and handles pauses for the user,
 * for pain (the US3 pain stop flow) and for interruptions with resume or discard (T046).
 *
 * Detection calls come from the camera analysis thread and everything else from the main
 * thread, so the state changes are synchronised on this object.
 */
class ExerciseSessionController(
    reference: ExerciseReference,
    gpuAvailable: Boolean,
    val painFlow: PainStopFlow = PainStopFlow(),
    private val onSpeak: (SpokenCue) -> Unit = {}
) {
    private val engine = LiveSessionEngine(reference)
    private val governor = PerformanceGovernor(gpuAvailable)
    private val planner = AudioCuePlanner()

    private val _state = MutableStateFlow(LiveExerciseUiState())
    val state: StateFlow<LiveExerciseUiState> = _state.asStateFlow()

    /** True when a frame arriving at [tMs] should be run through the pose model. */
    @Synchronized
    fun shouldAnalyse(tMs: Long): Boolean {
        val s = _state.value
        if (s.result != null || s.discarded || s.pausedFor != null) return false
        return governor.shouldProcess(tMs)
    }

    /** One detection result: every person found in the frame, and how long detection took. */
    @Synchronized
    fun onDetection(tMs: Long, people: List<List<Float>>, aspectRatio: Float, latencyMs: Long) {
        val current = _state.value
        if (current.result != null || current.discarded || current.pausedFor != null) return
        val notice = governor.onDetection(tMs, latencyMs)
        val events = engine.onFrame(tMs, people, aspectRatio)
        events.forEach { event -> planner.plan(tMs, event)?.let(onSpeak) }
        _state.update {
            it.copy(
                session = engine.state,
                notice = when (notice) {
                    GovernorNotice.Slowed -> PerformanceGovernor.MSG_SLOWED
                    GovernorNotice.SuggestTimerMode -> PerformanceGovernor.MSG_TIMER
                    GovernorNotice.Restored -> null
                    null -> it.notice
                },
                suggestTimerMode = it.suggestTimerMode || notice == GovernorNotice.SuggestTimerMode
            )
        }
    }

    @Synchronized
    fun pause(tMs: Long, reason: PauseReason = PauseReason.USER) {
        val s = _state.value
        if (s.result != null || s.discarded) return
        engine.pause(tMs)
        _state.update {
            it.copy(
                session = engine.state,
                pausedFor = it.pausedFor ?: reason,
                askResumeOrDiscard = it.askResumeOrDiscard || reason == PauseReason.INTERRUPTION
            )
        }
    }

    @Synchronized
    fun resume(tMs: Long) {
        val s = _state.value
        if (s.result != null || s.discarded || s.pausedFor == null) return
        if (s.pausedFor == PauseReason.PAIN && painFlow.state.value !is PainStopState.Inactive &&
            painFlow.state.value !is PainStopState.Finished
        ) return // a pain report is still open
        engine.resume(tMs)
        _state.update { it.copy(session = engine.state, pausedFor = null, askResumeOrDiscard = false) }
    }

    /** The app went to the background: pause and ask on return (T046). */
    fun onInterrupted(tMs: Long) = pause(tMs, PauseReason.INTERRUPTION)

    /** Throws the session away: nothing is saved. */
    @Synchronized
    fun discard() {
        engine.pause(0L)
        _state.update { it.copy(discarded = true, askResumeOrDiscard = false) }
    }

    /** "I'm in pain": pause at once and open the pain flow (SC-005). */
    @Synchronized
    fun reportPain(tMs: Long) {
        if (_state.value.result != null || _state.value.discarded) return
        painFlow.report()
        engine.pause(tMs)
        _state.update { it.copy(session = engine.state, pausedFor = PauseReason.PAIN) }
    }

    /** The pain flow finished: record the event, then stop, rest (stay paused) or continue. */
    fun onPainFinished(tMs: Long, finished: PainStopState.Finished) {
        synchronized(this) {
            val event = PainEvent(atRep = engine.state.repsTotal, level = finished.level)
            _state.update { it.copy(painEvents = it.painEvents + event) }
        }
        when (finished.outcome) {
            PainOutcome.CONTINUE -> {
                painFlow.clear()
                resume(tMs)
            }
            PainOutcome.REST -> {
                painFlow.clear()
                synchronized(this) { _state.update { it.copy(pausedFor = PauseReason.PAIN) } }
            }
            PainOutcome.STOP -> {
                painFlow.clear()
                finish(tMs, endedByPain = true)
            }
        }
    }

    /** Ends the session; [LiveExerciseUiState.result] is set for the summary screen. */
    @Synchronized
    fun finish(tMs: Long, endedByPain: Boolean = false): LiveSessionResult? {
        val s = _state.value
        if (s.discarded) return null
        s.result?.let { return it }
        val summary = engine.finish(tMs)
        val result = LiveSessionResult(summary, s.painEvents, endedByPain)
        _state.update { it.copy(session = engine.state, result = result, pausedFor = null, askResumeOrDiscard = false) }
        return result
    }
}

/** Something to say aloud (FR-024, FR-081). [flush] interrupts what is being said. */
data class SpokenCue(val text: String, val flush: Boolean)

/**
 * Chooses what to say for session events so the user does not have to look at the screen:
 * the rep count, form cues, framing and tracking messages, and the end of a hold. Nudges such
 * as "slow down" are limited to one every [nudgeGapMs] so the voice does not nag.
 */
class AudioCuePlanner(private val nudgeGapMs: Long = 8_000L) {
    private var lastNudgeAt: Long? = null

    fun plan(tMs: Long, event: SessionEvent): SpokenCue? = when (event) {
        SessionEvent.ReadyToCount -> SpokenCue(SAY_READY, flush = true)
        is SessionEvent.RepCounted -> SpokenCue(event.total.toString(), flush = false)
        is SessionEvent.Cue -> SpokenCue(event.cue.text, flush = event.cue.severity == RuleSeverity.STOP)
        is SessionEvent.TrackingLost -> SpokenCue(event.message, flush = true)
        SessionEvent.TrackingResumed -> SpokenCue(SAY_RESUMED, flush = true)
        SessionEvent.HoldComplete -> SpokenCue(SAY_RELEASE, flush = true)
        SessionEvent.TooFast -> nudge(tMs, SAY_SLOWER)
        SessionEvent.NotFarEnough -> nudge(tMs, SAY_FURTHER)
        SessionEvent.HoldTooShort -> nudge(tMs, SAY_HOLD_LONGER)
    }

    private fun nudge(tMs: Long, text: String): SpokenCue? {
        val last = lastNudgeAt
        if (last != null && tMs - last < nudgeGapMs) return null
        lastNudgeAt = tMs
        return SpokenCue(text, flush = false)
    }

    companion object {
        const val SAY_READY = "Ready. Start when you are."
        const val SAY_RESUMED = "Tracking again. Carry on."
        const val SAY_RELEASE = "Hold done. Release slowly."
        const val SAY_SLOWER = "A little slower."
        const val SAY_FURTHER = "Try to go a little further, if comfortable."
        const val SAY_HOLD_LONGER = "Try to hold a little longer, if comfortable."
    }
}
