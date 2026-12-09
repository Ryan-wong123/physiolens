package com.example.physiolens.therapist

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramDay
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.program.ProgramWeek

/**
 * Maps exercises and programs to and from Firestore documents (data-model.md "Content";
 * firestore.rules `validExercise` / `validProgram`). The document id is not stored as a field.
 * Server-managed fields (`likeCount`, `commentCount`, `hidden`, `hiddenReason`) are written only
 * on creation, at their defaults, as the rules require.
 */
object ExerciseMapper {

    /** Fields the author writes. [forCreate] adds the server fields at their required defaults. */
    fun toMap(e: Exercise, forCreate: Boolean): Map<String, Any?> = buildMap {
        put("authorUid", e.authorUid)
        put("authorUsername", e.authorUsername)
        put("title", e.title)
        put("bodyArea", e.bodyArea)
        put("goal", e.goal)
        put("difficulty", e.difficulty.toLong())
        put("purpose", e.purpose)
        put("instructions", e.instructions)
        put("commonMistakes", e.commonMistakes)
        put("precautions", e.precautions)
        put("demoVideoPath", e.demoVideoPath)
        put("thumbPath", e.thumbPath)
        put("feedbackMode", e.feedbackMode.wire)
        put("referencePath", e.referencePath)
        put("version", e.version.toLong())
        put("visibility", e.visibility.wire)
        put("status", e.status.wire)
        put("changeNote", e.changeNote)
        put("createdAt", e.createdAt)
        put("updatedAt", e.updatedAt)
        // Spec 002: written only for AI-assisted exercises, so other documents keep their shape.
        // A null review time clears an earlier one when a new AI draft is inserted (FR-013).
        if (e.aiAssisted) {
            put("aiAssisted", true)
            put("aiReviewedAt", e.aiReviewedAt)
        }
        if (forCreate) {
            put("hidden", false)
            put("likeCount", 0L)
            put("commentCount", 0L)
        }
    }

    fun fromMap(id: String, m: Map<String, Any?>): Exercise? {
        val authorUid = m["authorUid"] as? String ?: return null
        val title = m["title"] as? String ?: return null
        return Exercise(
            id = id,
            authorUid = authorUid,
            authorUsername = m["authorUsername"] as? String ?: "",
            title = title,
            bodyArea = m["bodyArea"] as? String ?: "",
            goal = m["goal"] as? String ?: "",
            difficulty = (m["difficulty"] as? Number)?.toInt() ?: 1,
            purpose = m["purpose"] as? String ?: "",
            instructions = strings(m["instructions"]),
            commonMistakes = strings(m["commonMistakes"]),
            precautions = strings(m["precautions"]),
            demoVideoPath = m["demoVideoPath"] as? String,
            thumbPath = m["thumbPath"] as? String,
            feedbackMode = FeedbackMode.fromWire(m["feedbackMode"] as? String) ?: FeedbackMode.TIMER,
            referencePath = m["referencePath"] as? String,
            version = (m["version"] as? Number)?.toInt() ?: 1,
            visibility = Visibility.fromWire(m["visibility"] as? String) ?: Visibility.PRIVATE,
            status = PublishStatus.fromWire(m["status"] as? String) ?: PublishStatus.DRAFT,
            likeCount = (m["likeCount"] as? Number)?.toInt() ?: 0,
            commentCount = (m["commentCount"] as? Number)?.toInt() ?: 0,
            hidden = m["hidden"] as? Boolean ?: false,
            hiddenReason = m["hiddenReason"] as? String,
            changeNote = m["changeNote"] as? String,
            createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L,
            updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L,
            aiAssisted = m["aiAssisted"] as? Boolean ?: false,
            aiReviewedAt = (m["aiReviewedAt"] as? Number)?.toLong()
        )
    }

    private fun strings(v: Any?): List<String> = (v as? List<*>).orEmpty().filterIsInstance<String>()
}

object ProgramMapper {

