package com.example.physiolens.exercise

import com.example.physiolens.posedetection.PoseTemplateJson
import kotlin.math.cos
import kotlin.math.sin

/** Helpers for exercise tests: hand-built landmark frames and the pose fixtures in test resources. */
object PoseTestData {

    /**
     * A full 33-landmark frame where every joint sits at (0.5, 0.5) with [defaultVisibility],
     * except the joints given in [joints] as (x, y) or (x, y, visibility).
     */
    fun frame(
        joints: Map<LandmarkName, FloatArray>,
        defaultVisibility: Float = 0.9f
    ): List<Float> {
        val out = MutableList(LandmarkName.COUNT * LandmarkName.STRIDE) { 0f }
        for (name in LandmarkName.entries) {
            val base = name.ordinal * LandmarkName.STRIDE
            val j = joints[name]
            out[base] = j?.get(0) ?: 0.5f
            out[base + 1] = j?.get(1) ?: 0.5f
            out[base + 2] = 0f
            out[base + 3] = if (j != null && j.size > 2) j[2] else defaultVisibility
        }
        return out
    }

    fun at(x: Float, y: Float, visibility: Float = 0.95f) = floatArrayOf(x, y, visibility)

    /**
     * Three joints a-b-c with the angle at b equal to [angleDeg]: b at (cx, cy), a straight above b,
     * c rotated from a by the angle. Other joints default as in [frame].
     */
    fun angleFrame(
        a: LandmarkName,
        b: LandmarkName,
        c: LandmarkName,
        angleDeg: Double,
        extra: Map<LandmarkName, FloatArray> = emptyMap(),
        cx: Float = 0.5f,
        cy: Float = 0.5f,
        length: Float = 0.15f
    ): List<Float> {
        val r = Math.toRadians(angleDeg)
        val joints = mutableMapOf(
            a to at(cx, cy - length),
            b to at(cx, cy),
            c to at(cx + (length * sin(r)).toFloat(), cy - (length * cos(r)).toFloat())
        )
        joints.putAll(extra)
        return frame(joints)
    }

    // ---- fixtures ----

    data class Fixture(
        val name: String,
        val reference: ExerciseReference,
        val expectedReps: Int,
        val expectedGoodReps: Int,
        val aspectRatio: Float,
        val frames: List<Pair<Long, List<List<Float>>>>,
        val synthetic: Boolean
    )

    fun loadFixture(name: String): Fixture {
        val stream = PoseTestData::class.java.classLoader!!.getResourceAsStream("pose-fixtures/$name")
            ?: error("missing fixture $name")
        val text = stream.bufferedReader().use { it.readText() }
        val root = PoseTemplateJson.parseJsonValue(text) as Map<*, *>
        val refResult = ExerciseReferenceParser.parse(root["reference"] as Map<*, *>)
        val reference = (refResult as? ReferenceParseResult.Success)?.reference
            ?: error("fixture $name has an invalid reference: $refResult")
        val frames = (root["frames"] as List<*>).map { raw ->
            val f = raw as Map<*, *>
            val people = (f["people"] as List<*>).map { person ->
                (person as List<*>).map { (it as Number).toFloat() }
            }
            (f["tms"] as Number).toLong() to people
        }
        return Fixture(
            name = name,
            reference = reference,
            expectedReps = (root["expectedReps"] as Number).toInt(),
            expectedGoodReps = (root["expectedGoodReps"] as Number).toInt(),
            aspectRatio = (root["aspectRatio"] as? Number)?.toFloat() ?: 1f,
            frames = frames,
            synthetic = root["synthetic"] == true
        )
    }

    /** Runs a fixture through a fresh engine; returns the engine and every event. */
    fun run(fixture: Fixture): Pair<LiveSessionEngine, List<Pair<Long, SessionEvent>>> {
        val engine = LiveSessionEngine(fixture.reference)
        val events = mutableListOf<Pair<Long, SessionEvent>>()
        for ((t, people) in fixture.frames) {
            engine.onFrame(t, people, fixture.aspectRatio).forEach { events += t to it }
        }
        return engine to events
    }

    val SQUAT_REFERENCE_JSON = """
        {
          "schemaVersion": 1,
          "exerciseId": "ex-1",
          "exerciseVersion": 3,
          "approvedBy": "therapist-1",
          "approvedAt": 1765000000000,
          "poseTrack": {"fps": 2, "frames": [{"tms": 0, "landmarks": [0.1, 0.2, 0.0, 0.9]}], "tracks": []},
          "repModel": {
            "primaryAngle": { "joints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"] },
            "startAngleDeg": 170,
            "peakAngleDeg": 90,
            "toleranceDeg": 12,
            "minRepDurationMs": 1200,
            "holdMs": 0,
            "smoothingWindow": 5,
            "side": "left"
          },
          "formRules": [
            {
              "id": "back-straight",
              "joints": ["LEFT_SHOULDER", "LEFT_HIP", "LEFT_KNEE"],
              "minDeg": 160,
              "maxDeg": 185,
              "appliesTo": "throughout",
              "cue": "Keep your back straight",
              "severity": "warn"
            }
          ],
          "framing": {
            "requiredJoints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"],
            "cameraHint": "Place the phone at hip height, about two metres away, showing your side"
          },
          "stopRules": [
            { "id": "asymmetry", "description": "Stop if the movement is very uneven", "maxAsymmetryDeg": 40 }
          ],
          "somethingNew": {"nested": [1, 2, 3]}
        }
    """.trimIndent()
}
