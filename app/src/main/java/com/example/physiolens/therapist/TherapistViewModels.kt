package com.example.physiolens.therapist

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.physiolens.core.database.di.DefaultDispatcher
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.ExerciseReferenceParser
import com.example.physiolens.exercise.FormRule
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.RepModel
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.exercise.PoseSkeleton
import com.example.physiolens.posedetection.PoseTemplateJson
import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramDay
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.program.ProgramWeek
import com.example.physiolens.core.media.VideoCompressor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plain-language message for a content result that is not Ok. */
fun ContentResult<*>.message(): String? = when (this) {
    is ContentResult.Ok -> null
    is ContentResult.Invalid -> "Please fix: " + problems.joinToString("; ")
    ContentResult.NeedsVerification -> "Your account needs to be verified first. Open Verification to send your details."
    ContentResult.NeedsChangeNote -> "This is published. Describe what changed so patients can see it."
    ContentResult.NotFound -> "This item no longer exists."
    ContentResult.NotAuthor -> "Only the author can change this."
    is ContentResult.Failed -> message
}

// ---------------------------------------------------------------- My Content (T065)

data class MyContentState(
    val loading: Boolean = true,
    val exercises: List<Exercise> = emptyList(),
    val programs: List<Program> = emptyList(),
    val verification: VerificationStatus = VerificationStatus.NONE,
    val verifiedClaim: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val busy: Boolean = false
)

@HiltViewModel
class MyContentViewModel @Inject constructor(
    private val exercises: ExerciseRepository,
    private val programs: ProgramRepository,
    private val verification: VerificationBackend,
    private val claims: TherapistClaims
) : ViewModel() {
    private val _state = MutableStateFlow(MyContentState())
    val state: StateFlow<MyContentState> = _state.asStateFlow()
    private var uid: String? = null

    fun bind(ownerUid: String) {
        if (uid == ownerUid) return
        uid = ownerUid
        reload()
    }

    fun reload() {
        val owner = uid ?: return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val ex = exercises.myExercises(owner)
            val pr = programs.myPrograms(owner)
            val (status, claim) = resolveVerification(owner)
            _state.update {
                it.copy(
                    loading = false,
                    exercises = (ex as? ContentResult.Ok)?.value ?: it.exercises,
                    programs = (pr as? ContentResult.Ok)?.value ?: it.programs,
                    verification = status ?: it.verification,
                    verifiedClaim = claim,
                    error = (ex.message() ?: pr.message())?.let { "Your content could not be loaded. Check your connection." }
                )
            }
        }
    }

    /**
     * The verification status from the server and whether the sign-in token agrees. The token only picks
     * up a new claim when it is refreshed (about hourly), so when the server says verified (or no longer
     * verified) and the token disagrees, a fresh token is fetched here. A physiotherapist who has just
     * been verified therefore sees it without pressing "Check status"; offline, the cached value is kept.
     */
    private suspend fun resolveVerification(owner: String): Pair<VerificationStatus?, Boolean> {
        val status = runCatching { verification.read(owner).status }.getOrNull()
        val cached = runCatching { claims.isVerifiedTherapist(refresh = false) }.getOrDefault(false)
        val claim = if (status != null && (status == VerificationStatus.VERIFIED) != cached) {
            runCatching { claims.isVerifiedTherapist(refresh = true) }.getOrDefault(cached)
        } else cached
        return status to claim
    }

    /** Re-checks only the verification (when the screen comes back to the front); no loading flicker. */
    fun recheckVerification() {
        val owner = uid ?: return
        viewModelScope.launch {
            val (status, claim) = resolveVerification(owner)
            _state.update { it.copy(verification = status ?: it.verification, verifiedClaim = claim) }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun publishExercise(id: String, publish: Boolean) = act { owner ->
        if (publish) exercises.publish(id, owner) else exercises.unpublish(id, owner)
    }
    fun deleteExercise(id: String) = act { owner -> exercises.delete(id, owner) }
    fun publishProgram(id: String, publish: Boolean) = act { owner ->
        if (publish) programs.publish(id, owner) else programs.unpublish(id, owner)
    }
    fun deleteProgram(id: String) = act { owner -> programs.delete(id, owner) }

    private fun act(block: suspend (String) -> ContentResult<*>) {
        val owner = uid ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val r = block(owner)
            _state.update { it.copy(busy = false, message = r.message()) }
            if (r is ContentResult.Ok) reload()
        }
    }
}

