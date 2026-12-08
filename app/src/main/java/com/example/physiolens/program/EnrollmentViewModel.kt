package com.example.physiolens.program

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.exercise.ExerciseCatalog
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.notification.ReminderPlan
import com.example.physiolens.notification.ReminderPlanSink
import com.example.physiolens.notification.ReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A newer version of the person's program whose targets differ (FR-034): what changed, in plain words. */
data class ProgramUpdate(val program: Program, val lines: List<String>, val changeNote: String?)

/** Everything the Home program screens show. */
data class ProgramHomeState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    /** The open program (active or paused), or null when the person has none. */
    val enrollment: Enrollment? = null,
    /** Today's plan for an active program. */
    val plan: TodayPlan? = null,
    /** The choose-a-program list is open (always when there is no program). */
    val browsing: Boolean = false,
    val programs: List<Program> = emptyList(),
    val programsLoading: Boolean = false,
    val programsFailed: Boolean = false,
    /** The program whose detail is open. */
    val selected: Program? = null,
    /** Exercise titles by id, for the program list and detail. */
    val titles: Map<String, String> = emptyMap(),
    val update: ProgramUpdate? = null,
    /** The change dialog is open (it is shown once per visit; the banner stays). */
    val updateNoticeOpen: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null
) {
    val showBrowse: Boolean get() = !loading && !loadFailed && (enrollment == null || browsing)
}

/**
 * Choosing, following and changing a program (FR-031, FR-032, FR-034, FR-035; T074). Today's plan is
 * recomputed whenever a session is saved (the list comes from the phone, so it works offline) and
 * when the screen comes back, so a new day shows the next plan.
 */
