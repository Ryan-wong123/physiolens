package com.example.physiolens.therapist

import com.example.physiolens.exercise.BodySide
import com.example.physiolens.exercise.ExerciseReference
import com.example.physiolens.exercise.ExerciseReferenceParser
import com.example.physiolens.exercise.FormRule
import com.example.physiolens.exercise.Framing
import com.example.physiolens.exercise.JointAngles
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_ELBOW
import com.example.physiolens.exercise.LandmarkName.LEFT_FOOT_INDEX
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER
import com.example.physiolens.exercise.LandmarkName.LEFT_WRIST
import com.example.physiolens.exercise.PoseSample
import com.example.physiolens.exercise.RepCounter
import com.example.physiolens.exercise.RepEvent
import com.example.physiolens.exercise.RepModel
import com.example.physiolens.exercise.RuleSeverity
import com.example.physiolens.exercise.RulePhase
import com.example.physiolens.posedetection.PoseFrame
import com.example.physiolens.posedetection.PoseTemplate
import com.example.physiolens.posedetection.PoseTrack
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One point of the primary angle over time, for the review chart. */
data class AnglePoint(val tMs: Long, val angleDeg: Double)

/**
 * A joint the therapist may choose to count repetitions with (T154): it moved enough in the demo
 * and a rep model could be fitted to it. [previewReps] is what that model counts in the demo.
 */
data class JointOption(
    val joints: List<LandmarkName>,
    val rangeDeg: Double,
    val model: RepModel,
    val series: List<AnglePoint>,
    val previewReps: Int
)

/** How steady a well-seen joint chain was in the demo; used to propose form rules for any choice. */
data class SteadyStat(
    val joints: List<LandmarkName>,
    val p5: Double,
    val p95: Double,
    val visibleFraction: Double
) {
    val range: Double get() = p95 - p5
}

/**
 * What the generator proposes for a demo video (research R7, FR-093). Nothing here is used for
 * patient feedback until the therapist reviews it and approves (T062); then [toReference]
 * produces the reference file (contracts/exercise-reference-format.md).
 */
data class ReferenceProposal(
    val repModel: RepModel,
    val formRules: List<FormRule>,
    /** Primary angle over the demo (visible samples only). */
    val angleSeries: List<AnglePoint>,
    /** Repetitions the proposed model counts in the demo itself. */
    val previewReps: Int,
    /** The demo's pose frames, kept so a changed threshold can be previewed again. */
    val frames: List<PoseFrame>,
    val fps: Int,
    /** Joints the therapist can choose from, largest movement first (T154). */
    val candidates: List<JointOption> = emptyList(),
    /** Steadiness of every well-seen joint chain, to propose rules again after a new choice. */
    val steady: List<SteadyStat> = emptyList()
) {
    /**
     * The same proposal counted with [joints] instead (T154): its rep model, chart and preview, and
     * form rules proposed again for that choice. Null when [joints] is not one of [candidates].
     */
    fun withPrimary(joints: List<LandmarkName>): ReferenceProposal? {
        val option = candidates.firstOrNull { it.joints == joints } ?: return null
        return copy(
            repModel = option.model,
            angleSeries = option.series,
            previewReps = option.previewReps,
            formRules = ReferenceProposer.rulesFor(steady, option.joints)
        )
    }

    /**
     * The reference file content after approval. The pose track is embedded only while the
     * file stays well under the 2 MB Storage limit for reference files.
     */
    fun toReference(
        exerciseId: String,
        exerciseVersion: Int,
        approvedBy: String,
        approvedAt: Long,
        cameraHint: String,
        repModel: RepModel = this.repModel,
        formRules: List<FormRule> = this.formRules
    ): ExerciseReference {
        val floats = frames.size.toLong() * LandmarkName.COUNT * LandmarkName.STRIDE
        val track = if (floats in 1..MAX_EMBEDDED_FLOATS) {
            PoseTemplate(fps = fps, tracks = listOf(PoseTrack(trackId = "demo", label = "Demo", frames = frames)), defaultTrackId = "demo")
        } else null
        return ExerciseReference(
            schemaVersion = ExerciseReferenceParser.SUPPORTED_SCHEMA_VERSION,
            exerciseId = exerciseId,
            exerciseVersion = exerciseVersion,
            approvedBy = approvedBy,
            approvedAt = approvedAt,
            poseTrack = track,
            repModel = repModel,
            formRules = formRules,
            framing = Framing(requiredJoints = repModel.primaryJoints, cameraHint = cameraHint.trim()),
            stopRules = emptyList()
        )
    }

    companion object {
        /** About 1 MB of JSON at roughly 8 bytes per number. */
        const val MAX_EMBEDDED_FLOATS = 130_000L
    }
}

