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
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    fun problems(): List<String> = buildList {
        if (title.isBlank()) add("title is required")
        if (targetAudience.length > MAX_AUDIENCE) add("targetAudience must be <= $MAX_AUDIENCE characters")
        if (durationWeeks !in 1..26) add("durationWeeks must be 1-26")
        if (weeks.size > durationWeeks) add("more weeks than durationWeeks")
        weeks.forEach { w -> w.days.forEach { d -> d.items.forEach { addAll(it.problems()) } } }
    }

    companion object {
        const val MAX_AUDIENCE = 200
    }
}
