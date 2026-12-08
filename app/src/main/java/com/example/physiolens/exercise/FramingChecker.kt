package com.example.physiolens.exercise

import com.example.physiolens.posedetection.CentralPersonSelector

/** Whether the camera sees what the exercise needs (FR-020). */
enum class FramingStatus { READY, NO_PERSON, PARTLY_VISIBLE }

data class FramingResult(
    val status: FramingStatus,
    /** The person followed, or null when nobody is in view. */
    val sample: PoseSample?,
    val missingJoints: List<LandmarkName>,
    /** True when more than one person was detected; the one nearest the centre is followed. */
    val severalPeople: Boolean,
    /** What to tell the user; empty when ready. At most 60 characters. */
    val message: String
) {
    val ready: Boolean get() = status == FramingStatus.READY
}

/**
 * Checks that the joints the exercise needs (`framing.requiredJoints`) are visible before
 * counting starts, picking one person when several are in view.
 */
class FramingChecker(
    private val requiredJoints: List<LandmarkName>,
    private val visibilityThreshold: Float = PoseSample.DEFAULT_VISIBILITY
) {

    fun check(people: List<List<Float>>, mirrored: Boolean = false): FramingResult {
        val index = CentralPersonSelector.select(people)
            ?: return FramingResult(FramingStatus.NO_PERSON, null, requiredJoints, false, MSG_NO_PERSON)
        val sample = PoseSample(people[index])
        val severalPeople = people.count { CentralPersonSelector.visibleBox(it) != null } > 1
        val joints = if (mirrored) requiredJoints.map { it.mirrored() } else requiredJoints
        val missing = joints.filterNot { sample.isVisible(it, visibilityThreshold) }
        if (missing.isEmpty()) {
            return FramingResult(FramingStatus.READY, sample, emptyList(), severalPeople, "")
        }
        return FramingResult(FramingStatus.PARTLY_VISIBLE, sample, missing, severalPeople, guidance(missing))
    }

    /** True when [sample] still shows every required joint (used while counting). */
    fun stillVisible(sample: PoseSample, mirrored: Boolean = false): Boolean {
        val joints = if (mirrored) requiredJoints.map { it.mirrored() } else requiredJoints
        return joints.all { sample.isVisible(it, visibilityThreshold) }
    }

    /**
     * Picks the side for an exercise that may be done on either side: the listed joints or their
     * mirror image, whichever has the better worst-joint visibility. Returns true for the mirror.
     */
    fun preferMirror(sample: PoseSample, joints: List<LandmarkName>): Boolean {
        val listed = joints.minOfOrNull { sample.visibility(it) } ?: 0f
        val mirror = joints.minOfOrNull { sample.visibility(it.mirrored()) } ?: 0f
        return mirror > listed
    }

    companion object {
        const val MSG_NO_PERSON = "Step into view of the camera"
        const val MSG_LEGS = "Step back so your legs and feet are in view"
        const val MSG_ARMS = "Move so both arms are in view"
        const val MSG_UPPER = "Move so your head and shoulders are in view"
        const val MSG_HIPS = "Move so your hips are in view"
        const val MSG_GENERIC = "Move so your whole body is in view"

        /** Plain advice for the joints that are missing (the lowest body part missing wins). */
        fun guidance(missing: List<LandmarkName>): String {
            val names = missing.map { it.name }
            return when {
                names.any { it.contains("ANKLE") || it.contains("KNEE") || it.contains("HEEL") || it.contains("FOOT") } -> MSG_LEGS
                names.any { it.contains("HIP") } -> MSG_HIPS
                names.any { it.contains("WRIST") || it.contains("ELBOW") || it.contains("INDEX") || it.contains("PINKY") || it.contains("THUMB") } -> MSG_ARMS
                names.any { it.contains("SHOULDER") || it.contains("EAR") || it.contains("EYE") || it == "NOSE" || it.contains("MOUTH") } -> MSG_UPPER
                else -> MSG_GENERIC
            }
        }
    }
}
