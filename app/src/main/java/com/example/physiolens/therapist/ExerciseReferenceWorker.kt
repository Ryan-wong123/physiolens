package com.example.physiolens.therapist

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.physiolens.R
import com.example.physiolens.notification.NotificationChannels
import com.example.physiolens.posedetection.PoseTemplate
import com.example.physiolens.posedetection.PoseTemplateJson
import com.example.physiolens.posedetection.VideoPoseTemplateGenerator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File

/**
 * T061 (research R7, FR-093): analyses a physiotherapist's demo video on the device and keeps
 * its pose track as a **local draft** for the reference review screen. Adapted from the dance
 * `VideoTemplateGenerationWorker` (same generator, foreground notification and retry policy);
 * the difference is that nothing is uploaded here: a reference file reaches Storage only after
 * the therapist approves it (T062, [ExerciseRepository.approveReference]).
 *
 * The video is the therapist's own demo, already copied to the app's cache by the authoring
 * wizard; it is read from that file and never re-encoded or sent anywhere by this worker.
 */
@HiltWorker
class ExerciseReferenceWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val generator: VideoPoseTemplateGenerator
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, NotificationChannels.EXERCISE_ANALYSIS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle("Preparing live feedback")
            .setContentText("Analysing your demo video. This can take a few minutes.")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    override suspend fun doWork(): Result {
        val exerciseId = inputData.getString(KEY_EXERCISE_ID)?.takeIf { SAFE_ID.matches(it) } ?: return Result.failure()
        val videoPath = inputData.getString(KEY_VIDEO_PATH) ?: return Result.failure()
        val video = File(videoPath)
        if (!video.isFile || !video.canonicalPath.startsWith(applicationContext.cacheDir.canonicalPath)) return Result.failure()

        runCatching { setForeground(getForegroundInfo()) }
        setProgressAsync(workDataOf(KEY_PROGRESS to 0f))
        val result = generator.generate(
            videoUriString = Uri.fromFile(video).toString(), fps = ANALYSIS_FPS,
            onProgress = { setProgressAsync(workDataOf(KEY_PROGRESS to it.coerceIn(0f, 1f))) }
        )
        return result.fold(
            onSuccess = { template ->
                val frames = template.resolveTrack(null)?.frames.orEmpty()
                if (frames.isEmpty()) {
                    Result.failure(workDataOf(KEY_FAILURE to "No person was found in the demo video."))
                } else {
                    // Keep every person found (a helper may be in the demo) so the therapist can say who the patient is.
                    val chosen = template.resolveTrack(null)!!
                    val others = template.availableTracks().filter { it.trackId != chosen.trackId }.take(MAX_PEOPLE - 1)
                    val draft = PoseTemplate(
                        fps = template.fps,
                        tracks = listOf(chosen) + others,
                        defaultTrackId = chosen.trackId,
                        selectionPreview = template.selectionPreview
                    )
                    draftFile(applicationContext, exerciseId).apply {
                        parentFile?.mkdirs()
                        writeText(PoseTemplateJson.toJson(draft))
                    }
                    Result.success()
                }
            },
            onFailure = {
                if (runAttemptCount < 2) Result.retry()
                else Result.failure(workDataOf(KEY_FAILURE to "The demo video could not be analysed."))
            }
        )
    }

    companion object {
        const val KEY_EXERCISE_ID = "exercise_id"
        const val KEY_VIDEO_PATH = "video_path"
        const val KEY_FAILURE = "failure"
        /** Fraction (0..1) of the demo analysed so far, published as WorkManager progress. */
        const val KEY_PROGRESS = "progress"
        private const val NOTIFICATION_ID = 4_202
        /** Matches the measured pipeline (about 10 detections per second, progress.md T003). */
        const val ANALYSIS_FPS = 10
        /** The most people kept from a demo video. */
        const val MAX_PEOPLE = 4
        private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,128}")

        fun workName(exerciseId: String) = "exercise-reference-$exerciseId"

        /** The local draft pose track for [exerciseId] (app-private storage, never uploaded as is). */
        fun draftFile(context: Context, exerciseId: String): File =
            File(File(context.filesDir, "reference-drafts"), "$exerciseId.json")

        /** Remembers which cached video belongs to [exerciseId] so the review screen can retry. */
        fun sourceNote(cacheDir: File, exerciseId: String) = File(cacheDir, "reference-src-$exerciseId.txt")

        /** Starts (or restarts) the analysis of [video] for [exerciseId]. */
        fun enqueue(workManager: WorkManager, exerciseId: String, video: File) {
            runCatching { video.parentFile?.let { sourceNote(it, exerciseId).writeText(video.absolutePath) } }
            val request = OneTimeWorkRequestBuilder<ExerciseReferenceWorker>()
                .setInputData(workDataOf(KEY_EXERCISE_ID to exerciseId, KEY_VIDEO_PATH to video.absolutePath))
                .build()
            workManager.enqueueUniqueWork(workName(exerciseId), ExistingWorkPolicy.REPLACE, request)
        }
    }
}
