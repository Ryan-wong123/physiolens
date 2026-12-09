package com.example.physiolens.exercise

import com.example.physiolens.posedetection.PoseTemplateJson
import com.example.physiolens.progress.ExerciseSessionEntity
import java.util.TimeZone
import java.util.UUID

/** How a session was done (data-model.md, Exercise session.mode). */
enum class SessionMode(val wire: String) {
    /** Camera with rep counting and form cues. */
    LIVE("live"),

    /** Timer on screen, reps counted by the user. */
    TIMER("timer"),

    /** Logged afterwards without camera or timer. */
    MANUAL("manual");

    companion object {
        fun fromWire(value: String?): SessionMode? = entries.firstOrNull { it.wire == value }
    }
}

/** A pain report during a session (data-model.md, Exercise session.painEvents). */
data class PainEvent(val atRep: Int, val level: Int)

/**
 * One finished session, as saved on the device and synced to `users/{uid}/exerciseSessions/{sessionId}`.
 * Holds numbers only: no camera frame, landmark or note is ever part of it (FR-025).
 */
data class ExerciseSessionRecord(
    val sessionId: String,
    val ownerUid: String,
    val exerciseId: String,
    val exerciseVersion: Int,
    val enrollmentId: String? = null,
    val startedAt: Long,
    val tzOffsetMinutes: Int,
    val durationMs: Long,
    val mode: SessionMode,
    val repsTotal: Int,
    val repsGood: Int,
    val formScore: Double,
    val romDegrees: Double? = null,
    val painEvents: List<PainEvent> = emptyList(),
    val synced: Boolean = false,
    /** The breakdown over time of a camera session (T197); empty for timer and logged sessions and for older sessions. */
    val timeline: SessionTimeline = SessionTimeline.EMPTY
) {
    companion object {
        // Limits from firestore.rules / data-model.md; a record outside them could never sync.
        const val MAX_REPS = 500
        const val MAX_DURATION_MS = 6L * 60 * 60 * 1000
        const val MAX_PAIN_EVENTS = 20
        const val MAX_ID_LENGTH = 128

        /**
         * Builds a record that always passes the server rules: counts, duration, score and
         * range of motion are clamped, good reps never exceed total reps and pain events are
         * capped (the first ones are kept: the earliest report matters most).
         */
        fun create(
            ownerUid: String,
            exerciseId: String,
            exerciseVersion: Int,
            startedAt: Long,
            durationMs: Long,
            mode: SessionMode,
            repsTotal: Int,
            repsGood: Int,
            formScore: Double,
            romDegrees: Double?,
            painEvents: List<PainEvent>,
            enrollmentId: String? = null,
            sessionId: String = UUID.randomUUID().toString(),
            tzOffsetMinutes: Int = TimeZone.getDefault().getOffset(startedAt) / 60_000,
            timeline: SessionTimeline = SessionTimeline.EMPTY
        ): ExerciseSessionRecord {
            val total = repsTotal.coerceIn(0, MAX_REPS)
            return ExerciseSessionRecord(
                sessionId = sessionId,
                ownerUid = ownerUid,
                exerciseId = exerciseId.take(MAX_ID_LENGTH),
                exerciseVersion = exerciseVersion.coerceAtLeast(1),
                enrollmentId = enrollmentId?.takeIf { it.isNotBlank() }?.take(MAX_ID_LENGTH),
                startedAt = startedAt,
                tzOffsetMinutes = tzOffsetMinutes.coerceIn(-840, 840),
                durationMs = durationMs.coerceIn(0L, MAX_DURATION_MS),
                mode = mode,
                repsTotal = total,
                repsGood = repsGood.coerceIn(0, total),
                formScore = if (formScore.isNaN()) 0.0 else formScore.coerceIn(0.0, 1.0),
                romDegrees = romDegrees?.takeIf { it.isFinite() }?.coerceIn(0.0, 360.0),
                painEvents = painEvents.take(MAX_PAIN_EVENTS).map {
                    PainEvent(atRep = it.atRep.coerceIn(0, MAX_REPS), level = it.level.coerceIn(0, 10))
                },
                timeline = if (mode == SessionMode.LIVE) TimelineBuilder.sanitize(timeline, MAX_DURATION_MS) else SessionTimeline.EMPTY
            )
        }
    }
}