sealed interface ProposalResult {
    data class Proposed(val proposal: ReferenceProposal) : ProposalResult

    /** No usable rep model: the exercise stays "timer only" (research R7). [reason] is shown to the therapist. */
    data class Unusable(val reason: String) : ProposalResult
}

/**
 * Proposes the primary joint, start and peak angles, tolerance, minimum rep time, hold and form
 * rules from a demo's pose track. Pure Kotlin; the worker (T061) calls it on the generated track.
 *
 * Method: every candidate joint triple (knees, hips, elbows, shoulders, ankles, both sides) is
 * measured over the demo; the one with the largest robust range (5th to 95th percentile) that is
 * visible in most frames becomes the primary angle. The end the demo starts near is the start
 * angle (the demo begins at rest), the other end is the peak. Timing comes from counting the
 * demo with a permissive model first. A joint that stays steady becomes a `warn` form rule.
 */
object ReferenceProposer {

    private val CANDIDATES: List<List<LandmarkName>> = listOf(
        listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE),
        listOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE),
        listOf(LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW),
        listOf(LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST),
        listOf(LEFT_KNEE, LEFT_ANKLE, LEFT_FOOT_INDEX)
    ).flatMap { left -> listOf(left, left.map { it.mirrored() }) }

    const val MIN_FRAMES = 20
    const val MIN_VISIBLE_FRACTION = 0.6
    const val MIN_RANGE_DEG = 30.0
    private const val STEADY_VISIBLE_FRACTION = 0.8
    private const val STEADY_MAX_RANGE_DEG = 20.0
    private const val RULE_MARGIN_DEG = 15.0
    private const val HOLD_MIN_DWELL_MS = 1_500L

    private class Candidate(val joints: List<LandmarkName>, val series: List<AnglePoint>, val visibleFraction: Double) {
        val sorted = series.map { it.angleDeg }.sorted()
        val p5 get() = percentile(sorted, 0.05)
        val p95 get() = percentile(sorted, 0.95)
        val range get() = if (sorted.isEmpty()) 0.0 else p95 - p5
    }

    fun propose(frames: List<PoseFrame>, aspectRatio: Float = 1f): ProposalResult {
        val ordered = frames.sortedBy { it.tMs }
        if (ordered.size < MIN_FRAMES) return ProposalResult.Unusable("The demo is too short to find repetitions.")

        val candidates = CANDIDATES.map { joints ->
            val series = ordered.mapNotNull { f ->
                JointAngles.angleDeg(joints, PoseSample(f.landmarks), PoseSample.DEFAULT_VISIBILITY, aspectRatio)
                    ?.let { AnglePoint(f.tMs, it) }
            }
            Candidate(joints, series, series.size.toDouble() / ordered.size)
        }
        val usable = candidates.filter { it.visibleFraction >= MIN_VISIBLE_FRACTION }
        if (usable.isEmpty()) {
            return ProposalResult.Unusable("The body was not seen clearly enough in the demo. Film the whole body side on, in good light.")
        }
        val options = usable.filter { it.range >= MIN_RANGE_DEG }
            .sortedByDescending { it.range }
            .mapNotNull { fit(it) }
        if (options.isEmpty()) {
            return if (usable.maxOf { it.range } < MIN_RANGE_DEG) {
                ProposalResult.Unusable("No joint moved enough in the demo to count repetitions.")
            } else {
                ProposalResult.Unusable("Repetitions could not be found in the demo. Start and finish each repetition in the same position.")
            }
        }
        val steady = usable.map { SteadyStat(it.joints, it.p5, it.p95, it.visibleFraction) }
        val primary = options.first()
        return ProposalResult.Proposed(
            ReferenceProposal(
                repModel = primary.model,
                formRules = rulesFor(steady, primary.joints),
                angleSeries = primary.series,
                previewReps = primary.previewReps,
                frames = ordered,
                fps = estimateFps(ordered),
                candidates = options,
                steady = steady
            )
        )
    }

    /** Fits a rep model to one joint chain, or null when no repetition can be found in it. */
    private fun fit(c: Candidate): JointOption? {
        val lo = c.p5
        val hi = c.p95
        val opening = c.series.take(5).map { it.angleDeg }.sorted().let { it[it.size / 2] }
        val startsLow = abs(opening - lo) <= abs(opening - hi)
        val start = (if (startsLow) lo else hi).roundToInt().toDouble()
        val peak = (if (startsLow) hi else lo).roundToInt().toDouble()
        val tolerance = (c.range * 0.15).roundToInt().toDouble().coerceIn(5.0, 20.0)
        val side = if (c.joints[1].name.startsWith("RIGHT_")) BodySide.RIGHT else BodySide.LEFT

        val permissive = RepModel(c.joints, start, peak, tolerance, 0L, 0L, 5, side)
        val firstPass = countReps(c.series, permissive)
        if (firstPass.isEmpty()) return null
        val medianRepMs = firstPass.map { it.durationMs }.sorted()[firstPass.size / 2]
        val minRepMs = (roundTo(medianRepMs * 0.5, 100)).coerceIn(500L, 2_000L)
        val dwellMs = peakDwellMs(c.series, peak, tolerance) / firstPass.size
        val holdMs = if (dwellMs >= HOLD_MIN_DWELL_MS) floorTo(dwellMs * 0.6, 500) else 0L
        val model = permissive.copy(minRepDurationMs = minRepMs, holdMs = holdMs)
        return JointOption(c.joints, c.range, model, c.series, countReps(c.series, model).size)
    }

    /** Repetitions [model] counts in the demo frames: the rep preview of the review screen. */
    fun previewCount(frames: List<PoseFrame>, model: RepModel, aspectRatio: Float = 1f): Int {
        val series = frames.sortedBy { it.tMs }.mapNotNull { f ->
            JointAngles.angleDeg(model.primaryJoints, PoseSample(f.landmarks), PoseSample.DEFAULT_VISIBILITY, aspectRatio)
                ?.let { AnglePoint(f.tMs, it) }
        }
        return countReps(series, model).size
    }

    private fun countReps(series: List<AnglePoint>, model: RepModel): List<com.example.physiolens.exercise.CountedRep> {
        val counter = RepCounter(model)
        val reps = mutableListOf<com.example.physiolens.exercise.CountedRep>()
        for (p in series) {
            counter.onSample(p.tMs, p.angleDeg).forEach { if (it is RepEvent.Counted) reps += it.rep }
        }
        return reps
    }

    /** Total time the signal spends within [tolerance] of [peak]. */
    private fun peakDwellMs(series: List<AnglePoint>, peak: Double, tolerance: Double): Long =
        series.zipWithNext().sumOf { (a, b) -> if (abs(a.angleDeg - peak) <= tolerance) b.tMs - a.tMs else 0L }

    /**
     * At most one rule: the steadiest well-seen joint chain on the same side as [primary] that is
     * not the primary chain itself (T155). A still joint on the other side (for example the resting
     * leg) is not a form rule for the moving side.
     */
    fun rulesFor(steady: List<SteadyStat>, primary: List<LandmarkName>): List<FormRule> {
        val side = sideOf(primary)
        val pick = steady
            .filter { it.visibleFraction >= STEADY_VISIBLE_FRACTION && it.joints.toSet() != primary.toSet() }
            .filter { st -> side != null && st.joints.all { it.name.startsWith(side) } }
            .filter { it.range <= STEADY_MAX_RANGE_DEG }
            .minByOrNull { it.range } ?: return emptyList()
        val joint = pick.joints[1]
        return listOf(
            FormRule(
                id = "steady-${joint.name.lowercase().replace('_', '-')}",
                joints = pick.joints,
                minDeg = floor(pick.p5 - RULE_MARGIN_DEG).coerceAtLeast(0.0),
                maxDeg = ceil(pick.p95 + RULE_MARGIN_DEG).coerceAtMost(180.0),
                appliesTo = RulePhase.DURING_REP,
                cue = cueFor(pick.joints),
                severity = RuleSeverity.WARN
            )
        )
    }

    /** "LEFT_" or "RIGHT_" when the chain's middle joint is on one side, else null. */
    private fun sideOf(joints: List<LandmarkName>): String? = joints.getOrNull(1)?.name?.let {
        when {
            it.startsWith("LEFT_") -> "LEFT_"
            it.startsWith("RIGHT_") -> "RIGHT_"
            else -> null
        }
    }

    /**
     * T155: the cue names the joint whose angle the rule measures (the middle joint of the chain)
     * and its side, in plain words about form, never clinical (constitution I); at most 60 characters.
     */
    fun cueFor(joints: List<LandmarkName>): String {
        val middle = joints.getOrNull(1) ?: return "Keep steady"
        val side = when {
            middle.name.startsWith("LEFT_") -> "left "
            middle.name.startsWith("RIGHT_") -> "right "
            else -> ""
        }
        val part = middle.name.removePrefix("LEFT_").removePrefix("RIGHT_").lowercase().replace('_', ' ')
        return "Keep your $side$part steady".take(60)
    }

    private fun estimateFps(frames: List<PoseFrame>): Int {
        val span = frames.last().tMs - frames.first().tMs
        if (span <= 0) return 1
        return ((frames.size - 1) * 1000.0 / span).roundToInt().coerceIn(1, 60)
    }

    private fun percentile(sorted: List<Double>, q: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val pos = q * (sorted.size - 1)
        val i = floor(pos).toInt()
        val j = ceil(pos).toInt()
        return sorted[i] + (sorted[j] - sorted[i]) * (pos - i)
    }

    private fun roundTo(value: Double, step: Long): Long = (value / step).roundToLong() * step
    private fun floorTo(value: Double, step: Long): Long = floor(value / step).toLong() * step
}

