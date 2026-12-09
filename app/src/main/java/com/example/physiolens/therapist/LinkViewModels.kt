package com.example.physiolens.therapist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.program.Program
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ── Patient: "My therapist" (T087; FR-100, FR-102, FR-104) ──────────────────

data class PatientLinkState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val links: List<TherapistLink> = emptyList(),
    /** The accept flow: enter a code, see who it is from, choose what to share, accept. */
    val accepting: Boolean = false,
    val code: String = "",
    val preview: InvitePreview? = null,
    val choices: SharedCategories = SharedCategories(),
    val alertsChoice: Boolean = false,
    /** Spec 002 FR-026: off by default, only possible while something is shared. */
    val aiChoice: Boolean = false,
    val busy: Boolean = false,
    val confirmEnd: TherapistLink? = null,
    val message: String? = null
) {
    val activeLinks: List<TherapistLink> get() = links.filter { it.isActive }
}

@HiltViewModel
class PatientLinkViewModel @Inject constructor(private val repo: LinkRepository) : ViewModel() {

    private val _state = MutableStateFlow(PatientLinkState())
    val state: StateFlow<PatientLinkState> = _state.asStateFlow()
    private var uid: String? = null

    fun bind(uid: String) {
        if (this.uid == uid) return
        this.uid = uid
        _state.value = PatientLinkState()
        load()
    }