    /** The schedule as Firestore maps; shared with enrollments, which snapshot it (research R5). */
    fun weeksToMaps(weeks: List<ProgramWeek>): List<Map<String, Any?>> = weeks.map { w ->
        mapOf(
            "days" to w.days.map { d ->
                mapOf("items" to d.items.map { i ->
                    mapOf(
                        "exerciseId" to i.exerciseId,
                        "exerciseVersion" to i.exerciseVersion.toLong(),
                        "sets" to i.sets.toLong(),
                        "reps" to i.reps.toLong(),
                        "holdSeconds" to i.holdSeconds.toLong(),
                        "restSeconds" to i.restSeconds.toLong()
                    )
                })
            },
            "restDays" to w.restDays.map { it.toLong() }
        )
    }

    fun weeksFromMaps(raw: Any?): List<ProgramWeek> = (raw as? List<*>).orEmpty().mapNotNull { rawWeek ->
        val w = rawWeek as? Map<*, *> ?: return@mapNotNull null
        ProgramWeek(
            days = (w["days"] as? List<*>).orEmpty().mapNotNull { rawDay ->
                val d = rawDay as? Map<*, *> ?: return@mapNotNull null
                ProgramDay(items = (d["items"] as? List<*>).orEmpty().mapNotNull { rawItem ->
                    val i = rawItem as? Map<*, *> ?: return@mapNotNull null
                    ProgramItem(
                        exerciseId = i["exerciseId"] as? String ?: return@mapNotNull null,
                        exerciseVersion = (i["exerciseVersion"] as? Number)?.toInt() ?: 1,
                        sets = (i["sets"] as? Number)?.toInt() ?: 1,
                        reps = (i["reps"] as? Number)?.toInt() ?: 1,
                        holdSeconds = (i["holdSeconds"] as? Number)?.toInt() ?: 0,
                        restSeconds = (i["restSeconds"] as? Number)?.toInt() ?: 0
                    )
                })
            },
            restDays = (w["restDays"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }
        )
    }

    fun toMap(p: Program, forCreate: Boolean): Map<String, Any?> = buildMap {
        put("authorUid", p.authorUid)
        put("authorUsername", p.authorUsername)
        put("title", p.title)
        put("targetAudience", p.targetAudience)
        put("bodyArea", p.bodyArea)
        put("durationWeeks", p.durationWeeks.toLong())
        put("weeks", weeksToMaps(p.weeks))
        put("progressionNote", p.progressionNote)
        put("visibility", p.visibility.wire)
        put("status", p.status.wire)
        put("version", p.version.toLong())
        put("changeNote", p.changeNote)
        put("createdAt", p.createdAt)
        put("updatedAt", p.updatedAt)
        if (forCreate) {
            put("hidden", false)
            put("likeCount", 0L)
            put("commentCount", 0L)
        }
    }

    fun fromMap(id: String, m: Map<String, Any?>): Program? {
        val authorUid = m["authorUid"] as? String ?: return null
        val title = m["title"] as? String ?: return null
        val weeks = weeksFromMaps(m["weeks"])
        return Program(
            id = id,
            authorUid = authorUid,
            authorUsername = m["authorUsername"] as? String ?: "",
            title = title,
            targetAudience = m["targetAudience"] as? String ?: "",
            bodyArea = m["bodyArea"] as? String ?: "",
            durationWeeks = (m["durationWeeks"] as? Number)?.toInt() ?: 1,
            weeks = weeks,
            progressionNote = m["progressionNote"] as? String ?: "",
            visibility = Visibility.fromWire(m["visibility"] as? String) ?: Visibility.PRIVATE,
            status = PublishStatus.fromWire(m["status"] as? String) ?: PublishStatus.DRAFT,
            version = (m["version"] as? Number)?.toInt() ?: 1,
            likeCount = (m["likeCount"] as? Number)?.toInt() ?: 0,
            commentCount = (m["commentCount"] as? Number)?.toInt() ?: 0,
            hidden = m["hidden"] as? Boolean ?: false,
            hiddenReason = m["hiddenReason"] as? String,
            changeNote = m["changeNote"] as? String,
            createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L,
            updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L
        )
    }
}
