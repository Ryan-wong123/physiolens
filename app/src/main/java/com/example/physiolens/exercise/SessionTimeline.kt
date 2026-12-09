package com.example.physiolens.exercise

/** How well one stretch of a session went (the old dance summary's good / OK / needs work). */
enum class SegmentLabel { GOOD, OK, BAD }

/**
 * A stretch of a camera session: a few repetitions in a row. Times are in active session time (pauses left out),
 * counted from the start of the session; [reps] and [goodReps] count the repetitions that ended in it.
 */
data class TimelineSegment(val startMs: Long, val endMs: Long, val reps: Int, val goodReps: Int) {
    /** The share of this stretch's reps with good form, 0..1. */
    val share: Double get() = if (reps <= 0) 0.0 else goodReps.toDouble() / reps

    val label: SegmentLabel
        get() = when {
            share >= GOOD_AT -> SegmentLabel.GOOD
            share >= OK_AT -> SegmentLabel.OK
            else -> SegmentLabel.BAD
        }

    companion object {
        const val GOOD_AT = 0.8
        const val OK_AT = 0.5
    }
}

/** A form cue shown during the session, at [tMs] of active session time ([text] is the rule's cue, at most 60 characters). */
data class TimelineCue(val tMs: Long, val text: String)

/**
 * The breakdown of a camera session over time (T197): the segments, which give the donut, the bars and the form line, and the
 * cues that were shown. Numbers and the physiotherapist's own cue wording only; no frame, landmark or note.
 */
data class SessionTimeline(val segments: List<TimelineSegment> = emptyList(), val cues: List<TimelineCue> = emptyList()) {
    val isEmpty: Boolean get() = segments.isEmpty()

    /** The end of the last segment, the length the bars are drawn against. */
    val spanMs: Long get() = segments.maxOfOrNull { it.endMs } ?: 0L

    companion object {
        val EMPTY = SessionTimeline()

        // Limits in firestore.rules (a larger list could never sync).
        const val MAX_SEGMENTS = 12
        const val MAX_CUES = 20
        const val MAX_CUE_TEXT = 60

        /** The most repetitions are grouped into this many segments; a short session has about two reps per segment. */
        const val TARGET_SEGMENTS = 10
    }
}

/** Where the patient logged pain in a session: [tMs] on the timeline, [level] 0-10, after repetition [atRep]. */
data class PainMark(val tMs: Long, val level: Int, val atRep: Int)

/** One counted repetition: when it ended (active time) and whether its form was good. */
data class RepMark(val atMs: Long, val good: Boolean)

object TimelineBuilder {
    private const val SAME_CUE_GAP_MS = 5_000L

    /**
     * Groups the counted reps, in order, into at most [SessionTimeline.TARGET_SEGMENTS] segments of about two or more reps each,
     * sizes differing by at most one. Segments touch: each starts where the one before ended (the first at 0).
     */
    fun segments(reps: List<RepMark>): List<TimelineSegment> {
        val n = reps.size
        if (n == 0) return emptyList()
        val count = minOf(SessionTimeline.TARGET_SEGMENTS, maxOf(1, (n + 1) / 2))
        val base = n / count
        val extra = n % count
        val out = ArrayList<TimelineSegment>(count)
        var index = 0
        var start = 0L
        for (s in 0 until count) {
            val size = base + if (s < extra) 1 else 0
            val slice = reps.subList(index, index + size)
            val end = maxOf(start, slice.last().atMs)
            out += TimelineSegment(start, end, size, slice.count { it.good })
            start = end
            index += size
        }
        return out
    }

    /** Adds a cue to [log] unless the same wording was shown within the last few seconds or the log is full. */
    fun addCue(log: MutableList<TimelineCue>, atMs: Long, text: String) {
        val clean = text.trim().take(SessionTimeline.MAX_CUE_TEXT)
        if (clean.isEmpty() || log.size >= SessionTimeline.MAX_CUES) return
        val sameBefore = log.lastOrNull { it.text == clean }
        if (sameBefore != null && atMs - sameBefore.tMs < SAME_CUE_GAP_MS) return
        log += TimelineCue(atMs.coerceAtLeast(0L), clean)
    }

