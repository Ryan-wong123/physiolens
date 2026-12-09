package com.example.physiolens.exercise

import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.physiolens.core.database.AppDb
import com.example.physiolens.progress.ExerciseSessionEntity
import io.mockk.every
import io.mockk.mockk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T197: the breakdown over time of a camera session: how reps are grouped, how it is stored, and the database step. */
class SessionTimelineTest {

    private fun marks(vararg good: Boolean) = good.mapIndexed { i, g -> RepMark((i + 1) * 5_000L, g) }

    // ---- grouping ----

    @Test
    fun `no reps give no segments`() {
        assertTrue(TimelineBuilder.segments(emptyList()).isEmpty())
        assertTrue(TimelineBuilder.build(emptyList(), emptyList()).isEmpty)
    }

    @Test
    fun `a short session has about two reps per segment and the reps all count`() {
        val s = TimelineBuilder.segments(marks(true, true, false, true, true))
        assertEquals(listOf(2, 2, 1).sortedDescending(), s.map { it.reps }.sortedDescending()) // 5 reps: 3 segments
        assertEquals(3, s.size)
        assertEquals(5, s.sumOf { it.reps })
        assertEquals(4, s.sumOf { it.goodReps })
    }

    @Test
    fun `a long session is grouped into at most ten segments of nearly equal size`() {
        val s = TimelineBuilder.segments(List(47) { RepMark((it + 1) * 3_000L, it % 4 != 0) })
        assertEquals(10, s.size)
        assertEquals(47, s.sumOf { it.reps })
        assertTrue(s.maxOf { it.reps } - s.minOf { it.reps } <= 1)
    }

    @Test
    fun `segments touch, start at zero and never run backwards`() {
        val s = TimelineBuilder.segments(marks(true, false, true, true, false, true))
        assertEquals(0L, s.first().startMs)
        s.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
        s.forEach { assertTrue(it.endMs >= it.startMs) }
        assertEquals(30_000L, s.last().endMs)
    }

    @Test
    fun `a segment is good from 80 percent, ok from 50 and needs work below`() {
        fun label(good: Int, total: Int) = TimelineSegment(0, 1, total, good).label
        assertEquals(SegmentLabel.GOOD, label(4, 5))
        assertEquals(SegmentLabel.GOOD, label(2, 2))
        assertEquals(SegmentLabel.OK, label(3, 5))
        assertEquals(SegmentLabel.OK, label(1, 2))
        assertEquals(SegmentLabel.BAD, label(2, 5))
        assertEquals(SegmentLabel.BAD, label(0, 2))
    }

    // ---- cues ----

    @Test
    fun `the same cue within five seconds is shown once, a later one again`() {
        val log = mutableListOf<TimelineCue>()
        TimelineBuilder.addCue(log, 1_000, "Keep your back straight")
        TimelineBuilder.addCue(log, 3_000, "Keep your back straight")
        TimelineBuilder.addCue(log, 4_000, "Slow down")
        TimelineBuilder.addCue(log, 7_000, "Keep your back straight")
        assertEquals(listOf(1_000L to "Keep your back straight", 4_000L to "Slow down", 7_000L to "Keep your back straight"), log.map { it.tMs to it.text })
    }

    @Test
    fun `cues are trimmed to 60 characters, empty ones dropped and the log is capped at 20`() {
        val log = mutableListOf<TimelineCue>()
        TimelineBuilder.addCue(log, 0, "  ")
        TimelineBuilder.addCue(log, 0, "x".repeat(100))
        assertEquals(1, log.size)
        assertEquals(60, log.single().text.length)
        for (i in 1..40) TimelineBuilder.addCue(log, i * 10_000L, "cue $i")
        assertEquals(SessionTimeline.MAX_CUES, log.size)
    }

    // ---- limits and storage ----

