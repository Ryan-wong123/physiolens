package com.example.physiolens.exercise

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * What the live screen draws over the camera: the landmarks of the person being followed
 * (33 x x, y, z, visibility; only numbers, never an image) and the joints that currently break a
 * form rule, with how serious the rule is. [aspect] is the analysed image's width divided by
 * its height, needed to line the skeleton up with the cropped preview.
 */
data class PoseOverlay(
    val landmarks: List<Float>,
    val aspect: Float,
    val flagged: Map<LandmarkName, RuleSeverity> = emptyMap(),
    /** True once counting has started; before that the skeleton is neutral (nothing is judged yet). */
    val judging: Boolean = false
)

/** How a bone or joint is coloured. Meaning is also given in words by the cue banner, never colour alone. */
enum class SkeletonTone { NEUTRAL, GOOD, WARNING, WRONG }

/** One line of the skeleton in normalised image coordinates. */
data class SkeletonSegment(val from: Offset, val to: Offset, val tone: SkeletonTone)

/** One joint dot in normalised image coordinates. */
data class SkeletonJoint(val at: Offset, val tone: SkeletonTone)

object PoseSkeleton {
    /** The bones drawn (body only; the face detail is left out). */
    val BONES: List<Pair<LandmarkName, LandmarkName>> = listOf(
        LandmarkName.LEFT_SHOULDER to LandmarkName.RIGHT_SHOULDER,
        LandmarkName.LEFT_SHOULDER to LandmarkName.LEFT_ELBOW,
        LandmarkName.LEFT_ELBOW to LandmarkName.LEFT_WRIST,
        LandmarkName.RIGHT_SHOULDER to LandmarkName.RIGHT_ELBOW,
        LandmarkName.RIGHT_ELBOW to LandmarkName.RIGHT_WRIST,
        LandmarkName.LEFT_SHOULDER to LandmarkName.LEFT_HIP,
        LandmarkName.RIGHT_SHOULDER to LandmarkName.RIGHT_HIP,
        LandmarkName.LEFT_HIP to LandmarkName.RIGHT_HIP,
        LandmarkName.LEFT_HIP to LandmarkName.LEFT_KNEE,
        LandmarkName.LEFT_KNEE to LandmarkName.LEFT_ANKLE,
        LandmarkName.RIGHT_HIP to LandmarkName.RIGHT_KNEE,
        LandmarkName.RIGHT_KNEE to LandmarkName.RIGHT_ANKLE,
        LandmarkName.LEFT_ANKLE to LandmarkName.LEFT_HEEL,
        LandmarkName.LEFT_HEEL to LandmarkName.LEFT_FOOT_INDEX,
        LandmarkName.LEFT_ANKLE to LandmarkName.LEFT_FOOT_INDEX,
        LandmarkName.RIGHT_ANKLE to LandmarkName.RIGHT_HEEL,
        LandmarkName.RIGHT_HEEL to LandmarkName.RIGHT_FOOT_INDEX,
        LandmarkName.RIGHT_ANKLE to LandmarkName.RIGHT_FOOT_INDEX
    )

    private val JOINTS: List<LandmarkName> = BONES.flatMap { listOf(it.first, it.second) }.distinct()

    private fun toneOf(severity: RuleSeverity?, judging: Boolean): SkeletonTone = when {
        !judging -> SkeletonTone.NEUTRAL
        severity == null -> SkeletonTone.GOOD
        severity == RuleSeverity.INFO -> SkeletonTone.WARNING
        else -> SkeletonTone.WRONG
    }

    /** The visible bones with their tone; a bone is flagged only when both of its joints are. */
    fun segments(overlay: PoseOverlay): List<SkeletonSegment> {
        val sample = PoseSample(overlay.landmarks)
        if (!sample.isComplete) return emptyList()
        return BONES.mapNotNull { (a, b) ->
            if (!sample.isVisible(a) || !sample.isVisible(b)) return@mapNotNull null
            val sa = overlay.flagged[a]
            val sb = overlay.flagged[b]
            val severity = if (sa != null && sb != null) maxOf(sa, sb) else null
            SkeletonSegment(
                from = Offset(sample.x(a), sample.y(a)),
                to = Offset(sample.x(b), sample.y(b)),
                tone = toneOf(severity, overlay.judging)
            )
        }
    }