    fun load() {
        val u = uid ?: return
        _state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            when (val r = repo.patientLinks(u)) {
                is LinkResult.Ok -> _state.update { it.copy(loading = false, links = r.value) }
                else -> _state.update { it.copy(loading = false, loadFailed = true) }
            }
        }
    }

    // ── Accepting a code ─────────────────────────────────────────────────────

    fun startAccepting() = _state.update {
        it.copy(accepting = true, code = "", preview = null, choices = SharedCategories(), alertsChoice = false, aiChoice = false, message = null)
    }

    fun cancelAccepting() = _state.update { it.copy(accepting = false, code = "", preview = null, busy = false) }

    fun setCode(text: String) = _state.update { it.copy(code = text.take(20), preview = null, message = null) }

    /** Looks the code up; shows who it is from before anything is shared. */
    fun lookUp() {
        val s = _state.value
        if (s.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            when (val r = repo.preview(s.code)) {
                is LinkResult.Ok -> _state.update { it.copy(busy = false, preview = r.value) }
                LinkResult.Invalid -> fail("That is not a valid code. It has 8 letters and numbers.")
                LinkResult.NotFound -> fail("That code was not found. Check it and try again.")
                LinkResult.Expired -> fail("That code has expired or was already used. Ask your physiotherapist for a new one.")
                LinkResult.Unavailable -> fail("Could not check the code. Check your connection and try again.")
                else -> fail("Could not check the code. Try again.")
            }
        }
    }

    fun setChoice(category: ShareCategory, on: Boolean) = _state.update {
        val choices = it.choices.with(category, on)
        it.copy(choices = choices, aiChoice = choices.allowsAiNotes(it.aiChoice))
    }

    fun setAiChoice(on: Boolean) = _state.update { it.copy(aiChoice = it.choices.allowsAiNotes(on)) }

    fun setAlertsChoice(on: Boolean) = _state.update { it.copy(alertsChoice = on) }

    /** Accepts with the choices on screen (nothing shared unless the patient turned it on). */
    fun accept() {
        val s = _state.value
        val preview = s.preview ?: return
        if (s.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            when (repo.accept(preview.code, s.choices, s.alertsChoice, s.aiChoice)) {
                is LinkResult.Ok -> {
                    _state.update { it.copy(busy = false, accepting = false, code = "", preview = null, message = "You are now linked with your physiotherapist.") }
                    load()
                }
                LinkResult.AlreadyLinked -> fail("You are already linked with this physiotherapist.")
                LinkResult.Expired -> fail("That code has expired or was already used. Ask your physiotherapist for a new one.")
                LinkResult.Unavailable -> fail("Could not link. Check your connection and try again.")
                else -> fail("Could not link. Try again.")
            }
        }
    }

    // ── An active link ───────────────────────────────────────────────────────

    fun setShared(link: TherapistLink, category: ShareCategory, on: Boolean) {
        val changed = link.shared.with(category, on)
        replace(link.copy(shared = changed, aiNotesAllowed = changed.allowsAiNotes(link.aiNotesAllowed)))
        viewModelScope.launch {
            if (repo.setShared(link.id, changed) !is LinkResult.Ok) {
                replace(link)
                _state.update { it.copy(message = "Could not save that choice. Check your connection and try again.") }
            }
        }
    }

    fun setAlerts(link: TherapistLink, on: Boolean) {
        replace(link.copy(alertsOptIn = on))
        viewModelScope.launch {
            if (repo.setAlerts(link.id, on) !is LinkResult.Ok) {
                replace(link)
                _state.update { it.copy(message = "Could not save that choice. Check your connection and try again.") }
            }
        }
    }

    /** Spec 002 FR-026: AI-assisted notes on or off; can only be on while something is shared. */
    fun setAiNotes(link: TherapistLink, on: Boolean) {
        if (on && !link.shared.any) return
        replace(link.copy(aiNotesAllowed = on))
        viewModelScope.launch {
            if (repo.setAiNotes(link.id, on) !is LinkResult.Ok) {
                replace(link)
                _state.update { it.copy(message = "Could not save that choice. Check your connection and try again.") }
            }
        }
    }

    fun askEnd(link: TherapistLink) = _state.update { it.copy(confirmEnd = link) }

    fun cancelEnd() = _state.update { it.copy(confirmEnd = null) }

    fun confirmEnd() {
        val link = _state.value.confirmEnd ?: return
        val u = uid ?: return
        _state.update { it.copy(confirmEnd = null, busy = true) }
        viewModelScope.launch {
            when (repo.end(link.id, u)) {
                is LinkResult.Ok -> {
                    _state.update { it.copy(busy = false, message = "The link has ended. Your physiotherapist can no longer see your data.") }
                    load()
                }
                else -> _state.update { it.copy(busy = false, message = "Could not end the link. Check your connection and try again.") }
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun replace(link: TherapistLink) = _state.update { s -> s.copy(links = s.links.map { if (it.id == link.id) link else it }) }

    private fun fail(text: String) = _state.update { it.copy(busy = false, message = text) }
}

// ── Therapist: "My Patients" (T088; FR-105) ─────────────────────────────────

data class InviteInfo(val code: String, val expiresAt: Long)

data class MyPatientsState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val links: List<TherapistLink> = emptyList(),
    val invite: InviteInfo? = null,
    val inviteBusy: Boolean = false,
    val selected: TherapistLink? = null,
    val summaryLoading: Boolean = false,
    val summary: PatientSummary? = null,
    val summaryFailed: Boolean = false,
    val busy: Boolean = false,
    val confirmEnd: Boolean = false,
    val message: String? = null,
    /** The AI progress note being drafted or edited (spec 002 US2); never stored. */
    val note: ProgressNoteUi = ProgressNoteUi()
) {
    val activePatients: List<TherapistLink> get() = links.filter { it.isActive }
}

/**
 * The progress-note sheet (spec 002 FR-020 to FR-025). [text] is the editable note; it exists
 * only here and is discarded when the sheet closes or another patient opens.
 */
data class ProgressNoteUi(
    val drafting: Boolean = false,
    val open: Boolean = false,
    val text: String = "",
    val covered: List<ShareCategory> = emptyList(),
    val from: String = "",
    val to: String = "",
    val withheldMessage: String? = null,
    val error: String? = null
)

/** The longest note the editor keeps (the drafted note is at most about 3,000 characters). */
private const val MAX_NOTE_TEXT = 6000

/** Used only where no copilot is wired (older tests): every request reports "not available". */
private object NoCopilotBackend : CopilotBackend {
    override suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> = throw CopilotBackendException(null)
}

@HiltViewModel
class MyPatientsViewModel @Inject constructor(
    private val repo: LinkRepository,
    private val copilot: CopilotRepository
) : ViewModel() {

    constructor(repo: LinkRepository) : this(repo, CopilotRepository(NoCopilotBackend))

    private val _state = MutableStateFlow(MyPatientsState())
    val state: StateFlow<MyPatientsState> = _state.asStateFlow()
    private var uid: String? = null

    fun bind(uid: String) {
        if (this.uid == uid) return
        this.uid = uid
        _state.value = MyPatientsState()
        load()
    }

    fun load() {
        val u = uid ?: return
        _state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            when (val r = repo.therapistLinks(u)) {
                is LinkResult.Ok -> _state.update { s ->
                    // Keep the open patient in step with the fresh list (assignment state, sharing).
                    s.copy(loading = false, links = r.value, selected = s.selected?.let { sel -> r.value.firstOrNull { it.id == sel.id } })
                }
                else -> _state.update { it.copy(loading = false, loadFailed = true) }
            }
        }
    }

    /**
     * Re-reads the links without showing a spinner or an error, so what a patient turns on or off
     * appears while the therapist is on the screen. If the open patient's sharing changed, their
     * summary is fetched again so nothing stale stays visible.
     */
    fun refresh() {
        val u = uid ?: return
        if (_state.value.loading || _state.value.busy) return
        viewModelScope.launch {
            val r = repo.therapistLinks(u) as? LinkResult.Ok ?: return@launch
            val before = _state.value.selected
            val after = before?.let { sel -> r.value.firstOrNull { it.id == sel.id } }
            _state.update { it.copy(links = r.value, selected = if (before == null) null else after) }
            if (before != null && after != null && (after.shared != before.shared || after.status != before.status)) open(after)
        }
    }

    fun createInvite() {
        if (_state.value.inviteBusy) return
        _state.update { it.copy(inviteBusy = true, message = null) }
        viewModelScope.launch {
            when (val r = repo.createInvite()) {
                is LinkResult.Ok -> _state.update { it.copy(inviteBusy = false, invite = InviteInfo(r.value.first, r.value.second)) }
                LinkResult.Limit -> _state.update { it.copy(inviteBusy = false, message = "You have 20 open codes. Wait for one to be used or expire.") }
                LinkResult.Denied -> _state.update { it.copy(inviteBusy = false, message = "Only a verified physiotherapist account can invite patients.") }
                else -> _state.update { it.copy(inviteBusy = false, message = "Could not create a code. Check your connection and try again.") }
            }
        }
    }

    fun closeInvite() = _state.update { it.copy(invite = null) }

    /** Opens a patient: their summary, limited to what they share. */
    fun open(link: TherapistLink) {
        _state.update {
            it.copy(
                selected = link, summary = null, summaryFailed = false, summaryLoading = link.shared.any, confirmEnd = false, message = null,
                note = if (it.selected?.id == link.id) it.note else ProgressNoteUi()
            )
        }
        if (!link.shared.any) return
        viewModelScope.launch {
            when (val r = repo.summary(link.id)) {
                is LinkResult.Ok -> _state.update { if (it.selected?.id == link.id) it.copy(summaryLoading = false, summary = r.value) else it }
                else -> _state.update { if (it.selected?.id == link.id) it.copy(summaryLoading = false, summaryFailed = true) else it }
            }
        }
    }

    fun close() = _state.update { it.copy(selected = null, summary = null, confirmEnd = false, note = ProgressNoteUi()) }

    // ── AI progress note (spec 002 US2) ──────────────────────────────────────

    /** Asks for a progress note; only offered for a patient who shares something and allows AI. */
    fun draftNote() {
        val link = _state.value.selected ?: return
        if (_state.value.note.drafting) return
        if (!link.aiNotesAllowed) return _state.update { it.copy(note = ProgressNoteUi(error = CopilotMessages.AI_NOT_ALLOWED)) }
        _state.update { it.copy(note = ProgressNoteUi(drafting = true)) }
        viewModelScope.launch {
            val r = copilot.draftProgressNote(link.id)
            _state.update { s ->
                if (s.selected?.id != link.id) return@update s // the therapist moved on: drop it
                when (r) {
                    is CopilotResult.Ok -> s.copy(note = ProgressNoteUi(
                        open = true, text = r.value.asText(), covered = r.value.covered, from = r.value.from, to = r.value.to,
                        withheldMessage = if (r.value.withheld.isEmpty()) null else CopilotMessages.WITHHELD
                    ))
                    is CopilotResult.Error -> s.copy(note = ProgressNoteUi(error = CopilotMessages.forError(r.error, r.resetsAt)))
                }
            }
        }
    }

    fun editNote(text: String) = _state.update { it.copy(note = it.note.copy(text = text.take(MAX_NOTE_TEXT))) }

    /** Closing the sheet discards the note (FR-025). */
    fun closeNote() = _state.update { it.copy(note = ProgressNoteUi()) }

    fun askEnd() = _state.update { it.copy(confirmEnd = true) }

    fun cancelEnd() = _state.update { it.copy(confirmEnd = false) }

    fun endLink() {
        val link = _state.value.selected ?: return
        val u = uid ?: return
        _state.update { it.copy(confirmEnd = false, busy = true) }
        viewModelScope.launch {
            when (repo.end(link.id, u)) {
                is LinkResult.Ok -> {
                    _state.update { it.copy(busy = false, selected = null, summary = null, message = "The link has ended. You can no longer see this patient's data.") }
                    load()
                }
                else -> _state.update { it.copy(busy = false, message = "Could not end the link. Check your connection and try again.") }
            }
        }
    }

    /** Changes the note or the state (active, paused, ended) of the patient's current assignment. */
    fun updateAssignment(note: String? = null, status: String? = null) {
        val link = _state.value.selected ?: return
        val a = link.assignment ?: return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            when (repo.updateAssignment(link.patientUid, a.enrollmentId, note, status)) {
                is LinkResult.Ok -> {
                    _state.update { it.copy(busy = false, message = "The patient was told their plan changed.") }
                    load()
                }
                LinkResult.Denied -> _state.update { it.copy(busy = false, message = "You can no longer change this plan. The link may have ended.") }
                LinkResult.Expired -> _state.update { it.copy(busy = false, message = "This assignment has already ended.") }
                else -> _state.update { it.copy(busy = false, message = "Could not save. Check your connection and try again.") }
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}

// ── Therapist: assign a program (T089; FR-101) ──────────────────────────────

/** A per-patient edit of one exercise row in the program being assigned. */
data class ItemEdit(val sets: Int, val reps: Int)

data class AssignState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val programs: List<Program> = emptyList(),
    val program: Program? = null,
    val titles: Map<String, String> = emptyMap(),
    /** Edits keyed by "week/day/exerciseId"; a row with no entry is as the program has it. */
    val edits: Map<String, ItemEdit> = emptyMap(),
    /** Rest weekdays per week index, when changed from the program. */
    val restDays: Map<Int, Set<Int>> = emptyMap(),
    val note: String = "",
    val startOffsetDays: Int = 0,
    val busy: Boolean = false,
    val done: Boolean = false,
    val message: String? = null
) {
    fun editFor(week: Int, day: Int, exerciseId: String): ItemEdit? = edits[editKey(week, day, exerciseId)]

    companion object {
        fun editKey(week: Int, day: Int, exerciseId: String) = "$week/$day/$exerciseId"
    }
}

@HiltViewModel
class AssignProgramViewModel internal constructor(
    private val repo: LinkRepository,
    private val programs: ProgramRepository,
    private val today: () -> LocalDate
) : ViewModel() {
    @Inject constructor(repo: LinkRepository, programs: ProgramRepository) : this(repo, programs, LocalDate::now)

    private val _state = MutableStateFlow(AssignState())
    val state: StateFlow<AssignState> = _state.asStateFlow()
    private var therapistUid: String? = null
    private var patientUid: String? = null

    /** Starts a fresh assignment for [patientUid]; each call clears the previous edits. */
    fun bind(therapistUid: String, patientUid: String) {
        this.therapistUid = therapistUid
        this.patientUid = patientUid
        _state.value = AssignState()
        load()
    }

    fun load() {
        val u = therapistUid ?: return
        _state.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            when (val r = programs.myPrograms(u)) {
                is ContentResult.Ok -> _state.update {
                    it.copy(loading = false, programs = r.value.filter { p -> p.status == PublishStatus.PUBLISHED })
                }
                else -> _state.update { it.copy(loading = false, loadFailed = true) }
            }
        }
        viewModelScope.launch {
            when (val r = programs.usableExercises(u)) {
                is ContentResult.Ok -> _state.update { it.copy(titles = r.value.associate { e -> e.id to e.title }) }
                else -> Unit
            }
        }
    }

    fun choose(program: Program) = _state.update { it.copy(program = program, edits = emptyMap(), restDays = emptyMap(), message = null) }

    fun back() = _state.update { it.copy(program = null, edits = emptyMap(), restDays = emptyMap(), message = null) }

    fun changeSets(week: Int, day: Int, exerciseId: String, delta: Int) = edit(week, day, exerciseId) { e -> e.copy(sets = (e.sets + delta).coerceIn(1, 10)) }

    fun changeReps(week: Int, day: Int, exerciseId: String, delta: Int) = edit(week, day, exerciseId) { e -> e.copy(reps = (e.reps + delta).coerceIn(1, 50)) }

    private fun edit(week: Int, day: Int, exerciseId: String, change: (ItemEdit) -> ItemEdit) = _state.update { s ->
        val item = s.program?.weeks?.getOrNull(week)?.days?.getOrNull(day)?.items?.firstOrNull { it.exerciseId == exerciseId } ?: return@update s
        val current = s.editFor(week, day, exerciseId) ?: ItemEdit(item.sets, item.reps)
        s.copy(edits = s.edits + (AssignState.editKey(week, day, exerciseId) to change(current)))
    }

    /** Turns a weekday (0 = Monday) in a week between rest and training. */
    fun toggleRestDay(week: Int, weekday: Int) = _state.update { s ->
        val original = s.program?.weeks?.getOrNull(week)?.restDays?.toSet() ?: return@update s
        val now = s.restDays[week] ?: original
        s.copy(restDays = s.restDays + (week to if (weekday in now) now - weekday else now + weekday))
    }

    fun setNote(text: String) = _state.update { it.copy(note = text.take(500)) }

    fun setStartOffset(days: Int) = _state.update { it.copy(startOffsetDays = days.coerceIn(0, 30)) }

    /** The changes against the program as the therapist wrote it. */
    internal fun adjustments(): List<Adjustment> {
        val s = _state.value
        val program = s.program ?: return emptyList()
        val out = mutableListOf<Adjustment>()
        program.weeks.forEachIndexed { w, week ->
            week.days.forEachIndexed { d, day ->
                day.items.forEach { item ->
                    val e = s.editFor(w, d, item.exerciseId) ?: return@forEach
                    if (e.sets != item.sets || e.reps != item.reps) {
                        out += Adjustment.Item(w, d, item.exerciseId, sets = e.sets.takeIf { it != item.sets }, reps = e.reps.takeIf { it != item.reps })
                    }
                }
            }
            s.restDays[w]?.takeIf { it != week.restDays.toSet() }?.let { out += Adjustment.RestDays(w, it.sorted()) }
        }
        return out
    }

    fun assign() {
        val s = _state.value
        val program = s.program ?: return
        val patient = patientUid ?: return
        if (s.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val start = today().plusDays(s.startOffsetDays.toLong()).toString()
            when (val r = repo.assign(patient, program.id, start, s.note, adjustments())) {
                is LinkResult.Ok -> _state.update { it.copy(busy = false, done = true) }
                LinkResult.Denied -> _state.update { it.copy(busy = false, message = "You are not linked with this patient any more.") }
                LinkResult.NotFound -> _state.update { it.copy(busy = false, message = "That program is no longer available to assign.") }
                LinkResult.Invalid -> _state.update { it.copy(busy = false, message = "Those changes are not valid. Check the sets, reps and start date.") }
                LinkResult.Expired -> _state.update { it.copy(busy = false, message = "This program needs an exercise that no longer exists. Fix the program first.") }
                else -> _state.update { it.copy(busy = false, message = "Could not assign the program. Check your connection and try again.") }
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}
