package com.example.physiolens.exercise

import android.content.Context
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.physiolens.core.database.di.DefaultDispatcher
import com.example.physiolens.posedetection.GpuSupport
import com.example.physiolens.safety.PainStopFlow
import com.example.physiolens.safety.PainStopState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the live session screen is. */
enum class LiveStage {
    /** Loading the reference file and the pose model. */
    LOADING,

    /** Camera permission not granted (yet); the screen offers to ask again or use timer mode. */
    NEEDS_CAMERA,

    /** The camera session is running (or paused). */
    LIVE,

    /** Live feedback cannot run for this exercise now; the screen offers timer mode. */
    UNAVAILABLE,

    /** Finished and saved on this phone; the summary is shown. */
    SAVED,

    /** Thrown away by the user; the screen closes. */
    DISCARDED
}

data class ExerciseSessionScreenState(
    val exercise: Exercise? = null,
    val stage: LiveStage = LiveStage.LOADING,
    val cameraHint: String = "",
    val live: LiveExerciseUiState = LiveExerciseUiState(),
    val audioOn: Boolean = true,
    val saved: SavedSession? = null,
    /** Why live feedback is unavailable (shown with the timer-mode offer). */
    val unavailableReason: String? = null,
    val usesMirroredSide: Boolean = false
)

/**
 * The live exercise screen (T042): loads the reference and the pose model, feeds camera
 * frames to an [ExerciseSessionController], speaks cues, pauses on interruptions (T046) and
 * saves the result on the phone first, syncing afterwards (T047). Camera frames arrive on the
 * camera analysis thread through [onCameraFrame]; everything else runs on the main thread.
 */