/** A saved session as the summary shows it: [synced] is true once the cloud copy is confirmed. */
data class SavedSession(val record: ExerciseSessionRecord, val synced: Boolean, val endedByPain: Boolean)

/** Converts between the record, the Room row and the Firestore document. */
object ExerciseSessionMapper {

    fun toEntity(r: ExerciseSessionRecord): ExerciseSessionEntity = ExerciseSessionEntity(
        sessionId = r.sessionId,
        ownerUid = r.ownerUid,
        exerciseId = r.exerciseId,
        exerciseVersion = r.exerciseVersion,
        enrollmentId = r.enrollmentId,
        startedAt = r.startedAt,
        tzOffsetMinutes = r.tzOffsetMinutes,
        durationMs = r.durationMs,
        mode = r.mode.wire,
        repsTotal = r.repsTotal,
        repsGood = r.repsGood,
        formScore = r.formScore,
        romDegrees = r.romDegrees,
        painEventsJson = painEventsToJson(r.painEvents),
        synced = r.synced,
        segmentsJson = TimelineBuilder.segmentsToJson(r.timeline.segments),
        cuesJson = TimelineBuilder.cuesToJson(r.timeline.cues)
    )

    fun fromEntity(e: ExerciseSessionEntity): ExerciseSessionRecord = ExerciseSessionRecord(
        sessionId = e.sessionId,
        ownerUid = e.ownerUid,
        exerciseId = e.exerciseId,
        exerciseVersion = e.exerciseVersion,
        enrollmentId = e.enrollmentId,
        startedAt = e.startedAt,
        tzOffsetMinutes = e.tzOffsetMinutes,
        durationMs = e.durationMs,
        mode = SessionMode.fromWire(e.mode) ?: SessionMode.MANUAL,
        repsTotal = e.repsTotal,
        repsGood = e.repsGood,
        formScore = e.formScore,
        romDegrees = e.romDegrees,
        painEvents = painEventsFromJson(e.painEventsJson),
        synced = e.synced,
        timeline = timelineFromJson(e.segmentsJson, e.cuesJson)
    )

    /**
     * The Firestore document, matching the `exerciseSessions` rule's field list exactly.
     * Absent optional values are left out (the rules refuse a null `enrollmentId`).
     */
    fun toFirestore(e: ExerciseSessionEntity): Map<String, Any> = buildMap {
        put("exerciseId", e.exerciseId)
        put("exerciseVersion", e.exerciseVersion.toLong())
        e.enrollmentId?.takeIf { it.isNotBlank() }?.let { put("enrollmentId", it) }
        put("startedAt", e.startedAt)
        put("tzOffsetMinutes", e.tzOffsetMinutes.toLong())
        put("durationMs", e.durationMs)
        put("mode", e.mode)
        put("repsTotal", e.repsTotal.toLong())
        put("repsGood", e.repsGood.toLong())
        put("formScore", e.formScore)
        e.romDegrees?.let { put("romDegrees", it) }
        put("painEvents", painEventsFromJson(e.painEventsJson).map {
            mapOf("atRep" to it.atRep.toLong(), "level" to it.level.toLong())
        })
        val timeline = timelineFromJson(e.segmentsJson, e.cuesJson)
        if (timeline.segments.isNotEmpty()) put("segments", TimelineBuilder.segmentsToMaps(timeline.segments))
        if (timeline.segments.isNotEmpty() && timeline.cues.isNotEmpty()) put("cues", TimelineBuilder.cuesToMaps(timeline.cues))
    }