/**
 * SC-002 approval gate for "live feedback available": the counter's total is within 10 percent
 * of the repetitions counted by a person (T062). The 10-repetition minimum was removed on the
 * owner's instruction (2026-12-09), restored the same day by a later change, and removed again on
 * the owner's instruction (2026-12-10). A demo needs at least one counted repetition, and with
 * fewer than 10 the counts must match exactly.
 */
object RepCountCheck {
    const val MIN_HUMAN_REPS = 1

    fun passes(counted: Int, humanCount: Int): Boolean {
        if (humanCount < MIN_HUMAN_REPS || counted < 0) return false
        return abs(counted - humanCount) * 10 <= humanCount
    }
}

/**
 * Therapist edits to proposed form rules on the review screen (T154). Cues stay plain and at most
 * 60 characters (contract); ranges stay inside 0-180 degrees with the minimum below the maximum.
 */
object RuleEdits {
    fun withCue(rule: FormRule, text: String): FormRule =
        rule.copy(cue = text.trim().take(ExerciseReferenceParser.MAX_CUE_LENGTH))

    fun withRange(rule: FormRule, min: Double, max: Double): FormRule {
        var lo = minOf(min, max).coerceIn(0.0, 180.0)
        var hi = maxOf(min, max).coerceIn(0.0, 180.0)
        if (hi - lo < 1.0) {
            if (hi + 1.0 <= 180.0) hi = lo + 1.0 else lo = hi - 1.0
        }
        return rule.copy(minDeg = lo, maxDeg = hi)
    }

    fun remove(rules: List<FormRule>, id: String): List<FormRule> = rules.filterNot { it.id == id }

    /** What blocks approval: every remaining rule needs a cue. */
    fun problems(rules: List<FormRule>): List<String> =
        rules.filter { it.cue.isBlank() }.map { "Write the cue for ${it.id}" }
}