@HiltViewModel
class EnrollmentViewModel internal constructor(
    private val repo: EnrollmentRepository,
    private val catalog: ExerciseCatalog,
    private val history: ExerciseSessionRepository,
    private val reminders: ReminderPlanSink = ReminderPlanSink.None,
    private val today: () -> LocalDate
) : ViewModel() {

    @Inject constructor(
        repo: EnrollmentRepository, catalog: ExerciseCatalog, history: ExerciseSessionRepository, reminders: ReminderScheduler
    ) : this(repo, catalog, history, reminders, LocalDate::now)

    private val _state = MutableStateFlow(ProgramHomeState())
    val state: StateFlow<ProgramHomeState> = _state.asStateFlow()

    private var uid: String? = null
    private var done: List<DoneSession> = emptyList()
    private var sessionJob: Job? = null
    private var completing: String? = null

    /** Starts following [uid]'s program. Calling it again for the same account does nothing. */
    fun bind(uid: String) {
        if (this.uid == uid) return
        this.uid = uid
        done = emptyList()
        completing = null
        _state.value = ProgramHomeState()
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            history.sessions(uid).collect { list ->
                done = list.map { DoneSession(ScheduleResolver.localDate(it.startedAt, it.tzOffsetMinutes), it.exerciseId, it.repsTotal) }
                recompute()
            }
        }
        load()
    }

    /** Loads (or reloads after an error) the person's program. */
    fun load() {
        val u = uid ?: return
        _state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            when (val r = repo.current(u)) {
                is EnrollmentResult.Ok -> show(r.value)
                else -> _state.update { it.copy(loading = false, loadFailed = true) }
            }
        }
    }

    /** The screen is visible again: a new day may have started. */
    fun onResume() = recompute()

    // ── Choosing a program ───────────────────────────────────────────────────

    /** Opens the list of programs (also to switch: starting another ends the current one). */
    fun openBrowse() {
        _state.update { it.copy(browsing = true, selected = null, programsLoading = true, programsFailed = false, message = null) }
        viewModelScope.launch {
            val titles = exerciseTitles()
            when (val r = repo.browse()) {
                is EnrollmentResult.Ok -> _state.update { it.copy(programs = r.value, programsLoading = false, titles = titles) }
                else -> _state.update { it.copy(programsLoading = false, programsFailed = true, titles = titles) }
            }
        }
    }

    fun closeBrowse() = _state.update { it.copy(browsing = false, selected = null) }

    fun select(program: Program) = _state.update { it.copy(selected = program) }

    fun closeDetail() = _state.update { it.copy(selected = null) }

    fun startProgram(program: Program) {
        val u = uid ?: return
        val current = _state.value.enrollment
        if (current != null && current.programId == program.id && current.status.isOpen) {
            // Already on it: go back to the plan (to begin again, use restart).
            _state.update { it.copy(browsing = false, selected = null) }
            return
        }
        operate("Could not start the program. Check your connection and try again.") {
            when (val r = repo.enroll(u, program, _state.value.titles)) {
                is EnrollmentResult.Ok -> show(r.value)
                EnrollmentResult.Unavailable -> {
                    openBrowse() // the list was out of date
                    _state.update { it.copy(message = "That program is no longer available. Please pick another.") }
                }
                is EnrollmentResult.Failed -> fail()
            }
        }
    }

    // ── Changing the current program ─────────────────────────────────────────

    fun pause() = change("Could not pause the program. Try again.") { u, e -> repo.pause(u, e) }

    fun resume() = change("Could not resume the program. Try again.") { u, e -> repo.resume(u, e) }

    /** Leaves the program; the record stays as history. */
    fun stop() {
        val u = uid ?: return
        val e = _state.value.enrollment ?: return
        operate("Could not stop the program. Try again.") {
            when (repo.end(u, e)) {
                is EnrollmentResult.Ok -> show(null)
                EnrollmentResult.Unavailable -> Unit
                is EnrollmentResult.Failed -> fail()
            }
        }
    }

    /** Starts the same program again from today. */
    fun restart() {
        val u = uid ?: return
        val e = _state.value.enrollment ?: return
        operate("Could not restart the program. Try again.") {
            when (val r = repo.restart(u, e)) {
                is EnrollmentResult.Ok -> show(r.value)
                EnrollmentResult.Unavailable -> Unit
                is EnrollmentResult.Failed -> fail()
            }
        }
    }

    /** Moves to the new version of the program (FR-034): the person keeps their place. */
    fun acceptUpdate() {
        val u = uid ?: return
        val e = _state.value.enrollment ?: return
        val up = _state.value.update ?: return
        operate("Could not update your plan. Try again.") {
            val titles = e.exerciseTitles + exerciseTitles()
            when (val r = repo.moveTo(u, e, up.program, titles)) {
                is EnrollmentResult.Ok -> show(r.value)
                EnrollmentResult.Unavailable -> _state.update { it.copy(update = null, updateNoticeOpen = false) }
                is EnrollmentResult.Failed -> fail()
            }
        }
    }

    /** "Later": the dialog closes, the banner stays and today's plan is still the one the person started. */
    fun dismissUpdateNotice() = _state.update { it.copy(updateNoticeOpen = false) }

    /** Opens the "what changed" dialog again from the banner. */
    fun showUpdateNotice() = _state.update { it.copy(updateNoticeOpen = it.update != null) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    // ── internals ────────────────────────────────────────────────────────────

    private fun change(failure: String, op: suspend (String, Enrollment) -> EnrollmentResult<Enrollment>) {
        val u = uid ?: return
        val e = _state.value.enrollment ?: return
        operate(failure) {
            when (val r = op(u, e)) {
                is EnrollmentResult.Ok -> show(r.value)
                EnrollmentResult.Unavailable -> Unit
                is EnrollmentResult.Failed -> fail()
            }
        }
    }

    private fun operate(failure: String, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (c: kotlin.coroutines.cancellation.CancellationException) {
                throw c
            } catch (_: Exception) {
                _state.update { it.copy(message = failure) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun fail() {
        _state.update { it.copy(message = "That did not work. Check your connection and try again.") }
    }

    private fun show(e: Enrollment?) {
        _state.update { it.copy(loading = false, loadFailed = false, enrollment = e, browsing = false, selected = null, update = null, updateNoticeOpen = false) }
        recompute()
        if (e == null) openBrowse()
        else if (e.status == EnrollmentStatus.ACTIVE) checkForUpdate(e)
    }

    private fun recompute() {
        val e = _state.value.enrollment
        val plan = e?.takeIf { it.status == EnrollmentStatus.ACTIVE || it.status == EnrollmentStatus.COMPLETED }
            ?.let { ScheduleResolver.resolve(it.weeks, it.startDate, today(), done) }
        _state.update { it.copy(plan = plan) }
        // The daily reminder follows the program: it skips rest days and a day that is already done (FR-050).
        if (!_state.value.loading && !_state.value.loadFailed) {
            val reminderPlan = ReminderPlan.from(e, plan, today())
            viewModelScope.launch { runCatching { reminders.update(reminderPlan) } }
        }
        if (e != null && e.status == EnrollmentStatus.ACTIVE && plan?.kind == PlanKind.FINISHED) complete(e)
    }

    /** The program is finished: record it once. The finished card stays on screen. */
    private fun complete(e: Enrollment) {
        val u = uid ?: return
        if (completing == e.id) return
        completing = e.id
        viewModelScope.launch {
            val r = runCatching { repo.complete(u, e) }.getOrNull()
            if (r is EnrollmentResult.Ok) {
                _state.update { s -> if (s.enrollment?.id == e.id) s.copy(enrollment = r.value) else s }
            } else {
                completing = null // try again the next time the screen is shown
            }
        }
    }

    private fun checkForUpdate(e: Enrollment) {
        viewModelScope.launch {
            val newer = repo.newerVersion(e) ?: return@launch
            if (!ProgramChange.targetsChanged(e.weeks, newer.weeks)) return@launch
            val titles = e.exerciseTitles + exerciseTitles()
            val lines = ProgramChange.describe(e.weeks, newer.weeks, { titles[it] ?: "Exercise" })
            _state.update { s ->
                if (s.enrollment?.id != e.id) s
                else s.copy(update = ProgramUpdate(newer, lines, newer.changeNote), updateNoticeOpen = true)
            }
        }
    }

    private suspend fun exerciseTitles(): Map<String, String> =
        runCatching { catalog.exercises().associate { it.id to it.title } }.getOrDefault(emptyMap())
}
