package com.example.physiolens.exercise

import java.util.Locale

/** What the library is narrowed to (FR-010). A null or blank field means "any". */
data class LibraryFilter(
    val query: String = "",
    val bodyArea: String? = null,
    val goal: String? = null,
    val difficulty: Int? = null
) {
    val isActive: Boolean
        get() = query.isNotBlank() || bodyArea != null || goal != null || difficulty != null
}

/**
 * "Updated 12 Mar 2026" for the detail screen (FR-013), or null when the time is unknown
 * (bundled demos have none).
 */
fun updatedText(updatedAtMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String? {
    if (updatedAtMs <= 0L) return null
    val date = java.time.Instant.ofEpochMilli(updatedAtMs).atZone(zone).toLocalDate()
    val month = date.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
    return "Updated ${date.dayOfMonth} $month ${date.year}"
}

/** Pure browsing helpers for the exercise library (T107, FR-010, FR-011). */
object ExerciseBrowse {

    /** Readable names for the body-area values (data-model.md Recovery context.bodyAreas). */
    fun bodyAreaLabel(value: String): String = when (areaKey(value)) {
        "KNEE" -> "Knee"
        "HIP" -> "Hip"
        "ANKLE_FOOT" -> "Ankle and foot"
        "SHOULDER" -> "Shoulder"
        "ELBOW_WRIST" -> "Elbow and wrist"
        "BACK" -> "Back"
        "NECK" -> "Neck"
        "OTHER" -> "Other"
        else -> value.trim().lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    fun difficultyLabel(difficulty: Int): String = when (difficulty) {
        1 -> "Easy"
        2 -> "Moderate"
        else -> "Hard"
    }

    /** Body areas are stored upper case, but bundled demos use lower case; compare without case. */
    fun areaKey(value: String): String = value.trim().uppercase(Locale.ROOT)

    /** Goals are free text (<= 60 characters), so compare them without case or surrounding spaces. */
    fun goalKey(value: String): String = value.trim().lowercase(Locale.ROOT)

    /** The body areas present in [exercises], in alphabetical order of their readable names. */
    fun bodyAreas(exercises: List<Exercise>): List<String> =
        exercises.map { areaKey(it.bodyArea) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedBy { bodyAreaLabel(it).lowercase(Locale.ROOT) }

    /** The goals present in [exercises], as written by the first author who used each, in order. */
    fun goals(exercises: List<Exercise>): List<String> =
        exercises.map { it.goal.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { goalKey(it) }
            .sortedBy { goalKey(it) }

    /** The difficulty levels present in [exercises], easiest first. */
    fun difficulties(exercises: List<Exercise>): List<Int> =
        exercises.map { it.difficulty }.filter { it in 1..3 }.distinct().sorted()

    /**
     * The exercises matching [filter]: the name contains every word typed (any case), and the body
     * area, goal and difficulty equal the chosen ones. Order is kept.
     */
    fun filter(exercises: List<Exercise>, filter: LibraryFilter): List<Exercise> {
        val words = filter.query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return exercises.filter { ex ->
            val title = ex.title.lowercase(Locale.ROOT)
            words.all { title.contains(it) } &&
                (filter.bodyArea == null || areaKey(ex.bodyArea) == areaKey(filter.bodyArea)) &&
                (filter.goal == null || goalKey(ex.goal) == goalKey(filter.goal)) &&
                (filter.difficulty == null || ex.difficulty == filter.difficulty)
        }
    }
}
