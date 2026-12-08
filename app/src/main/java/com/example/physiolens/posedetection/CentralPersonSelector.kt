package com.example.physiolens.posedetection

import kotlin.math.max
import kotlin.math.min

/**
 * Picks the one person to follow when several are in view (spec edge case: several people).
 * The person whose visible landmarks are centred closest to the middle of the image wins;
 * a near tie goes to the larger (closer) person. Input is the flattened 33 x 4 landmark list
 * per person, as produced by the pose landmarker.
 */
object CentralPersonSelector {

    private const val LANDMARK_COUNT = 33
    private const val STRIDE = 4
    private const val MIN_VISIBILITY = 0.5f
    private const val MIN_VISIBLE_LANDMARKS = 6
    private const val TIE_DISTANCE = 0.03f

    /** Index of the person to follow, or null when nobody has enough visible landmarks. */
    fun select(people: List<List<Float>>): Int? {
        var best: Int? = null
        var bestDistance = Float.MAX_VALUE
        var bestArea = 0f
        people.forEachIndexed { index, landmarks ->
            val box = visibleBox(landmarks) ?: return@forEachIndexed
            val dx = box.centerX - 0.5f
            val dy = box.centerY - 0.5f
            val distance = kotlin.math.sqrt(dx * dx + dy * dy)
            val area = box.area
            val better = when {
                best == null -> true
                distance < bestDistance - TIE_DISTANCE -> true
                distance <= bestDistance + TIE_DISTANCE && area > bestArea -> true
                else -> false
            }
            if (better) {
                best = index
                bestDistance = distance
                bestArea = area
            }
        }
        return best
    }

    /** Bounding box of the landmarks seen with enough confidence, or null when too few are seen. */
    fun visibleBox(landmarks: List<Float>): PoseBounds? {
        if (landmarks.size < LANDMARK_COUNT * STRIDE) return null
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        var seen = 0
        for (i in 0 until LANDMARK_COUNT) {
            val base = i * STRIDE
            if (landmarks[base + 3] < MIN_VISIBILITY) continue
            val x = landmarks[base]
            val y = landmarks[base + 1]
            left = min(left, x)
            top = min(top, y)
            right = max(right, x)
            bottom = max(bottom, y)
            seen++
        }
        if (seen < MIN_VISIBLE_LANDMARKS) return null
        return PoseBounds(left = left, top = top, right = right, bottom = bottom)
    }
}
