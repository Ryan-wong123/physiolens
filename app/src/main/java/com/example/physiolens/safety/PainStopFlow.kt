package com.example.physiolens.safety

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How a pain report ended. */
enum class PainOutcome { STOP, REST, CONTINUE }

/** The pain stop flow's steps (spec FR-006, FR-007). */
sealed interface PainStopState {
    /** No pain report in progress; the session runs normally. */
    data object Inactive : PainStopState

    /** Session paused; the person rates the pain (or flags a severe symptom). */
    data class Rating(val level: Int? = null, val severeSymptom: Boolean = false) : PainStopState {
        val canConfirm: Boolean get() = level != null || severeSymptom
    }

    /** Pain confirmed. [severe] hides "continue" and shows stop-and-seek-help advice. */
    data class Advice(val level: Int, val severe: Boolean) : PainStopState

    /** The person chose; [outcome] says what the session screen should do next. */
    data class Finished(val level: Int, val severe: Boolean, val outcome: PainOutcome) : PainStopState
}

/**
 * Pause, rate, stop, rest or continue after a pain report, with no screens attached so the
 * rules can be tested alone. [isSessionPaused] is true from the first tap until the person
 * chooses to continue, so the session screen can bind its pause to it (SC-005).
 *
 * Severe pain (level >= [SEVERE_PAIN_LEVEL] or the severe-symptom choice) never offers
 * "continue": [continueSession] is ignored then, and only stop or rest remain.
 */
class PainStopFlow {
    private val _state = MutableStateFlow<PainStopState>(PainStopState.Inactive)
    val state: StateFlow<PainStopState> = _state.asStateFlow()

    /** True while a report is open or the person chose to stop or rest. */
    val isSessionPaused: Boolean
        get() = when (val s = _state.value) {
            PainStopState.Inactive -> false
            is PainStopState.Finished -> s.outcome != PainOutcome.CONTINUE
            else -> true
        }

    /** The "I'm in pain" tap: pauses at once. Ignored if a report is already open. */
    fun report() {
        _state.update { if (it is PainStopState.Inactive || it is PainStopState.Finished) PainStopState.Rating() else it }
    }

    /** Sets the 0-10 rating; out-of-range values are clamped. */
    fun setLevel(level: Int) {
        _state.update { if (it is PainStopState.Rating) it.copy(level = level.coerceIn(0, 10)) else it }
    }

    /** The person chose "severe pain or warning symptom" instead of a number. */
    fun flagSevereSymptom() {
        _state.update { if (it is PainStopState.Rating) it.copy(severeSymptom = true) else it }
    }

    /** Confirms the rating and moves to the advice step. */
    fun confirm() {
        _state.update {
            if (it is PainStopState.Rating && it.canConfirm) {
                val severe = it.severeSymptom || (it.level ?: 0) >= SEVERE_PAIN_LEVEL
                PainStopState.Advice(level = it.level ?: 10, severe = severe)
            } else it
        }
    }

    /** End the session. Always available. */
    fun stop() = finish(PainOutcome.STOP)

    /** Stay paused and rest. Always available. */
    fun rest() = finish(PainOutcome.REST)

    /** Carry on. Ignored for severe pain. Returns whether the session resumed. */
    fun continueSession(): Boolean {
        val s = _state.value
        if (s !is PainStopState.Advice || s.severe) return false
        finish(PainOutcome.CONTINUE)
        return true
    }

    /** Back to normal after a finished report (the session screen has acted on it). */
    fun clear() {
        _state.value = PainStopState.Inactive
    }

    private fun finish(outcome: PainOutcome) {
        _state.update { if (it is PainStopState.Advice) PainStopState.Finished(it.level, it.severe, outcome) else it }
    }

    companion object {
        /** True when [level] is severe by the app's threshold. */
        fun isSevere(level: Int): Boolean = level >= SEVERE_PAIN_LEVEL
    }
}
