package com.example.physiolens.exercise

import com.example.physiolens.posedetection.PoseTemplate
import com.example.physiolens.posedetection.PoseTemplateJson
import kotlin.math.abs

/**
 * A therapist-approved reference file for live feedback
 * (contracts/exercise-reference-format.md, stored at `exerciseRefs/{exerciseId}/v{version}.json`).
 */
data class ExerciseReference(
    val schemaVersion: Int,
    val exerciseId: String,
    val exerciseVersion: Int,
    val approvedBy: String?,
    val approvedAt: Long?,
    /** The existing pose template (demo track); optional, counting does not need it. */
    val poseTrack: PoseTemplate?,
    val repModel: RepModel,
    val formRules: List<FormRule>,
    val framing: Framing,
    val stopRules: List<StopRule>
)

/** Which body side the primary angle is read from. */
enum class BodySide(val wire: String) {
    LEFT("left"), RIGHT("right"),

    /** Use the listed joints or their mirror image, whichever is better visible. */
    EITHER("either");

    companion object {
        fun fromWire(value: String?): BodySide? = when (value?.trim()?.lowercase()) {
            null, "" -> LEFT
            "left" -> LEFT
            "right" -> RIGHT
            "either", "both", "auto" -> EITHER
            else -> null
        }
    }
}

/** How a repetition is recognised from one joint angle. */
data class RepModel(
    val primaryJoints: List<LandmarkName>,
    val startAngleDeg: Double,
    val peakAngleDeg: Double,
    val toleranceDeg: Double,
    val minRepDurationMs: Long,
    /** When above zero the peak must be held this long (hold-style exercises). */
    val holdMs: Long,
    val smoothingWindow: Int,
    val side: BodySide
)

/** When a form rule is checked. */
enum class RulePhase(val wire: String) {
    THROUGHOUT("throughout"),

    /** Only while the user is moving toward, at, or back from the peak (not while resting at the start). */
    DURING_REP("duringRep"),

    /** Only while the user is at the peak (or holding it). */
    AT_PEAK("atPeak");

    companion object {
        fun fromWire(value: String?): RulePhase? = when (value?.trim()) {
            null, "", "throughout" -> THROUGHOUT
            "duringRep", "during_rep", "rep" -> DURING_REP
            "atPeak", "at_peak", "peak" -> AT_PEAK
            else -> null
        }
    }
}

/** What a broken form rule means (contract: `info` only shows a cue; `warn` and `stop` spoil the rep). */
enum class RuleSeverity(val wire: String) {
    INFO("info"), WARN("warn"), STOP("stop");

    val spoilsRep: Boolean get() = this != INFO

    companion object {
        fun fromWire(value: String?): RuleSeverity? = entries.firstOrNull { it.wire == value?.trim()?.lowercase() }
    }
}

data class FormRule(
    val id: String,
    val joints: List<LandmarkName>,
    val minDeg: Double,
    val maxDeg: Double,
    val appliesTo: RulePhase,
    val cue: String,
    val severity: RuleSeverity
)

data class Framing(
    val requiredJoints: List<LandmarkName>,
    val cameraHint: String
)

/** A rule that suggests stopping; today only the left/right asymmetry rule is understood. */
data class StopRule(
    val id: String,
    val description: String,
    val maxAsymmetryDeg: Double?
)

/** Outcome of parsing a reference file. */
sealed interface ReferenceParseResult {
    data class Success(val reference: ExerciseReference, val warnings: List<String>) : ReferenceParseResult
    data class Failure(val problems: List<String>) : ReferenceParseResult
}

/**
 * Reads reference files. Unknown fields are ignored (the contract allows new fields without a schema bump),
 * but a malformed rep model or form rule fails the whole file, so the app falls back to timer-only mode
 * instead of giving weaker guidance than the therapist approved.
 */
object ExerciseReferenceParser {

    const val SUPPORTED_SCHEMA_VERSION = 1
    const val MAX_CUE_LENGTH = 60
    const val MAX_FORM_RULES = 20
    private const val MAX_SMOOTHING_WINDOW = 30

