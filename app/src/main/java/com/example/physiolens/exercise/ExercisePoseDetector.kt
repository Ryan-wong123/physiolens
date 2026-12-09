package com.example.physiolens.exercise

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import com.example.physiolens.posedetection.ImageProxyUtils
import com.example.physiolens.posedetection.PoseLandmarkerHelper

/**
 * Pose detection for the live exercise screen. Up to [MAX_PEOPLE] people are detected so the
 * session can follow the one nearest the centre (spec edge case: several people).
 *
 * Privacy (FR-025, SC-010): each camera frame is converted to a bitmap in memory, passed to the
 * on-device model and dropped. Only the landmark numbers leave this class; nothing is written
 * to storage or sent anywhere.
 */
class ExercisePoseDetector(context: Context) : AutoCloseable {

    private val helper = PoseLandmarkerHelper(
        context = context.applicationContext,
        modelAssetPath = MODEL_ASSET,
        maxPoses = MAX_PEOPLE,
        minPoseDetectionConfidence = MIN_CONFIDENCE,
        minPosePresenceConfidence = MIN_CONFIDENCE,
        minTrackingConfidence = MIN_CONFIDENCE,
        useGpu = false // the GPU delegate took about 50 s to start on every launch (SM-A576B); the CPU starts at once and keeps up (34 ms per frame)
    )
    private var closed = false

    /** Landmarks of every person found (flattened 33 x 4), or an empty list. Call off the main thread. */
    @Synchronized
    fun detect(bitmap: Bitmap): List<List<Float>> {
        if (closed) return emptyList()
        val result = runCatching { helper.detect(bitmap) }.getOrNull() ?: return emptyList()
        return result.landmarks().mapNotNull { pose ->
            if (pose.isEmpty()) return@mapNotNull null
            val flat = ArrayList<Float>(pose.size * 4)
            for (landmark in pose) {
                flat.add(landmark.x())
                flat.add(landmark.y())
                flat.add(landmark.z())
                flat.add(landmark.visibility().orElse(1.0f))
            }
            flat
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { helper.close() }
    }

    companion object {
        /** The full model: better joint angles than lite at about 10 detections per second (progress.md, T003). */
        const val MODEL_ASSET = "pose_landmarker_full.task"
        const val MAX_PEOPLE = 2
        const val MIN_CONFIDENCE = 0.5f
    }
}

/**
 * The camera frame turned upright, **not** mirrored. Unlike the dance screen, the exercise
 * screen keeps the real image orientation so MediaPipe's LEFT and RIGHT match the user's own
 * left and right (reference files name joints by side). The preview is mirrored for display
 * only, and the skeleton overlay mirrors x to match it.
 */
fun ImageProxy.toUprightBitmap(): Bitmap {
    val bmp = ImageProxyUtils.toBitmap(this)
    val rotation = imageInfo.rotationDegrees
    if (rotation == 0) return bmp
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
}
