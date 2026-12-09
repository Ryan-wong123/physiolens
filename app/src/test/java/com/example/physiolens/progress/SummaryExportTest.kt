package com.example.physiolens.progress

import com.example.physiolens.exercise.CloudDoc
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.PainEvent
import com.example.physiolens.exercise.SessionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T111: recovery summary (FR-060) and full data export (FR-061) contents. */
class SummaryExportTest {

    private val dayMs = 24L * 60 * 60 * 1000

    // 2026-03-12 12:00 UTC; the tests run with a zero offset so days are predictable.
    private val noon = 1_773_316_800_000L
    private val day0 = Trends.epochDay(noon, 0)

    private fun session(
        id: String,
        dayOffset: Long,
        reps: Int = 10,
        good: Int = 8,
        exercise: String = "ex1",
        mode: SessionMode = SessionMode.LIVE,
        pain: List<PainEvent> = emptyList(),
        owner: String = "u1"
    ) = ExerciseSessionRecord(
        sessionId = id, ownerUid = owner, exerciseId = exercise, exerciseVersion = 1,
        startedAt = noon + dayOffset * dayMs, tzOffsetMinutes = 0, durationMs = 60_000,
        mode = mode, repsTotal = reps, repsGood = good, formScore = 0.8, painEvents = pain
    )

    private fun pain(id: String, dayOffset: Long, level: Int, note: String? = null, owner: String = "u1") =
        PainLogRecord(painId = id, ownerUid = owner, level = level, note = note, createdAt = noon + dayOffset * dayMs)

    private val range = SummaryRange(day0, day0 + 6)
    private val names = mapOf("ex1" to "Heel slides", "ex2" to "Wall squats")

    private fun build(
        sessions: List<ExerciseSessionRecord> = emptyList(),
        logs: List<PainLogRecord> = emptyList(),
        includeNotes: Boolean = false,
        range: SummaryRange = this.range
    ) = RecoverySummary.build(sessions, logs, names, range, includeNotes, now = noon + 7 * dayMs, tzOffsetMinutes = 0)

    // ── Recovery summary ────────────────────────────────────────────────────

    @Test fun `summary counts sessions, active days and reps inside the range only`() {
        val text = build(
            sessions = listOf(
                session("a", 0), session("b", 0), session("c", 3, reps = 20, good = 10),
                session("old", -10), session("late", 9)
            )
        )
        assertTrue(text, text.contains("Sessions: 3 on 2 days"))
        assertTrue(text, text.contains("Reps: 40 in total, 26 with good form (65%)"))
    }

    @Test fun `summary names each exercise with its sessions and reps`() {
        val text = build(sessions = listOf(session("a", 0), session("b", 1, exercise = "ex2", reps = 5, good = 5)))
        assertTrue(text, text.contains("Heel slides: 1 session, 10 reps"))
        assertTrue(text, text.contains("Wall squats: 1 session, 5 reps"))
    }

    @Test fun `an exercise with no known name is listed neutrally`() {
        val text = build(sessions = listOf(session("a", 0, exercise = "gone")))
        assertTrue(text, text.contains("Another exercise: 1 session"))
        assertFalse(text.contains("gone"))
    }

    @Test fun `pain figures combine logs and in-session reports`() {
        val text = build(
            sessions = listOf(session("a", 1, pain = listOf(PainEvent(3, 6)))),
            logs = listOf(pain("p1", 0, 2), pain("p2", 2, 4))
        )
        assertTrue(text, text.contains("Pain reports: 3, average 4.0 out of 10, highest 6"))
    }

    @Test fun `pain log notes are left out unless the person includes them`() {
        val logs = listOf(pain("p1", 0, 3, note = "sore after stairs"))
        assertFalse(build(logs = logs).contains("sore after stairs"))
        assertTrue(build(logs = logs, includeNotes = true).contains("sore after stairs"))
    }

    @Test fun `manual and timer sessions count but do not affect the form percentage`() {
        val text = build(
            sessions = listOf(session("a", 0, reps = 10, good = 5), session("b", 1, reps = 50, good = 50, mode = SessionMode.TIMER))
        )
        assertTrue(text, text.contains("Sessions: 2 on 2 days"))
        assertTrue(text, text.contains("with good form (50%)"))
    }

    @Test fun `an empty range says so and still carries the disclaimer`() {
        val text = build()
        assertTrue(text, text.contains("No sessions or pain reports in this period."))
        assertTrue(text, text.contains("not a medical record"))
    }

    @Test fun `summary has the date range, a plain title and no diagnosis wording`() {
        val text = build(sessions = listOf(session("a", 0)))
        assertTrue(text, text.startsWith("Recovery summary"))
        assertTrue(text, text.contains("12 Mar 2026 to 18 Mar 2026"))
        assertFalse(text.contains("diagnos", ignoreCase = true) && !text.contains("not a"))
    }