// ---------------------------------------------------------------- Exercise wizard (T060)

enum class AuthoringStep(val title: String) {
    BASICS("Basics"), STEPS("How to do it"), SAFETY("Mistakes and precautions"), DEMO("Demo video"), REVIEW("Review")
}

data class ExerciseEditorState(
    val exercise: Exercise? = null,
    val isNew: Boolean = true,
    val step: AuthoringStep = AuthoringStep.BASICS,
    val wasPublished: Boolean = false,
    /** The demo video chosen in this session, compressed into the app cache. */
    val localDemo: File? = null,
    /** The local demo already uploaded in this session, so saving again does not re-upload it. */
    val uploadedDemo: File? = null,
    val preparingVideo: Boolean = false,
    val saving: Boolean = false,
    val askChangeNote: Boolean = false,
    val changeNote: String = "",
    val message: String? = null,
    val saved: Boolean = false,
    val analysisStarted: Boolean = false,
    /** The AI copilot panel (spec 002 US1). */
    val copilot: CopilotUiState = CopilotUiState()
)

/** State of "Draft with AI" in the exercise editor (spec 002 data-model.md "State: AI draft in the exercise editor"). */
data class CopilotUiState(
    /** Shown only to verified physiotherapists (the server checks the claim too). */
    val available: Boolean = false,
    val notes: String = "",
    val drafting: Boolean = false,
    /** A draft waiting for the therapist's choice because it would replace their text (FR-012). */
    val pendingDraft: ExerciseTextDraft? = null,
    val conflicts: Set<CopilotSection> = emptySet(),
    /** Sections holding AI text that is not yet reviewed; each is labelled "AI draft" (FR-036). */
    val aiSections: Set<CopilotSection> = emptySet(),
    /** The notes seem to contain a date: the therapist is asked before sending (FR-016). */
    val dateWarning: Boolean = false,
    val message: String? = null
) {
    companion object {
        const val MAX_NOTES = 1000
    }
}