    /**
     * Places each pain entry on the timeline: the segments say how many reps ended in which stretch, so a rep count is turned
     * into a time inside its segment. Rep 0 is the start; a count past the last rep is the end. Nothing without segments.
     */
    fun painMarks(timeline: SessionTimeline, events: List<PainEvent>): List<PainMark> {
        if (timeline.isEmpty) return emptyList()
        return events.map { e ->
            var before = 0
            var time = timeline.spanMs
            if (e.atRep <= 0) time = 0L
            else for (s in timeline.segments) {
                if (e.atRep <= before + s.reps) {
                    time = s.startMs + ((e.atRep - before).toDouble() / s.reps * (s.endMs - s.startMs)).toLong()
                    break
                }
                before += s.reps
            }
            PainMark(time, e.level, e.atRep)
        }.sortedBy { it.tMs }
    }

    fun build(reps: List<RepMark>, cues: List<TimelineCue>): SessionTimeline =
        SessionTimeline(segments(reps), cues.take(SessionTimeline.MAX_CUES))

    /** Clamps a timeline to what the server rules accept (used for every record, also one read back from the cloud). */
    fun sanitize(t: SessionTimeline, maxSpanMs: Long): SessionTimeline {
        val segments = t.segments.take(SessionTimeline.MAX_SEGMENTS).mapNotNull { s ->
            val reps = s.reps.coerceIn(0, ExerciseSessionRecord.MAX_REPS)
            if (reps == 0) return@mapNotNull null
            val start = s.startMs.coerceIn(0L, maxSpanMs)
            TimelineSegment(start, s.endMs.coerceIn(start, maxSpanMs), reps, s.goodReps.coerceIn(0, reps))
        }
        val cues = t.cues.take(SessionTimeline.MAX_CUES).mapNotNull { c ->
            val text = c.text.trim().take(SessionTimeline.MAX_CUE_TEXT)
            if (text.isEmpty()) null else TimelineCue(c.tMs.coerceIn(0L, maxSpanMs), text)
        }
        return if (segments.isEmpty()) SessionTimeline.EMPTY else SessionTimeline(segments, cues)
    }

    // ---- storage: the Room columns hold these as JSON, Firestore as lists of maps ----

    fun segmentsToJson(list: List<TimelineSegment>): String =
        list.joinToString(",", "[", "]") { "{\"startMs\":${it.startMs},\"endMs\":${it.endMs},\"reps\":${it.reps},\"good\":${it.goodReps}}" }

    fun cuesToJson(list: List<TimelineCue>): String =
        list.joinToString(",", "[", "]") { "{\"tMs\":${it.tMs},\"text\":${quote(it.text)}}" }

    fun segmentsFromList(raw: List<*>?): List<TimelineSegment> = raw.orEmpty().mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        TimelineSegment(
            startMs = (m["startMs"] as? Number)?.toLong() ?: return@mapNotNull null,
            endMs = (m["endMs"] as? Number)?.toLong() ?: return@mapNotNull null,
            reps = (m["reps"] as? Number)?.toInt() ?: return@mapNotNull null,
            goodReps = (m["good"] as? Number)?.toInt() ?: return@mapNotNull null
        )
    }

    fun cuesFromList(raw: List<*>?): List<TimelineCue> = raw.orEmpty().mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        TimelineCue((m["tMs"] as? Number)?.toLong() ?: return@mapNotNull null, (m["text"] as? String) ?: return@mapNotNull null)
    }

    fun segmentsToMaps(list: List<TimelineSegment>): List<Map<String, Any>> =
        list.map { mapOf("startMs" to it.startMs, "endMs" to it.endMs, "reps" to it.reps.toLong(), "good" to it.goodReps.toLong()) }

    fun cuesToMaps(list: List<TimelineCue>): List<Map<String, Any>> = list.map { mapOf("tMs" to it.tMs, "text" to it.text) }

    private fun quote(text: String): String = buildString {
        append('"')
        for (c in text) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append(' ')
            else -> append(c)
        }
        append('"')
    }
}
