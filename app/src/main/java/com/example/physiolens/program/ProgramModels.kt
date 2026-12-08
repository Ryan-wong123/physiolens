package com.example.physiolens.program

import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility

/**
 * One prescribed exercise inside a program day (data-model.md `Program.weeks[].days[].items[]`).
 * Limits: sets 1-10, reps 1-50, hold 0-120 s.
 */
data class ProgramItem(
    val exerciseId: String,
    val exerciseVersion: Int = 1,
    val sets: Int = 1,
    val reps: Int = 1,
    val holdSeconds: Int = 0,
    val restSeconds: Int = 0
) {
    fun problems(): List<String> = buildList {
        if (exerciseId.isBlank()) add("exerciseId is required")
        if (exerciseVersion < 1) add("exerciseVersion must be at least 1")
        if (sets !in 1..10) add("sets must be 1-10")
        if (reps !in 1..50) add("reps must be 1-50")
        if (holdSeconds !in 0..120) add("holdSeconds must be 0-120")
        if (restSeconds < 0) add("restSeconds must not be negative")
    }
}

/** One day of a program week. */
data class ProgramDay(val items: List<ProgramItem> = emptyList())

/** One week of a program: its days and the rest days (0-based weekday indices). */
data class ProgramWeek(
    val days: List<ProgramDay> = emptyList(),
    val restDays: List<Int> = emptyList()
)

/**
 * A recovery program, mirroring data-model.md `Program` (Firestore `programs/{programId}`).
 * targetAudience <= 200 characters, durationWeeks 1-26.
 */
data class Program(
    val id: String,
    val authorUid: String,
    val authorUsername: String = "",
    val title: String,
    val targetAudience: String = "",
    val bodyArea: String = "",
    val durationWeeks: Int = 1,
    val weeks: List<ProgramWeek> = emptyList(),
    val progressionNote: String = "",
    val visibility: Visibility = Visibility.PRIVATE,
    val status: PublishStatus = PublishStatus.DRAFT,
    val version: Int = 1,
    val likeCount: Int = 0,
    val commentCount: Int = 0,
    val hidden: Boolean = false,
    /** Why a server function hid it (`suspension`, `invalid`, `report`); author-facing only. */
    val hiddenReason: String? = null,
    /** What changed in the latest published version (FR-095); <= 200 characters. */
    val changeNote: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    /** Every exercise item in the schedule, in order. */
    val items: List<ProgramItem> get() = weeks.flatMap { w -> w.days.flatMap { it.items } }

    fun problems(): List<String> = buildList {
        if (title.isBlank() || title.length > MAX_TITLE) add("title must be 1-$MAX_TITLE characters")
        if (progressionNote.length > MAX_PROGRESSION_NOTE) add("progression note must be <= $MAX_PROGRESSION_NOTE characters")
        if (items.size > MAX_ITEMS) add("at most $MAX_ITEMS exercises in a program")
        if (weeks.any { it.days.size > 7 }) add("a week has at most 7 days")
        if (weeks.any { w -> w.restDays.any { it !in 0..6 } }) add("rest days must be 0-6")
        if ((changeNote?.length ?: 0) > MAX_CHANGE_NOTE) add("change note must be <= $MAX_CHANGE_NOTE characters")
        if (targetAudience.length > MAX_AUDIENCE) add("targetAudience must be <= $MAX_AUDIENCE characters")
        if (durationWeeks !in 1..26) add("durationWeeks must be 1-26")
        if (weeks.size > durationWeeks) add("more weeks than durationWeeks")
        weeks.forEach { w -> w.days.forEach { d -> d.items.forEach { addAll(it.problems()) } } }
    }

    /** Problems that block publishing: the draft rules plus at least one exercise. */
    fun publishProblems(): List<String> = problems() + buildList {
        if (items.isEmpty()) add("add at least one exercise")
    }

    companion object {
        const val MAX_AUDIENCE = 200
        const val MAX_TITLE = 80
        const val MAX_PROGRESSION_NOTE = 500
        const val MAX_ITEMS = 200
        const val MAX_CHANGE_NOTE = 200
    }
}