@HiltViewModel
class ExerciseEditorViewModel @Inject constructor(
    private val repository: ExerciseRepository,
    private val compressor: VideoCompressor,
    private val workManager: WorkManager,
    private val copilot: CopilotRepository,
    private val claims: TherapistClaims
) : ViewModel() {
    private val _state = MutableStateFlow(ExerciseEditorState())
    val state: StateFlow<ExerciseEditorState> = _state.asStateFlow()
    private var bound: Triple<String, String?, String?>? = null
    internal var clock: () -> Long = System::currentTimeMillis

    /**
     * Opens an existing exercise ([exerciseId]) or a new one. [newSession] identifies one tap on
     * "New exercise": the same value (a recomposition) keeps the draft, a new value starts blank.
     */
    fun bind(uid: String, username: String, exerciseId: String?, newSession: String? = null) {
        val key = Triple(uid, exerciseId, if (exerciseId == null) newSession else null)
        if (bound == key) return
        bound = key
        if (exerciseId == null) {
            _state.value = ExerciseEditorState(
                exercise = Exercise(id = repository.newId(), authorUid = uid, authorUsername = username, title = "", bodyArea = BODY_AREAS.first()),
                isNew = true
            )
            refreshCopilotAvailability()
            return
        }
        _state.value = ExerciseEditorState()
        viewModelScope.launch {
            when (val r = repository.get(exerciseId)) {
                is ContentResult.Ok -> _state.value = ExerciseEditorState(
                    exercise = r.value, isNew = false, wasPublished = r.value.status == PublishStatus.PUBLISHED
                )
                else -> _state.update { it.copy(message = r.message()) }
            }
            refreshCopilotAvailability()
        }
    }

    private fun refreshCopilotAvailability() {
        viewModelScope.launch {
            val verified = runCatching { claims.isVerifiedTherapist(refresh = false) }.getOrDefault(false)
            updateCopilot { copy(available = verified) }
        }
    }

    private fun updateCopilot(change: CopilotUiState.() -> CopilotUiState) =
        _state.update { it.copy(copilot = it.copilot.change()) }

    fun setCopilotNotes(v: String) =
        updateCopilot { copy(notes = v.take(CopilotUiState.MAX_NOTES), dateWarning = false, message = null) }

    /**
     * Asks for an exercise text draft from the notes (spec 002 FR-010). Contact details block the
     * request (the server refuses them too); a date asks the therapist first ([sendAnyway]).
     */
    fun requestDraft(sendAnyway: Boolean = false) {
        val s = _state.value
        val ex = s.exercise ?: return
        val c = s.copilot
        if (!c.available || c.drafting) return
        when {
            ex.title.isBlank() -> return updateCopilot { copy(message = "Add a title first, then draft with AI.") }
            c.notes.isBlank() -> return updateCopilot { copy(message = "Write a few notes for the AI to work from.") }
        }
        val found = CopilotDraft.personalDetails(c.notes)
        if (CopilotDraft.blocksSending(found)) return updateCopilot { copy(message = CopilotMessages.PERSONAL_DETAILS) }
        if (PersonalDetail.DATE in found && !sendAnyway) return updateCopilot { copy(dateWarning = true, message = null) }
        updateCopilot { copy(drafting = true, dateWarning = false, message = null) }
        viewModelScope.launch {
            when (val r = copilot.draftExerciseText(ExerciseTextRequest(ex.title, ex.bodyArea, ex.goal, c.notes))) {
                is CopilotResult.Ok -> {
                    val current = _state.value.exercise ?: return@launch
                    val conflicts = CopilotDraft.conflicts(current, r.value)
                    if (conflicts.isEmpty()) insertDraft(r.value, emptySet())
                    else updateCopilot { copy(drafting = false, pendingDraft = r.value, conflicts = conflicts) }
                }
                // The therapist's text is left as it was (FR-035).
                is CopilotResult.Error -> updateCopilot {
                    copy(drafting = false, message = CopilotMessages.forError(r.error, r.resetsAt))
                }
            }
        }
    }

    /** The therapist's choice for sections where they already wrote text (FR-012). */
    fun resolveDraftConflicts(replace: Boolean) {
        val c = _state.value.copilot
        val draft = c.pendingDraft ?: return
        insertDraft(draft, if (replace) c.conflicts else emptySet())
    }

    private fun insertDraft(draft: ExerciseTextDraft, replace: Set<CopilotSection>) = _state.update { s ->
        val ex = s.exercise ?: return@update s
        val (next, inserted) = CopilotDraft.apply(ex, draft, replace)
        val added = if (inserted.isEmpty()) "Your text was kept; nothing was changed."
        else "AI draft added to: " + CopilotSection.entries.filter { it in inserted }.joinToString(", ") { it.label } +
            ". Check it, then confirm your review in the last step."
        val message = if (draft.withheld.isEmpty()) added else "$added ${CopilotMessages.WITHHELD}"
        s.copy(
            exercise = next, saved = false,
            copilot = s.copilot.copy(
                drafting = false, pendingDraft = null, conflicts = emptySet(),
                aiSections = s.copilot.aiSections + inserted, message = message
            )
        )
    }

    /** "I have reviewed the AI-drafted text" (FR-013): sets or clears the review time. */
    fun setAiReviewed(reviewed: Boolean) = _state.update { s ->
        val ex = s.exercise ?: return@update s
        val next = if (reviewed) CopilotDraft.confirmReview(ex, clock()) else CopilotDraft.withdrawReview(ex)
        s.copy(exercise = next, saved = false, copilot = s.copilot.copy(aiSections = if (reviewed) emptySet() else s.copilot.aiSections))
    }

    fun edit(change: Exercise.() -> Exercise) = _state.update { s -> s.copy(exercise = s.exercise?.change(), message = null, saved = false) }
    fun goTo(step: AuthoringStep) = _state.update { it.copy(step = step, message = null) }
    fun setChangeNote(v: String) = _state.update { it.copy(changeNote = v.take(Exercise.MAX_CHANGE_NOTE + 20)) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    /** Copies (and shrinks) the chosen video into the cache; it is uploaded on save. */
    fun pickVideo(uri: Uri) {
        _state.update { it.copy(preparingVideo = true, message = null) }
        viewModelScope.launch {
            val file = runCatching { compressor.compressVideo(uri) }.getOrNull()
            _state.update {
                it.copy(
                    preparingVideo = false, localDemo = file ?: it.localDemo,
                    message = if (file == null) "This video could not be read. Try another file." else null
                )
            }
        }
    }

    /** Saves (uploading a newly chosen demo first). */
    fun save() {
        if (_state.value.exercise == null || _state.value.saving) return
        viewModelScope.launch { saveNow() }
    }

    /** Saves and returns the saved exercise, or null when it could not be saved (the reason is in the state message). */
    private suspend fun saveNow(): Exercise? {
        val s = _state.value
        val ex = s.exercise ?: return null
        if (s.saving) return null
        _state.update { it.copy(saving = true, message = null) }
        var current = ex
        val demo = s.localDemo
        if (demo != null && demo != s.uploadedDemo) {
            val up = repository.uploadDemo(current.id, current.authorUid, Uri.fromFile(demo))
            if (up !is ContentResult.Ok) {
                _state.update { it.copy(saving = false, message = up.message()) }
                return null
            }
            current = current.copy(demoVideoPath = up.value)
            _state.update { it.copy(uploadedDemo = demo) }
        }
        val r = repository.save(current, s.changeNote.takeIf { it.isNotBlank() })
        _state.update {
            when (r) {
                is ContentResult.Ok -> it.copy(
                    saving = false, exercise = r.value, isNew = false, saved = true, askChangeNote = false,
                    changeNote = "", wasPublished = r.value.status == PublishStatus.PUBLISHED,
                    message = "Saved."
                )
                ContentResult.NeedsChangeNote -> it.copy(saving = false, exercise = current, askChangeNote = true, message = r.message())
                else -> it.copy(saving = false, exercise = current, message = r.message())
            }
        }
        return (r as? ContentResult.Ok)?.value
    }

    /**
     * Starts the on-device analysis of the demo for live feedback (T061). A new exercise is saved first,
     * as a private draft (nothing is published), so the therapist does not have to; if it cannot be
     * saved, for example because the title is empty, the reason is shown and nothing starts.
     */
    fun generateReference(onReview: (Exercise) -> Unit = {}) {
        val s = _state.value
        val demo = s.localDemo
        if (demo == null) {
            _state.update { it.copy(message = "Choose the demo video on this phone first, then generate live feedback.") }
            return
        }
        if (s.saving) return
        viewModelScope.launch {
            val ex = if (_state.value.isNew) saveNow() ?: return@launch else _state.value.exercise ?: return@launch
            ExerciseReferenceWorker.enqueue(workManager, ex.id, demo)
            _state.update { it.copy(analysisStarted = true) }
            onReview(ex)
        }
    }

    /** Opens the live-feedback review; a new exercise is saved first, as a private draft. */
    fun reviewReference(onReview: (Exercise) -> Unit) {
        val s = _state.value
        if (s.saving) return
        viewModelScope.launch {
            val ex = if (_state.value.isNew) saveNow() ?: return@launch else _state.value.exercise ?: return@launch
            onReview(ex)
        }
    }

    companion object {
        val BODY_AREAS = listOf("KNEE", "HIP", "ANKLE_FOOT", "SHOULDER", "ELBOW_WRIST", "BACK", "NECK", "OTHER")
    }
}

// ---------------------------------------------------------------- Reference review (T062)

enum class AnalysisState { WAITING, QUEUED, RUNNING, STALLED, FAILED, READY, UNUSABLE }

/** What the review screen shows for a WorkManager job (pure so it can be tested). */
internal fun analysisFor(state: WorkInfo.State): AnalysisState = when (state) {
    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> AnalysisState.QUEUED
    WorkInfo.State.RUNNING -> AnalysisState.RUNNING
    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> AnalysisState.FAILED
    WorkInfo.State.SUCCEEDED -> AnalysisState.READY
}

/** One person found in the demo video, for the "who is the patient" choice. */
data class DemoPerson(
    val trackId: String,
    val label: String,
    /** How long they are in view, in seconds. */
    val secondsInView: Int,
    /** Their pose at one moment, fitted to a unit box for a small card; empty when it cannot be drawn. */
    val figure: List<Float>
)

data class ReferenceReviewState(
    val analysis: AnalysisState = AnalysisState.WAITING,
    /** Fraction 0..1 of the demo analysed, or null before the first report. */
    val progress: Float? = null,
    val failure: String? = null,
    val proposal: ReferenceProposal? = null,
    /** Everyone found in the demo when there is more than one; the therapist picks the patient. */
    val people: List<DemoPerson> = emptyList(),
    /** How many people the analysis found in the demo (0 until it has been read). */
    val peopleFound: Int = 0,
    val chosenPersonId: String? = null,
    val model: RepModel? = null,
    val previewReps: Int = 0,
    /** The form rules as the therapist edited them (T154); these are what gets approved. */
    val rules: List<FormRule> = emptyList(),
    val humanCount: String = "",
    val cameraHint: String = "",
    val saving: Boolean = false,
    val message: String? = null,
    val done: Boolean = false
) {
    val humanCountValue: Int? get() = humanCount.toIntOrNull()
    val ruleProblems: List<String> get() = RuleEdits.problems(rules)
    /** Why "Approve live feedback" is disabled, in plain words; null when it is enabled or still saving. */
    val approveBlocker: String?
        get() {
            if (model == null || saving) return null
            val human = humanCountValue
            return when {
                ruleProblems.isNotEmpty() -> "Fill in the empty form check cue above, or remove that check."
                human == null -> "Enter how many repetitions you did in the demo."
                human < RepCountCheck.MIN_HUMAN_REPS -> "Enter how many repetitions you did (at least ${RepCountCheck.MIN_HUMAN_REPS})."
                !RepCountCheck.passes(previewReps, human) ->
                    "Your count ($human) is more than 10% away from the app's count ($previewReps)" +
                        (if (human < 10) ", and with fewer than 10 repetitions the counts must match exactly" else "") +
                        ". Adjust the lines above, or enter the number you really did."
                else -> null
            }
        }

    /** SC-002 gate: counter within 10 percent of the reps a person counted (at least 1); every rule has a cue. */
    val canApprove: Boolean
        get() = model != null && !saving && ruleProblems.isEmpty() &&
            (humanCountValue?.let { RepCountCheck.passes(previewReps, it) } ?: false)
}

@HiltViewModel
class ReferenceReviewViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ExerciseRepository,
    private val workManager: WorkManager,
    @DefaultDispatcher private val default: CoroutineDispatcher
) : ViewModel() {
    /** How long queued or running work may show no change before the screen offers a retry. */
    internal var stallMs: Long = STALL_MS
    private val _state = MutableStateFlow(ReferenceReviewState())
    val state: StateFlow<ReferenceReviewState> = _state.asStateFlow()
    private var exerciseId: String? = null
    private var uid: String? = null
    private var previewJob: Job? = null
    private var demoTracks: List<com.example.physiolens.posedetection.PoseTrack> = emptyList()
    private var demoFps: Int = 10

    fun bind(ownerUid: String, id: String) {
        if (exerciseId == id && uid == ownerUid) return
        exerciseId = id
        uid = ownerUid
        _state.value = ReferenceReviewState()
        viewModelScope.launch {
            // collectLatest: every change of state or progress restarts the stall timer below.
            workManager.getWorkInfosForUniqueWorkFlow(ExerciseReferenceWorker.workName(id)).collectLatest { infos ->
                val info = infos.firstOrNull()
                when {
                    info == null -> loadDraft(id)
                    info.state == WorkInfo.State.SUCCEEDED -> loadDraft(id)
                    info.state == WorkInfo.State.FAILED || info.state == WorkInfo.State.CANCELLED -> _state.update {
                        it.copy(analysis = AnalysisState.FAILED, failure = info.outputData.getString(ExerciseReferenceWorker.KEY_FAILURE)
                            ?: "The demo video could not be analysed.")
                    }
                    else -> {
                        val p = info.progress.getFloat(ExerciseReferenceWorker.KEY_PROGRESS, -1f).takeIf { it >= 0f }
                        _state.update { it.copy(analysis = analysisFor(info.state), progress = p, failure = null) }
                        // Neither queued nor running work has moved for stallMs: say so instead of spinning for ever.
                        delay(stallMs)
                        _state.update { it.copy(analysis = AnalysisState.STALLED) }
                    }
                }
            }
        }
    }

    private suspend fun loadDraft(id: String) {
        if (_state.value.proposal != null) return
        val file = ExerciseReferenceWorker.draftFile(context, id)
        var people: List<DemoPerson> = emptyList()
        var chosen: String? = null
        var found = 0
        val result = withContext(default) {
            runCatching {
                val template = PoseTemplateJson.fromJson(file.readText())
                val tracks = template.availableTracks()
                val first = template.resolveTrack(null)
                demoTracks = tracks
                found = tracks.size
                demoFps = template.fps.coerceAtLeast(1)
                chosen = first?.trackId
                people = if (tracks.size > 1) peopleFrom(template) else emptyList()
                ReferenceProposer.propose(first?.frames.orEmpty())
            }.getOrNull()
        }
        _state.update {
            when (result) {
                null -> it.copy(analysis = if (file.exists()) AnalysisState.FAILED else AnalysisState.WAITING,
                    failure = if (file.exists()) "The analysis could not be read. Generate it again." else null)
                is ProposalResult.Unusable -> it.copy(analysis = AnalysisState.UNUSABLE, failure = result.reason)
                is ProposalResult.Proposed -> it.copy(
                    analysis = AnalysisState.READY, proposal = result.proposal, model = result.proposal.repModel,
                    previewReps = result.proposal.previewReps,
                    rules = result.proposal.formRules,
                    people = people, chosenPersonId = chosen, peopleFound = found
                )
            }
        }
    }

    private fun peopleFrom(template: com.example.physiolens.posedetection.PoseTemplate): List<DemoPerson> {
        val shown = template.selectionPreview?.candidates.orEmpty().associate { it.trackId to it.landmarks }
        return template.availableTracks().map { track ->
            val pose = shown[track.trackId]
                ?: track.frames.firstOrNull { PoseSkeleton.fitToUnitBox(it.landmarks).isNotEmpty() }?.landmarks.orEmpty()
            DemoPerson(
                trackId = track.trackId,
                label = track.label.ifBlank { track.trackId },
                secondsInView = (track.frames.size / template.fps.coerceAtLeast(1)),
                figure = PoseSkeleton.fitToUnitBox(pose)
            )
        }
    }

    /**
     * The therapist says which person in the demo is the patient: the reference is proposed again
     * from that person's movement (earlier rule edits are replaced).
     */
    fun choosePerson(trackId: String) {
        val s = _state.value
        if (trackId == s.chosenPersonId) return
        val track = demoTracks.firstOrNull { it.trackId == trackId } ?: return
        previewJob?.cancel()
        viewModelScope.launch {
            val result = withContext(default) { ReferenceProposer.propose(track.frames) }
            _state.update {
                when (result) {
                    is ProposalResult.Proposed -> it.copy(
                        chosenPersonId = trackId, proposal = result.proposal, model = result.proposal.repModel,
                        previewReps = result.proposal.previewReps, rules = result.proposal.formRules, message = null
                    )
                    is ProposalResult.Unusable -> it.copy(
                        message = "This person could not be followed well enough: ${result.reason}"
                    )
                }
            }
        }
    }

    /** Changes a threshold (dragging the chart line or a slider) and recounts the demo. */
    fun adjust(change: RepModel.() -> RepModel) {
        val s = _state.value
        val proposal = s.proposal ?: return
        val next = s.model?.change()?.sanitized() ?: return
        _state.update { it.copy(model = next) }
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val count = withContext(default) { ReferenceProposer.previewCount(proposal.frames, next) }
            _state.update { if (it.model == next) it.copy(previewReps = count) else it }
        }
    }

    /**
     * Counts with another joint (T154): its own thresholds, chart and preview, and form rules
     * proposed again for that choice (earlier rule edits are replaced).
     */
    fun choosePrimary(joints: List<com.example.physiolens.exercise.LandmarkName>) {
        val s = _state.value
        val next = s.proposal?.withPrimary(joints) ?: return
        previewJob?.cancel()
        _state.update {
            it.copy(proposal = next, model = next.repModel, previewReps = next.previewReps, rules = next.formRules, message = null)
        }
    }

    fun editRuleCue(id: String, text: String) = _state.update { s ->
        // Raw text while typing (trimming here would drop the space between words); trimmed on approval.
        s.copy(rules = s.rules.map { if (it.id == id) it.copy(cue = text.take(ExerciseReferenceParser.MAX_CUE_LENGTH)) else it })
    }

    fun setRuleRange(id: String, min: Double, max: Double) = _state.update { s ->
        s.copy(rules = s.rules.map { if (it.id == id) RuleEdits.withRange(it, min, max) else it })
    }

    fun removeRule(id: String) = _state.update { s -> s.copy(rules = RuleEdits.remove(s.rules, id)) }

    fun setHumanCount(v: String) = _state.update { it.copy(humanCount = v.filter(Char::isDigit).take(3)) }
    fun setCameraHint(v: String) = _state.update { it.copy(cameraHint = v.take(200)) }

    /** Tries the analysis again with the video kept from the last attempt, if it is still there. */
    fun retryAnalysis() {
        val id = exerciseId ?: return
        val video = runCatching { File(ExerciseReferenceWorker.sourceNote(context.cacheDir, id).readText()) }.getOrNull()
        if (video == null || !video.isFile) {
            _state.update {
                it.copy(
                    analysis = AnalysisState.FAILED,
                    failure = "The demo video is no longer on this phone. Open the exercise, choose the demo again and tap \"Generate from demo\"."
                )
            }
            return
        }
        _state.update { it.copy(analysis = AnalysisState.QUEUED, progress = null, failure = null) }
        ExerciseReferenceWorker.enqueue(workManager, id, video)
    }

    /** Approves: writes the reference file and marks the exercise "live feedback available". */
    fun approve() {
        val s = _state.value
        val id = exerciseId ?: return
        val owner = uid ?: return
        val proposal = s.proposal ?: return
        val model = s.model ?: return
        if (!s.canApprove) return
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val r = repository.approveReference(id, owner) { version ->
                ExerciseReferenceJson.toJson(
                    proposal.toReference(id, version, owner, System.currentTimeMillis(), s.cameraHint, repModel = model, formRules = s.rules.map { RuleEdits.withCue(it, it.cue) })
                ).toByteArray(Charsets.UTF_8)
            }
            _state.update { it.copy(saving = false, message = r.message(), done = r is ContentResult.Ok) }
        }
    }

    /** "Timer only": no live feedback for this exercise (FR-014). */
    fun timerOnly() {
        val id = exerciseId ?: return
        val owner = uid ?: return
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val r = repository.markTimerOnly(id, owner)
            _state.update { it.copy(saving = false, message = r.message(), done = r is ContentResult.Ok) }
        }
    }

    companion object {
        /** A 14 second demo takes well under a minute; two minutes without any progress is a stall. */
        const val STALL_MS = 120_000L
        /**
         * Keeps an edited model valid for the reference parser (start and peak more than twice the
         * tolerance apart, tolerance at least 1 degree). Returns null for an edit that cannot be
         * made valid (start and peak 2 degrees apart or less); the screen then keeps the last model.
         */
        fun RepModel.sanitized(): RepModel? {
            val start = startAngleDeg.coerceIn(0.0, 180.0)
            val peak = peakAngleDeg.coerceIn(0.0, 180.0)
            if (kotlin.math.abs(start - peak) <= 2.0) return null
            val maxTol = ((kotlin.math.abs(start - peak) / 2.0) - 0.5).coerceAtLeast(1.0)
            return copy(
                startAngleDeg = start, peakAngleDeg = peak,
                toleranceDeg = toleranceDeg.coerceIn(1.0, minOf(45.0, maxTol)),
                minRepDurationMs = minRepDurationMs.coerceIn(0L, 10_000L),
                holdMs = holdMs.coerceIn(0L, 60_000L)
            )
        }
    }
}

