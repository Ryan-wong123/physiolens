package com.example.physiolens.program

/**
 * What changed between two versions of a program's schedule, in plain words (FR-034, T075).
 * Compared by position: week by week, training day by training day, exercise by exercise
 * (matched on the exercise id). A new exercise version alone is not a target change: the
 * exercise change note covers that (T066).
 */
object ProgramChange {

    fun targetsChanged(old: List<ProgramWeek>, new: List<ProgramWeek>): Boolean = diff(old, new, { it }).isNotEmpty()

    /** At most [maxLines] lines, then "and N more changes". */
    fun describe(old: List<ProgramWeek>, new: List<ProgramWeek>, title: (String) -> String, maxLines: Int = 6): List<String> {
        val all = diff(old, new, title)
        if (all.size <= maxLines) return all
        return all.take(maxLines) + "and ${all.size - maxLines} more changes"
    }

    /** "3 × 10" or "2 × 8, hold 5 s". */
    fun target(item: ProgramItem): String =
        "${item.sets} × ${item.reps}" + if (item.holdSeconds > 0) ", hold ${item.holdSeconds} s" else ""

    private fun diff(old: List<ProgramWeek>, new: List<ProgramWeek>, title: (String) -> String): List<String> = buildList {
        for (w in 0 until maxOf(old.size, new.size)) {
            val before = old.getOrNull(w)
            val after = new.getOrNull(w)
            when {
                before == null -> { add("Week ${w + 1} added"); continue }
                after == null -> { add("Week ${w + 1} removed"); continue }
            }
            if (before!!.restDays.sorted() != after!!.restDays.sorted()) add("Week ${w + 1}: rest days changed")
            for (d in 0 until maxOf(before.days.size, after.days.size)) {
                val where = "Week ${w + 1}, day ${d + 1}"
                val a = before.days.getOrNull(d)?.items.orEmpty()
                val b = after.days.getOrNull(d)?.items.orEmpty()
                if (before.days.getOrNull(d) == null) { add("$where added"); continue }
                if (after.days.getOrNull(d) == null) { add("$where removed"); continue }
                for (item in b) {
                    val prev = a.firstOrNull { it.exerciseId == item.exerciseId }
                    when {
                        prev == null -> add("$where: ${title(item.exerciseId)} added (${target(item)})")
                        target(prev) != target(item) -> add("$where: ${title(item.exerciseId)} ${target(prev)} → ${target(item)}")
                    }
                }
                for (item in a) if (b.none { it.exerciseId == item.exerciseId }) add("$where: ${title(item.exerciseId)} removed")
            }
        }
    }
}