    /**
     * Reads a session back from a Firestore document (restore after a reinstall). Null when it is
     * missing something the app relies on. Values are clamped the way [ExerciseSessionRecord.create] does.
     */
    fun fromFirestore(uid: String, id: String, data: Map<String, Any?>): ExerciseSessionRecord? {
        if (id.isBlank() || id.length > ExerciseSessionRecord.MAX_ID_LENGTH) return null
        fun num(key: String) = data[key] as? Number
        val exerciseId = (data["exerciseId"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val startedAt = num("startedAt")?.toLong() ?: return null
        val mode = SessionMode.fromWire(data["mode"] as? String) ?: return null
        val total = (num("repsTotal")?.toInt() ?: 0).coerceIn(0, ExerciseSessionRecord.MAX_REPS)
        val events = (data["painEvents"] as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val atRep = (m["atRep"] as? Number)?.toInt() ?: return@mapNotNull null
            val level = (m["level"] as? Number)?.toInt() ?: return@mapNotNull null
            PainEvent(atRep, level.coerceIn(0, 10))
        }.take(ExerciseSessionRecord.MAX_PAIN_EVENTS)
        return ExerciseSessionRecord(
            sessionId = id, ownerUid = uid, exerciseId = exerciseId,
            exerciseVersion = num("exerciseVersion")?.toInt() ?: 1,
            enrollmentId = (data["enrollmentId"] as? String)?.takeIf { it.isNotBlank() },
            startedAt = startedAt, tzOffsetMinutes = num("tzOffsetMinutes")?.toInt() ?: 0,
            durationMs = (num("durationMs")?.toLong() ?: 0L).coerceIn(0L, ExerciseSessionRecord.MAX_DURATION_MS),
            mode = mode, repsTotal = total,
            repsGood = (num("repsGood")?.toInt() ?: 0).coerceIn(0, total),
            formScore = (num("formScore")?.toDouble() ?: 0.0).coerceIn(0.0, 1.0),
            romDegrees = num("romDegrees")?.toDouble(), painEvents = events, synced = true,
            timeline = if (mode == SessionMode.LIVE) TimelineBuilder.sanitize(
                SessionTimeline(
                    TimelineBuilder.segmentsFromList(data["segments"] as? List<*>),
                    TimelineBuilder.cuesFromList(data["cues"] as? List<*>)
                ),
                ExerciseSessionRecord.MAX_DURATION_MS
            ) else SessionTimeline.EMPTY
        )
    }

    /** Reads the two timeline columns; anything unreadable gives an empty timeline rather than an error. */
    fun timelineFromJson(segmentsJson: String?, cuesJson: String?): SessionTimeline {
        fun list(json: String?): List<*>? =
            if (json.isNullOrBlank()) null else runCatching { PoseTemplateJson.parseJsonValue(json) as? List<*> }.getOrNull()
        return TimelineBuilder.sanitize(
            SessionTimeline(TimelineBuilder.segmentsFromList(list(segmentsJson)), TimelineBuilder.cuesFromList(list(cuesJson))),
            ExerciseSessionRecord.MAX_DURATION_MS
        )
    }

    fun painEventsToJson(events: List<PainEvent>): String =
        events.joinToString(separator = ",", prefix = "[", postfix = "]") {
            "{\"atRep\":${it.atRep},\"level\":${it.level}}"
        }

    fun painEventsFromJson(json: String?): List<PainEvent> {
        if (json.isNullOrBlank()) return emptyList()
        val list = runCatching { PoseTemplateJson.parseJsonValue(json) as? List<*> }.getOrNull() ?: return emptyList()
        return list.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val atRep = (m["atRep"] as? Number)?.toInt() ?: return@mapNotNull null
            val level = (m["level"] as? Number)?.toInt() ?: return@mapNotNull null
            PainEvent(atRep, level)
        }
    }
}