// ---------------------------------------------------------------- Program builder (T064)

data class ProgramBuilderState(
    val program: Program? = null,
    val isNew: Boolean = true,
    val wasPublished: Boolean = false,
    val week: Int = 0,
    val available: List<Exercise> = emptyList(),
    val saving: Boolean = false,
    val askChangeNote: Boolean = false,
    val changeNote: String = "",
    val message: String? = null
)

@HiltViewModel
class ProgramBuilderViewModel @Inject constructor(
    private val repository: ProgramRepository
) : ViewModel() {
    private val _state = MutableStateFlow(ProgramBuilderState())
    val state: StateFlow<ProgramBuilderState> = _state.asStateFlow()
    private var bound: Triple<String, String?, String?>? = null

    /** As [ExerciseEditorViewModel.bind]: a new [newSession] value starts a blank program. */
    fun bind(uid: String, username: String, programId: String?, newSession: String? = null) {
        val key = Triple(uid, programId, if (programId == null) newSession else null)
        if (bound == key) return
        bound = key
        _state.value = ProgramBuilderState()
        viewModelScope.launch {
            val available = (repository.usableExercises(uid) as? ContentResult.Ok)?.value.orEmpty()
            if (programId == null) {
                _state.value = ProgramBuilderState(
                    program = Program(
                        id = repository.newId(), authorUid = uid, authorUsername = username, title = "",
                        bodyArea = ExerciseEditorViewModel.BODY_AREAS.first(), durationWeeks = 1,
                        weeks = listOf(ProgramWeek(days = listOf(ProgramDay())))
                    ),
                    available = available
                )
            } else {
                when (val r = repository.get(programId)) {
                    is ContentResult.Ok -> _state.value = ProgramBuilderState(
                        program = r.value, isNew = false, wasPublished = r.value.status == PublishStatus.PUBLISHED, available = available
                    )
                    else -> _state.update { it.copy(message = r.message(), available = available) }
                }
            }
        }
    }

    fun edit(change: Program.() -> Program) = _state.update { s -> s.copy(program = s.program?.change(), message = null) }
    fun setChangeNote(v: String) = _state.update { it.copy(changeNote = v.take(Program.MAX_CHANGE_NOTE + 20)) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun selectWeek(index: Int) = _state.update { s ->
        val count = s.program?.weeks?.size ?: 0
        s.copy(week = index.coerceIn(0, (count - 1).coerceAtLeast(0)))
    }

    /** Sets the duration; weeks are added (copying the last week) or removed to match (FR-033). */
    fun setDuration(weeks: Int) = edit {
        val n = weeks.coerceIn(1, 26)
        val list = this.weeks.toMutableList()
        while (list.size < n) list += list.lastOrNull() ?: ProgramWeek(days = listOf(ProgramDay()))
        while (list.size > n) list.removeAt(list.lastIndex)
        copy(durationWeeks = n, weeks = list)
    }.also { selectWeek(_state.value.week) }

    private fun updateWeek(change: ProgramWeek.() -> ProgramWeek) = edit {
        val w = _state.value.week
        copy(weeks = weeks.mapIndexed { i, week -> if (i == w) week.change() else week })
    }

    fun addDay() = updateWeek { if (days.size >= 7) this else copy(days = days + ProgramDay()) }
    fun removeDay(day: Int) = updateWeek { copy(days = days.filterIndexed { i, _ -> i != day }) }
    fun toggleRestDay(weekday: Int) = updateWeek {
        copy(restDays = if (weekday in restDays) restDays - weekday else (restDays + weekday).sorted())
    }

    fun addItem(day: Int, exercise: Exercise) = updateWeek {
        copy(days = days.mapIndexed { i, d ->
            if (i == day) d.copy(items = d.items + ProgramItem(exercise.id, exercise.version, sets = 2, reps = 10, restSeconds = 30)) else d
        })
    }

    fun removeItem(day: Int, item: Int) = updateWeek {
        copy(days = days.mapIndexed { i, d -> if (i == day) d.copy(items = d.items.filterIndexed { j, _ -> j != item }) else d })
    }

    fun updateItem(day: Int, item: Int, change: ProgramItem.() -> ProgramItem) = updateWeek {
        copy(days = days.mapIndexed { i, d ->
            if (i == day) d.copy(items = d.items.mapIndexed { j, it -> if (j == item) it.change().clamped() else it }) else d
        })
    }

    fun copyPreviousWeek() {
        val w = _state.value.week
        if (w == 0) return
        edit { copy(weeks = weeks.mapIndexed { i, week -> if (i == w) weeks[w - 1] else week }) }
    }

    fun save() {
        val s = _state.value
        val p = s.program ?: return
        if (s.saving) return
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val r = repository.save(p, s.changeNote.takeIf { it.isNotBlank() })
            _state.update {
                when (r) {
                    is ContentResult.Ok -> it.copy(saving = false, program = r.value, isNew = false, askChangeNote = false,
                        changeNote = "", wasPublished = r.value.status == PublishStatus.PUBLISHED, message = "Saved.")
                    ContentResult.NeedsChangeNote -> it.copy(saving = false, askChangeNote = true, message = r.message())
                    else -> it.copy(saving = false, message = r.message())
                }
            }
        }
    }

    fun setVisibility(v: Visibility) = edit { copy(visibility = v) }

    companion object {
        /** Keeps item targets inside data-model.md limits while editing (sets 1-10, reps 1-50, hold 0-120 s). */
        fun ProgramItem.clamped() = copy(
            sets = sets.coerceIn(1, 10), reps = reps.coerceIn(1, 50),
            holdSeconds = holdSeconds.coerceIn(0, 120), restSeconds = restSeconds.coerceIn(0, 600)
        )

        val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    }
}

/** True when the exercise can be marked live (an approved reference exists). */
val Exercise.hasLiveFeedback: Boolean get() = feedbackMode == FeedbackMode.LIVE && !referencePath.isNullOrBlank()