    @Test fun `the summary does not contain ids or the account uid`() {
        val text = build(sessions = listOf(session("secret-session-id", 0, owner = "uid-secret")))
        assertFalse(text.contains("secret-session-id"))
        assertFalse(text.contains("uid-secret"))
    }

    @Test fun `range for a period ends today and starts on the first day of the period`() {
        val now = noon
        val week = RecoverySummary.rangeFor(TrendPeriod.WEEK, now, emptyList(), emptyList(), 0)
        assertEquals(Trends.epochDay(now, 0), week.toDay)
        assertEquals(week.toDay - 6, week.fromDay)
        val month = RecoverySummary.rangeFor(TrendPeriod.MONTH, now, emptyList(), emptyList(), 0)
        assertEquals(month.toDay - 29, month.fromDay)
    }

    @Test fun `range for all time starts at the earliest session or pain log`() {
        val all = RecoverySummary.rangeFor(
            TrendPeriod.ALL, noon, listOf(session("a", -20)), listOf(pain("p", -40, 3)), 0
        )
        assertEquals(day0 - 40, all.fromDay)
        assertEquals(day0, all.toDay)
        val none = RecoverySummary.rangeFor(TrendPeriod.ALL, noon, emptyList(), emptyList(), 0)
        assertEquals(none.toDay, none.fromDay)
    }

    // ── Data export ─────────────────────────────────────────────────────────

    private fun export(
        sessions: List<ExerciseSessionRecord> = listOf(session("s1", 0)),
        logs: List<PainLogRecord> = listOf(pain("p1", 0, 5, note = "left knee")),
        cloud: Map<String, List<CloudDoc>> = emptyMap(),
        profile: Map<String, Any?>? = null
    ) = DataExport.build("u1", noon, sessions, logs, cloud, profile)

    @Test fun `export holds the person's sessions, pain logs and notes`() {
        val json = export()
        assertTrue(json, json.contains("\"sessionId\":\"s1\""))
        assertTrue(json, json.contains("\"painId\":\"p1\""))
        assertTrue(json, json.contains("\"note\":\"left knee\""))
        assertTrue(json, json.contains("\"level\":5"))
    }

    @Test fun `export leaves out other people's records`() {
        val json = export(
            sessions = listOf(session("mine", 0), session("theirs", 0, owner = "u2")),
            logs = listOf(pain("pm", 0, 1), pain("pt", 0, 1, owner = "u2"))
        )
        assertTrue(json.contains("\"mine\""))
        assertFalse(json.contains("theirs"))
        assertFalse(json.contains("\"pt\""))
    }

    @Test fun `export includes profile and cloud collections`() {
        val json = export(
            cloud = mapOf("enrollments" to listOf(CloudDoc("e1", mapOf("programId" to "knee-basics", "startedAt" to 123L)))),
            profile = mapOf("username" to "sam")
        )
        assertTrue(json, json.contains("\"enrollments\""))
        assertTrue(json, json.contains("\"programId\":\"knee-basics\""))
        assertTrue(json, json.contains("\"username\":\"sam\""))
    }

    @Test fun `export escapes quotes, newlines and control characters`() {
        val json = export(logs = listOf(pain("p1", 0, 2, note = "said \"ouch\"\nthen rested\t\u0001")))
        assertTrue(json, json.contains("said \\\"ouch\\\"\\nthen rested\\t\\u0001"))
        assertFalse(json.contains("\n"))
    }

    @Test fun `export handles unknown value types without failing`() {
        val json = export(cloud = mapOf("consistency" to listOf(CloudDoc("current", mapOf("when" to java.util.Date(0), "nums" to listOf(1, 2.5), "gone" to null)))))
        assertTrue(json, json.contains("\"nums\":[1,2.5]"))
        assertTrue(json, json.contains("\"gone\":null"))
        assertTrue(json, json.contains("\"when\":"))
    }

    @Test fun `export states what it contains and when it was made`() {
        val json = export()
        assertTrue(json, json.contains("\"exportedAt\":$noon"))
        assertTrue(json, json.contains("\"uid\":\"u1\""))
        assertTrue(json, json.contains("\"format\":\"physiolens-export-1\""))
    }

    @Test fun `export of a person with no data is still a complete document`() {
        val json = export(sessions = emptyList(), logs = emptyList())
        assertTrue(json, json.contains("\"exerciseSessions\":[]"))
        assertTrue(json, json.contains("\"painLogs\":[]"))
        assertEquals(json.count { it == '{' }, json.count { it == '}' })
        assertEquals(json.count { it == '[' }, json.count { it == ']' })
    }

    @Test fun `file name is dated and has no personal data`() {
        val name = DataExport.fileName(noon, 0)
        assertEquals("physiolens-export-2026-03-12.json", name)
    }
}
