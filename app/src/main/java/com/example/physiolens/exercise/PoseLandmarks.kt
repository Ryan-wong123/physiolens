package com.example.physiolens.exercise

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * The 33 MediaPipe pose landmarks, in model order. Reference files name joints with these
 * names (contracts/exercise-reference-format.md).
 */
enum class LandmarkName {
    NOSE,
    LEFT_EYE_INNER, LEFT_EYE, LEFT_EYE_OUTER,
    RIGHT_EYE_INNER, RIGHT_EYE, RIGHT_EYE_OUTER,
    LEFT_EAR, RIGHT_EAR,
    MOUTH_LEFT, MOUTH_RIGHT,
    LEFT_SHOULDER, RIGHT_SHOULDER,
    LEFT_ELBOW, RIGHT_ELBOW,
    LEFT_WRIST, RIGHT_WRIST,
    LEFT_PINKY, RIGHT_PINKY,
    LEFT_INDEX, RIGHT_INDEX,
    LEFT_THUMB, RIGHT_THUMB,
    LEFT_HIP, RIGHT_HIP,
    LEFT_KNEE, RIGHT_KNEE,
    LEFT_ANKLE, RIGHT_ANKLE,
    LEFT_HEEL, RIGHT_HEEL,
    LEFT_FOOT_INDEX, RIGHT_FOOT_INDEX;

    /** The same joint on the other side of the body; middle-line joints map to themselves. */
    fun mirrored(): LandmarkName = when {
        name.startsWith("LEFT_") -> valueOf("RIGHT_" + name.removePrefix("LEFT_"))
        name.startsWith("RIGHT_") -> valueOf("LEFT_" + name.removePrefix("RIGHT_"))
        name == "MOUTH_LEFT" -> MOUTH_RIGHT
        name == "MOUTH_RIGHT" -> MOUTH_LEFT
        else -> this
    }

    companion object {
        const val COUNT = 33
        const val STRIDE = 4

        fun fromWire(value: String?): LandmarkName? =
            value?.trim()?.uppercase()?.let { wire -> entries.firstOrNull { it.name == wire } }
    }
}

/**
 * One frame of landmarks as the pose pipeline produces them: 33 x (x, y, z, visibility),
 * x and y normalised to the image (0..1). Only the numbers are kept, never the image.
 */
class PoseSample(val landmarks: List<Float>) {

    val isComplete: Boolean get() = landmarks.size >= LandmarkName.COUNT * LandmarkName.STRIDE

    fun x(name: LandmarkName): Float = value(name, 0)
    fun y(name: LandmarkName): Float = value(name, 1)
    fun visibility(name: LandmarkName): Float = value(name, 3)

    /** True when the joint was detected with at least [threshold] visibility and lies in the image. */
    fun isVisible(name: LandmarkName, threshold: Float = DEFAULT_VISIBILITY): Boolean {
        if (!isComplete) return false
        val vx = x(name)
        val vy = y(name)
        return visibility(name) >= threshold &&
            vx in -FRAME_MARGIN..(1f + FRAME_MARGIN) && vy in -FRAME_MARGIN..(1f + FRAME_MARGIN)
    }

    private fun value(name: LandmarkName, offset: Int): Float {
        val i = name.ordinal * LandmarkName.STRIDE + offset
        return if (i < landmarks.size) landmarks[i] else 0f
    }

    companion object {
        /** Visibility below this counts as missing (contract: "configured threshold"). */
        const val DEFAULT_VISIBILITY = 0.5f

        /** A joint just outside the image edge is still accepted: MediaPipe extrapolates slightly. */
        const val FRAME_MARGIN = 0.02f
    }
}

/** Angle maths on landmark triples. */
object JointAngles {

    /**
     * The angle at [b] formed by a-b-c, in degrees (0..180), measured in the image plane.
     * Returns null when any joint is not visible, so callers treat it as missing data.
     * [aspectRatio] is image width / height; x is scaled by it so angles are not skewed
     * by a non-square image.
     */
    fun angleDeg(
        sample: PoseSample,
        a: LandmarkName,
        b: LandmarkName,
        c: LandmarkName,
        visibilityThreshold: Float = PoseSample.DEFAULT_VISIBILITY,
        aspectRatio: Float = 1f
    ): Double? {
        if (!sample.isVisible(a, visibilityThreshold) ||
            !sample.isVisible(b, visibilityThreshold) ||
            !sample.isVisible(c, visibilityThreshold)
        ) return null
        return angleDeg(
            ax = sample.x(a) * aspectRatio, ay = sample.y(a),
            bx = sample.x(b) * aspectRatio, by = sample.y(b),
            cx = sample.x(c) * aspectRatio, cy = sample.y(c)
        )
    }

    fun angleDeg(joints: List<LandmarkName>, sample: PoseSample, threshold: Float, aspectRatio: Float = 1f): Double? {
        if (joints.size != 3) return null
        return angleDeg(sample, joints[0], joints[1], joints[2], threshold, aspectRatio)
    }

    fun angleDeg(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Double? {
        val v1x = (ax - bx).toDouble()
        val v1y = (ay - by).toDouble()
        val v2x = (cx - bx).toDouble()
        val v2y = (cy - by).toDouble()
        val n1 = sqrt(v1x * v1x + v1y * v1y)
        val n2 = sqrt(v2x * v2x + v2y * v2y)
        if (n1 < 1e-6 || n2 < 1e-6) return null
        val cos = ((v1x * v2x + v1y * v2y) / (n1 * n2)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    /** True when [value] is within [tolerance] of [target]. */
    fun near(value: Double, target: Double, tolerance: Double): Boolean = abs(value - target) <= tolerance
}