    /** The visible joints with their tone. */
    fun joints(overlay: PoseOverlay): List<SkeletonJoint> {
        val sample = PoseSample(overlay.landmarks)
        if (!sample.isComplete) return emptyList()
        return JOINTS.filter { sample.isVisible(it) }.map {
            SkeletonJoint(Offset(sample.x(it), sample.y(it)), toneOf(overlay.flagged[it], overlay.judging))
        }
    }

    /**
     * One person's landmarks moved and scaled to fill a unit box (aspect kept, centred), so a small
     * card can show the figure. Joints that are not visible stay hidden. Empty when too few are seen.
     */
    fun fitToUnitBox(landmarks: List<Float>): List<Float> {
        val sample = PoseSample(landmarks)
        if (!sample.isComplete) return emptyList()
        val seen = LandmarkName.entries.filter { sample.isVisible(it) }
        if (seen.size < 6) return emptyList()
        val left = seen.minOf { sample.x(it) }
        val right = seen.maxOf { sample.x(it) }
        val top = seen.minOf { sample.y(it) }
        val bottom = seen.maxOf { sample.y(it) }
        val side = max(right - left, bottom - top).coerceAtLeast(1e-4f) * 1.1f
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val out = landmarks.toMutableList()
        for (n in LandmarkName.entries) {
            val i = n.ordinal * LandmarkName.STRIDE
            out[i] = 0.5f + (sample.x(n) - cx) / side
            out[i + 1] = 0.5f + (sample.y(n) - cy) / side
        }
        return out
    }

    /**
     * Maps a normalised image point to a pixel in a view of [viewW] x [viewH] that shows the image
     * scaled to fill and centred (cropping the overflow), as the camera preview does. The front
     * camera preview is mirrored but the analysed image is not, so x is flipped when [mirror] is true.
     */
    fun toView(p: Offset, aspect: Float, viewW: Float, viewH: Float, mirror: Boolean = true): Offset {
        if (viewW <= 0f || viewH <= 0f || aspect <= 0f) return Offset.Zero
        // Image in view pixels when it fills the view: the larger of the two fit scales.
        val imageH = max(viewH, viewW / aspect)
        val imageW = imageH * aspect
        val x = if (mirror) 1f - p.x else p.x
        return Offset(
            x = x * imageW - (imageW - viewW) / 2f,
            y = p.y * imageH - (imageH - viewH) / 2f
        )
    }
}

private val GOOD = Color(0xFF34D17B)
private val WARNING = Color(0xFFFFB020)
private val WRONG = Color(0xFFFF4D4D)
private val NEUTRAL = Color(0xFFFFFFFF)

private fun SkeletonTone.color(): Color = when (this) {
    SkeletonTone.GOOD -> GOOD
    SkeletonTone.WARNING -> WARNING
    SkeletonTone.WRONG -> WRONG
    SkeletonTone.NEUTRAL -> NEUTRAL
}

/** Draws the skeleton over the camera preview: green when the form is right, amber for a tip, red for a wrong movement. */
@androidx.compose.runtime.Composable
fun PoseSkeletonOverlay(overlay: PoseOverlay, modifier: Modifier = Modifier, mirror: Boolean = true) {
    Canvas(modifier = modifier.fillMaxSize().testTag("poseOverlay")) {
        val w = size.width
        val h = size.height
        val stroke = 6.dp.toPx()
        val radius = 6.dp.toPx()
        PoseSkeleton.segments(overlay).forEach { s ->
            drawLine(
                color = s.tone.color(),
                start = PoseSkeleton.toView(s.from, overlay.aspect, w, h, mirror),
                end = PoseSkeleton.toView(s.to, overlay.aspect, w, h, mirror),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
        PoseSkeleton.joints(overlay).forEach { j ->
            val c = PoseSkeleton.toView(j.at, overlay.aspect, w, h, mirror)
            drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = radius + 2.dp.toPx(), center = c)
            drawCircle(color = j.tone.color(), radius = radius, center = c)
        }
    }
}