    fun parse(json: String): ReferenceParseResult {
        val root = try {
            PoseTemplateJson.parseJsonValue(json) as? Map<*, *>
        } catch (e: Exception) {
            null
        } ?: return ReferenceParseResult.Failure(listOf("reference file is not a JSON object"))
        return parse(root)
    }

    fun parse(root: Map<*, *>): ReferenceParseResult {
        val problems = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val schemaVersion = root.number("schemaVersion")?.toInt()
        when {
            schemaVersion == null -> problems += "schemaVersion is missing"
            schemaVersion > SUPPORTED_SCHEMA_VERSION -> problems += "schemaVersion $schemaVersion is newer than this app supports"
            schemaVersion < 1 -> problems += "schemaVersion must be at least 1"
        }
        val exerciseId = (root["exerciseId"] as? String).orEmpty()
        if (exerciseId.isBlank()) problems += "exerciseId is missing"
        val exerciseVersion = root.number("exerciseVersion")?.toInt() ?: 1
        if (exerciseVersion < 1) problems += "exerciseVersion must be at least 1"

        val poseTrack = (root["poseTrack"] as? Map<*, *>)?.let { track ->
            try {
                PoseTemplateJson.fromMap(track)
            } catch (e: Exception) {
                warnings += "poseTrack could not be read and is ignored"
                null
            }
        }

        val repModel = (root["repModel"] as? Map<*, *>)?.let { parseRepModel(it, problems) }
        if (root["repModel"] == null) problems += "repModel is missing"

        val formRulesRaw = root["formRules"] as? List<*> ?: emptyList<Any?>()
        if (formRulesRaw.size > MAX_FORM_RULES) problems += "at most $MAX_FORM_RULES form rules"
        val seenIds = mutableSetOf<String>()
        val formRules = formRulesRaw.mapIndexedNotNull { index, raw ->
            val rule = (raw as? Map<*, *>)?.let { parseFormRule(it, index, problems) }
            if (raw !is Map<*, *>) problems += "formRules[$index] is not an object"
            if (rule != null && !seenIds.add(rule.id)) {
                problems += "formRules[$index] repeats id ${rule.id}"
            }
            rule
        }

        val framingMap = root["framing"] as? Map<*, *>
        val required = framingMap?.let { joints(it["requiredJoints"], "framing.requiredJoints", problems, allowEmpty = true) }
            .orEmpty()
        val framing = Framing(
            requiredJoints = required.ifEmpty { repModel?.primaryJoints.orEmpty() },
            cameraHint = (framingMap?.get("cameraHint") as? String).orEmpty().trim()
        )

        val stopRules = (root["stopRules"] as? List<*>).orEmpty().mapIndexedNotNull { index, raw ->
            val map = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val id = (map["id"] as? String)?.takeIf { it.isNotBlank() } ?: "stop-$index"
            val asym = map.number("maxAsymmetryDeg")?.toDouble()
            if (asym == null) {
                warnings += "stopRules[$index] ($id) has no rule this app understands and is ignored"
                return@mapIndexedNotNull null
            }
            if (asym <= 0.0 || asym > 180.0) {
                problems += "stopRules[$index].maxAsymmetryDeg must be between 0 and 180"
                return@mapIndexedNotNull null
            }
            StopRule(id = id, description = (map["description"] as? String).orEmpty(), maxAsymmetryDeg = asym)
        }

        if (problems.isNotEmpty() || repModel == null || schemaVersion == null) {
            return ReferenceParseResult.Failure(problems.ifEmpty { listOf("reference file is incomplete") })
        }
        return ReferenceParseResult.Success(
            ExerciseReference(
                schemaVersion = schemaVersion,
                exerciseId = exerciseId,
                exerciseVersion = exerciseVersion,
                approvedBy = (root["approvedBy"] as? String)?.takeIf { it.isNotBlank() },
                approvedAt = root.number("approvedAt")?.toLong(),
                poseTrack = poseTrack,
                repModel = repModel,
                formRules = formRules,
                framing = framing,
                stopRules = stopRules
            ),
            warnings
        )
    }

