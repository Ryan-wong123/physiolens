package com.example.physiolens.therapist

import com.example.physiolens.exercise.ExerciseReference
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.posedetection.PoseTemplateJson

/**
 * Writes an approved reference to the file format read by [com.example.physiolens.exercise.ExerciseReferenceParser]
 * (contracts/exercise-reference-format.md). The pose track is embedded with the existing
 * [PoseTemplateJson] writer so the file stays compatible with the old template format.
 */
object ExerciseReferenceJson {

    fun toJson(reference: ExerciseReference): String = buildString {
        append('{')
        field("schemaVersion"); append(reference.schemaVersion); append(',')
        field("exerciseId"); quoted(reference.exerciseId); append(',')
        field("exerciseVersion"); append(reference.exerciseVersion); append(',')
        field("approvedBy"); if (reference.approvedBy == null) append("null") else quoted(reference.approvedBy); append(',')
        field("approvedAt"); append(reference.approvedAt?.toString() ?: "null"); append(',')
        if (reference.poseTrack != null) {
            field("poseTrack"); append(PoseTemplateJson.toJson(reference.poseTrack)); append(',')
        }
        val m = reference.repModel
        field("repModel")
        append('{')
        field("primaryAngle"); append('{'); field("joints"); joints(m.primaryJoints); append("},")
        field("startAngleDeg"); number(m.startAngleDeg); append(',')
        field("peakAngleDeg"); number(m.peakAngleDeg); append(',')
        field("toleranceDeg"); number(m.toleranceDeg); append(',')
        field("minRepDurationMs"); append(m.minRepDurationMs); append(',')
        field("holdMs"); append(m.holdMs); append(',')
        field("smoothingWindow"); append(m.smoothingWindow); append(',')
        field("side"); quoted(m.side.wire)
        append("},")
        field("formRules")
        append('[')
        reference.formRules.forEachIndexed { i, r ->
            if (i > 0) append(',')
            append('{')
            field("id"); quoted(r.id); append(',')
            field("joints"); joints(r.joints); append(',')
            field("minDeg"); number(r.minDeg); append(',')
            field("maxDeg"); number(r.maxDeg); append(',')
            field("appliesTo"); quoted(r.appliesTo.wire); append(',')
            field("cue"); quoted(r.cue); append(',')
            field("severity"); quoted(r.severity.wire)
            append('}')
        }
        append("],")
        field("framing")
        append('{')
        field("requiredJoints"); joints(reference.framing.requiredJoints); append(',')
        field("cameraHint"); quoted(reference.framing.cameraHint)
        append("},")
        field("stopRules")
        append('[')
        reference.stopRules.filter { it.maxAsymmetryDeg != null }.forEachIndexed { i, s ->
            if (i > 0) append(',')
            append('{')
            field("id"); quoted(s.id); append(',')
            field("description"); quoted(s.description); append(',')
            field("maxAsymmetryDeg"); number(s.maxAsymmetryDeg!!)
            append('}')
        }
        append(']')
        append('}')
    }

    /** Storage path of a reference file (access matrix: `exerciseRefs/{exerciseId}/v{n}.json`). */
    fun storagePath(exerciseId: String, version: Int): String = "exerciseRefs/$exerciseId/v$version.json"

    private fun StringBuilder.field(name: String) {
        quoted(name); append(':')
    }

    private fun StringBuilder.joints(list: List<LandmarkName>) {
        append('[')
        list.forEachIndexed { i, j -> if (i > 0) append(','); quoted(j.name) }
        append(']')
    }

    private fun StringBuilder.number(v: Double) {
        require(v.isFinite()) { "reference numbers must be finite" }
        if (v == Math.rint(v) && abs(v) < 1e15) append(v.toLong()) else append(v)
    }

    private fun abs(v: Double) = kotlin.math.abs(v)

    private fun StringBuilder.quoted(value: String) {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u").append(ch.code.toString(16).padStart(4, '0')) else append(ch)
            }
        }
        append('"')
    }
}