    @Test
    fun `a record keeps the timeline only for camera sessions and within the limits`() {
        val big = SessionTimeline(
            segments = List(20) { TimelineSegment(it * 1_000L, it * 1_000L + 900, 2, 5) },
            cues = List(30) { TimelineCue(it * 1_000L, "cue $it") }
        )
        fun record(mode: SessionMode) = ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 1, durationMs = 60_000, mode = mode,
            repsTotal = 40, repsGood = 20, formScore = 0.5, romDegrees = null, painEvents = emptyList(), timeline = big
        )
        val live = record(SessionMode.LIVE).timeline
        assertEquals(SessionTimeline.MAX_SEGMENTS, live.segments.size)
        assertEquals(SessionTimeline.MAX_CUES, live.cues.size)
        assertTrue(live.segments.all { it.goodReps <= it.reps }) // 5 good of 2 is clamped
        assertTrue(record(SessionMode.TIMER).timeline.isEmpty)
        assertTrue(record(SessionMode.MANUAL).timeline.isEmpty)
    }

    private val timeline = SessionTimeline(
        listOf(TimelineSegment(0, 9_000, 2, 2), TimelineSegment(9_000, 21_500, 3, 1)),
        listOf(TimelineCue(4_200, "Keep your \"knee\" behind your toes"), TimelineCue(15_000, "Slow down"))
    )

    private fun liveRecord() = ExerciseSessionRecord.create(
        ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 1_700_000_000_000, durationMs = 21_500, mode = SessionMode.LIVE,
        repsTotal = 5, repsGood = 3, formScore = 0.6, romDegrees = 80.0, painEvents = emptyList(), timeline = timeline, sessionId = "s1", tzOffsetMinutes = 0
    )

    @Test
    fun `the timeline survives the phone database round trip, quotes included`() {
        val entity = ExerciseSessionMapper.toEntity(liveRecord())
        assertTrue(entity.segmentsJson.startsWith("[{\"startMs\":0"))
        assertEquals(timeline, ExerciseSessionMapper.fromEntity(entity).timeline)
    }

    @Test
    fun `the timeline goes to the cloud as lists and comes back the same`() {
        val doc = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(liveRecord()))
        assertEquals(2, (doc["segments"] as List<*>).size)
        assertEquals(2, (doc["cues"] as List<*>).size)
        val back = ExerciseSessionMapper.fromFirestore("u1", "s1", doc)!!
        assertEquals(timeline, back.timeline)
    }

    @Test
    fun `a session without a timeline sends no timeline fields, as the rules expect`() {
        val plain = ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 1, durationMs = 1_000, mode = SessionMode.LIVE,
            repsTotal = 0, repsGood = 0, formScore = 0.0, romDegrees = null, painEvents = emptyList()
        )
        val doc = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(plain))
        assertFalse(doc.containsKey("segments"))
        assertFalse(doc.containsKey("cues"))
    }

    @Test
    fun `an older stored session reads back with an empty timeline and bad json is ignored`() {
        val old = ExerciseSessionEntity(
            sessionId = "s", ownerUid = "u", exerciseId = "e", exerciseVersion = 1, startedAt = 1, tzOffsetMinutes = 0,
            durationMs = 1, mode = "live", repsTotal = 1, repsGood = 1, formScore = 1.0
        )
        assertTrue(ExerciseSessionMapper.fromEntity(old).timeline.isEmpty)
        assertTrue(ExerciseSessionMapper.timelineFromJson("not json", "{").isEmpty)
        assertNull(ExerciseSessionMapper.fromFirestore("u", "s", mapOf("exerciseId" to "e", "startedAt" to 1L, "mode" to "live"))!!.timeline.segments.firstOrNull())
    }

    // ---- database version 9 ----

    @Test
    fun `the 8 to 9 step adds the two columns with an empty default and nothing else`() {
        val sql = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(any()) } answers { sql += firstArg<String>() }
        AppDb.MIGRATION_8_9.migrate(db)
        assertEquals(8, AppDb.MIGRATION_8_9.startVersion)
        assertEquals(9, AppDb.MIGRATION_8_9.endVersion)
        assertEquals(2, sql.size)
        assertTrue(sql.all { it.startsWith("ALTER TABLE `exercise_sessions` ADD COLUMN") && it.endsWith("TEXT NOT NULL DEFAULT '[]'") })
        assertTrue(sql.any { "`segmentsJson`" in it })
        assertTrue(sql.any { "`cuesJson`" in it })
    }

    @Test
    fun `the exported schema 9 has the new columns with the same default`() {
        val text = File("schemas/com.example.physiolens.core.database.AppDb/9.json").readText()
        assertTrue(text.contains("\"columnName\": \"segmentsJson\""))
        assertTrue(text.contains("\"columnName\": \"cuesJson\""))
        assertTrue(text.contains("\"defaultValue\": \"'[]'\""))
    }

    // ---- pain on the timeline ----

    private val painTimeline = SessionTimeline(
        listOf(TimelineSegment(0, 10_000, 2, 2), TimelineSegment(10_000, 40_000, 3, 1)) // reps 1-2, then 3-5
    )

    @Test
    fun `a pain entry is placed inside the segment its rep belongs to`() {
        val marks = TimelineBuilder.painMarks(painTimeline, listOf(PainEvent(2, 3), PainEvent(4, 6)))
        assertEquals(listOf(10_000L, 30_000L), marks.map { it.tMs }) // rep 2 ends segment 1; rep 4 is 2/3 into segment 2 (10 s + 20 s)
        assertEquals(listOf(3, 6), marks.map { it.level })
    }

    @Test
    fun `pain before the first rep is the start and pain past the last rep is the end, sorted by time`() {
        val marks = TimelineBuilder.painMarks(painTimeline, listOf(PainEvent(9, 5), PainEvent(0, 2)))
        assertEquals(listOf(0L, 40_000L), marks.map { it.tMs })
        assertEquals(listOf(0, 9), marks.map { it.atRep })
    }

    @Test
    fun `no timeline or no pain gives no marks`() {
        assertTrue(TimelineBuilder.painMarks(SessionTimeline.EMPTY, listOf(PainEvent(1, 4))).isEmpty())
        assertTrue(TimelineBuilder.painMarks(painTimeline, emptyList()).isEmpty())
    }
}