    private fun parseRepModel(map: Map<*, *>, problems: MutableList<String>): RepModel? {
        val angle = map["primaryAngle"] as? Map<*, *>
        val primary = joints(angle?.get("joints"), "repModel.primaryAngle.joints", problems)
        if (primary != null && primary.size != 3) problems += "repModel.primaryAngle.joints must name 3 joints"
        val start = map.number("startAngleDeg")?.toDouble()
        val peak = map.number("peakAngleDeg")?.toDouble()
        val tolerance = map.number("toleranceDeg")?.toDouble() ?: 10.0
        val minRep = map.number("minRepDurationMs")?.toLong() ?: 0L
        val hold = map.number("holdMs")?.toLong() ?: 0L
        val window = map.number("smoothingWindow")?.toInt() ?: 5
        val side = BodySide.fromWire(map["side"] as? String)

        if (start == null || start !in 0.0..180.0) problems += "repModel.startAngleDeg must be 0-180"
        if (peak == null || peak !in 0.0..180.0) problems += "repModel.peakAngleDeg must be 0-180"
        if (tolerance <= 0.0 || tolerance > 45.0) problems += "repModel.toleranceDeg must be above 0 and at most 45"
        if (start != null && peak != null && abs(start - peak) <= 2 * tolerance) {
            problems += "repModel start and peak angles must be more than twice the tolerance apart"
        }
        if (minRep < 0) problems += "repModel.minRepDurationMs must not be negative"
        if (hold < 0) problems += "repModel.holdMs must not be negative"
        if (window !in 1..MAX_SMOOTHING_WINDOW) problems += "repModel.smoothingWindow must be 1-$MAX_SMOOTHING_WINDOW"
        if (side == null) problems += "repModel.side must be left, right or either"

        if (primary == null || primary.size != 3 || start == null || peak == null || side == null) return null
        return RepModel(primary, start, peak, tolerance, minRep, hold, window, side)
    }

    private fun parseFormRule(map: Map<*, *>, index: Int, problems: MutableList<String>): FormRule? {
        val where = "formRules[$index]"
        val id = (map["id"] as? String)?.trim().orEmpty()
        if (id.isEmpty()) problems += "$where.id is missing"
        val joints = joints(map["joints"], "$where.joints", problems)
        if (joints != null && joints.size != 3) problems += "$where.joints must name 3 joints"
        val min = map.number("minDeg")?.toDouble() ?: 0.0
        val max = map.number("maxDeg")?.toDouble() ?: 360.0
        if (min > max) problems += "$where.minDeg is above maxDeg"
        val phase = RulePhase.fromWire(map["appliesTo"] as? String)
        if (phase == null) problems += "$where.appliesTo is not understood"
        val cue = (map["cue"] as? String)?.trim().orEmpty()
        if (cue.isEmpty()) problems += "$where.cue is missing"
        if (cue.length > MAX_CUE_LENGTH) problems += "$where.cue is longer than $MAX_CUE_LENGTH characters"
        val severity = RuleSeverity.fromWire((map["severity"] as? String) ?: "warn")
        if (severity == null) problems += "$where.severity must be info, warn or stop"

        if (id.isEmpty() || joints == null || joints.size != 3 || phase == null || severity == null ||
            cue.isEmpty() || cue.length > MAX_CUE_LENGTH || min > max
        ) return null
        return FormRule(id, joints, min, max, phase, cue, severity)
    }

    private fun joints(
        raw: Any?,
        where: String,
        problems: MutableList<String>,
        allowEmpty: Boolean = false
    ): List<LandmarkName>? {
        val list = raw as? List<*>
        if (list == null) {
            if (!allowEmpty) problems += "$where is missing"
            return null
        }
        val names = list.map { LandmarkName.fromWire(it as? String) }
        if (names.any { it == null }) {
            problems += "$where has an unknown joint name"
            return null
        }
        return names.filterNotNull()
    }

    private fun Map<*, *>.number(key: String): Number? = this[key] as? Number
}