@HiltViewModel
class ExerciseSessionViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val catalog: ExerciseCatalog,
    private val repository: ExerciseSessionRepository,
    private val audioPrefs: ExerciseAudioPreferences,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _state = MutableStateFlow(ExerciseSessionScreenState())
    val state: StateFlow<ExerciseSessionScreenState> = _state.asStateFlow()

    @Volatile private var controller: ExerciseSessionController? = null
    @Volatile private var detector: ExercisePoseDetector? = null
    private var audio: AudioCues? = null
    private var uid: String? = null

    /** The program enrollment this session counts towards, set by [bind] (null for a single exercise). */
    private var enrollmentId: String? = null
    private var reference: ExerciseReference? = null
    private var wallStartMs = 0L
    private var controllerJob: Job? = null
    private var detectorJob: Job? = null

    init {
        viewModelScope.launch {
            audioPrefs.enabled.collectLatest { on ->
                audio?.enabled = on
                _state.update { it.copy(audioOn = on) }
            }
        }
    }

    /** The pain flow of the running session (shown by the screen's pain dialog). */
    val painFlow: PainStopFlow? get() = controller?.painFlow

    /**
     * Opens [exercise] for [ownerUid]. Calling it again for the same exercise does nothing, even
     * with a newer version: a session keeps the version (and reference file) it started with
     * (FR-095, research R5). The saved record names that version.
     */
    fun bind(ownerUid: String, exercise: Exercise, enrollmentId: String? = null) {
        if (keepsCurrentSession(_state.value.exercise, uid, exercise, ownerUid)) return
        release()
        uid = ownerUid
        this.enrollmentId = enrollmentId
        _state.value = ExerciseSessionScreenState(exercise = exercise, audioOn = _state.value.audioOn)
        viewModelScope.launch {
            val parsed = catalog.reference(exercise)
            val ref = (parsed as? ReferenceParseResult.Success)?.reference
            if (ref == null) {
                _state.update {
                    it.copy(stage = LiveStage.UNAVAILABLE, unavailableReason = MSG_NO_REFERENCE)
                }
                return@launch
            }
            reference = ref
            _state.update { it.copy(cameraHint = ref.framing.cameraHint, stage = LiveStage.NEEDS_CAMERA) }
            // Repeat any earlier sync that did not finish.
            launch { runCatching { repository.syncPending(ownerUid) } }
        }
    }

    /** The camera permission answer. Granted: load the pose model and start. */
    fun onCameraPermissionResult(granted: Boolean) {
        val ref = reference ?: return
        if (!granted) {
            _state.update { it.copy(stage = LiveStage.NEEDS_CAMERA) }
            return
        }
        if (controller != null || detectorJob?.isActive == true) return
        // Loading the model can take a long while the first time after an install (the GPU compiles
        // its kernels once); show progress instead of the permission screen that looks unresponsive.
        _state.update { it.copy(stage = LiveStage.LOADING) }
        detectorJob = viewModelScope.launch {
            var loaded: ExercisePoseDetector? = null
            try {
                loaded = withContext(defaultDispatcher) { runCatching { ExercisePoseDetector(appContext) }.getOrNull() }
                if (loaded == null) {
                    _state.update { it.copy(stage = LiveStage.UNAVAILABLE, unavailableReason = MSG_NO_MODEL) }
                    return@launch
                }
                startLive(ref, loaded)
                loaded = null
            } finally {
                loaded?.close()
            }
        }
    }

    private fun startLive(ref: ExerciseReference, loadedDetector: ExercisePoseDetector) {
        val cues = AudioCues(appContext).also { it.enabled = _state.value.audioOn }
        audio = cues
        val c = ExerciseSessionController(
            reference = ref,
            gpuAvailable = false, // the detector runs on the CPU (see ExercisePoseDetector)
            onSpeak = { cue -> cues.speak(cue) }
        )
        wallStartMs = System.currentTimeMillis()
        detector = loadedDetector
        controller = c
        _state.update { it.copy(stage = LiveStage.LIVE) }
        controllerJob = viewModelScope.launch {
            c.state.collectLatest { live ->
                _state.update { it.copy(live = live) }
                if (live.result != null && _state.value.saved == null) save(live.result)
                if (live.discarded) {
                    _state.update { it.copy(stage = LiveStage.DISCARDED) }
                }
            }
        }
    }

    /** False when a frame would be ignored, so the camera can skip converting it. */
    val acceptsFrames: Boolean
        get() = controller?.shouldAnalyseCheapCheck() == true && detector != null

    /** Detects and processes one camera frame. Call from the camera analysis thread. */
    fun onCameraFrame(image: ImageProxy) {
        val c = controller ?: return
        val d = detector ?: return
        val t = SystemClock.elapsedRealtime()
        if (!c.shouldAnalyse(t)) return
        val bitmap = image.toUprightBitmap()
        val started = SystemClock.elapsedRealtime()
        val people = d.detect(bitmap)
        val latency = SystemClock.elapsedRealtime() - started
        val aspect = if (bitmap.height > 0) bitmap.width.toFloat() / bitmap.height else 1f
        c.onDetection(t, people, aspect, latency)
    }

    fun pause() {
        controller?.pause(SystemClock.elapsedRealtime(), PauseReason.USER)
        audio?.silence()
    }

    fun resume() {
        controller?.resume(SystemClock.elapsedRealtime())
    }

    /** The app went to the background (call, app switch): pause and ask on return. */
    fun onInterrupted() {
        controller?.onInterrupted(SystemClock.elapsedRealtime())
        audio?.silence()
    }

    fun discard() {
        controller?.discard()
    }

    fun reportPain() {
        controller?.reportPain(SystemClock.elapsedRealtime())
        audio?.silence()
    }

    fun onPainFinished(finished: PainStopState.Finished) {
        controller?.onPainFinished(SystemClock.elapsedRealtime(), finished)
    }

    /** "Finish": ends the session and saves it. */
    fun finish() {
        controller?.finish(SystemClock.elapsedRealtime())
    }

    fun setAudio(on: Boolean) {
        audio?.enabled = on
        viewModelScope.launch { audioPrefs.setEnabled(on) }
    }

    private fun save(result: LiveSessionResult) {
        // One record per session, however the end was reached (finish, pain stop, leaving the tab).
        if (_state.value.saved != null) return
        val owner = uid ?: return
        val exercise = _state.value.exercise ?: return
        val s = result.summary
        val record = ExerciseSessionRecord.create(
            ownerUid = owner,
            exerciseId = exercise.id,
            exerciseVersion = exercise.version,
            startedAt = wallStartMs,
            durationMs = s.activeDurationMs,
            mode = SessionMode.LIVE,
            repsTotal = s.repsTotal,
            repsGood = s.repsGood,
            formScore = s.formScore,
            romDegrees = s.romDegrees,
            painEvents = result.painEvents,
            enrollmentId = enrollmentId,
            timeline = s.timeline
        )
        _state.update { it.copy(saved = SavedSession(record, synced = false, endedByPain = result.endedByPain)) }
        // The camera and the model are no longer needed.
        releaseCamera()
        viewModelScope.launch {
            // Saving is not tied to this screen: it finishes even if the user has already left.
            repository.saveLocally(record)
            updateIfSame(record) { it.copy(stage = LiveStage.SAVED) }
            runCatching { repository.syncPending(owner) }
            val synced = runCatching { repository.isSynced(owner, record.sessionId) }.getOrDefault(false)
            updateIfSame(record) { st -> st.copy(saved = st.saved?.copy(synced = synced)) }
        }
    }

    /** Changes the screen state only while it still shows [record] (not after [close]). */
    private fun updateIfSame(record: ExerciseSessionRecord, change: (ExerciseSessionScreenState) -> ExerciseSessionScreenState) {
        _state.update { if (it.saved?.record?.sessionId == record.sessionId) change(it) else it }
    }

    private fun releaseCamera() {
        detectorJob?.cancel()
        detectorJob = null
        detector?.close()
        detector = null
    }

    /** Ends this screen: frees the camera model and the voice. */
    fun release() {
        controllerJob?.cancel()
        controllerJob = null
        releaseCamera()
        controller = null
        reference = null
        audio?.release()
        audio = null
    }

    /**
     * The user left the Exercises tab in the middle of a session without finishing or discarding.
     * Reps already done are kept (saved like "Finish"); a session with no reps is dropped.
     */
    fun abandon() {
        val c = controller
        if (c != null && _state.value.saved == null && !c.state.value.discarded) {
            val result = c.finish(SystemClock.elapsedRealtime())
            if (result != null && result.summary.repsTotal > 0) save(result)
        }
        close()
    }

    /** Leaves the session screen: frees everything and forgets the session, so the next one starts fresh. */
    fun close() {
        release()
        uid = null
        _state.value = ExerciseSessionScreenState(audioOn = _state.value.audioOn)
    }

    override fun onCleared() {
        release()
    }

    companion object {
        const val MSG_NO_REFERENCE = "Live feedback is not available for this exercise right now."
        const val MSG_NO_MODEL = "The camera feedback could not start on this phone."

        /**
         * True when [incoming] is the exercise already open for the same user, so the running
         * session stays as it is. A newer published version of that exercise does not replace a
         * session in progress (FR-095); it is picked up the next time the exercise is opened.
         */
        fun keepsCurrentSession(current: Exercise?, currentUid: String?, incoming: Exercise, incomingUid: String): Boolean =
            current != null && current.id == incoming.id && currentUid == incomingUid
    }
}

/** A cheap check for the camera thread: false while paused, ended or discarded. */
private fun ExerciseSessionController.shouldAnalyseCheapCheck(): Boolean {
    val s = state.value
    return s.result == null && !s.discarded && s.pausedFor == null
}
