package com.example.physiolens.progress

import com.example.physiolens.exercise.CloudDoc
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.PainEvent
import java.util.Locale

/**
 * The person's own data in one JSON file (FR-061, research R14). It is built on the device from
 * what the app already holds (Room) and what the person can read of their own Firestore documents,
 * then handed to the system share sheet by the person. Nothing is uploaded for the export.
 *
 * The JSON is written by hand: `org.json` is only a stub in JVM tests, and the shape is small.
 */
object DataExport {

    const val FORMAT = "physiolens-export-1"

    /**
     * Subcollections of `users/{uid}` included besides sessions and pain logs (those two come from
     * the device). Each holds only the person's own documents.
     */
    val CLOUD_COLLECTIONS = listOf("enrollments", "consistency")

    /** "physiolens-export-2026-03-12.json": dated, with no name or account detail. */
    fun fileName(now: Long, tzOffsetMinutes: Int = Trends.deviceOffsetMinutes(now)): String {
        val day = Trends.epochDay(now, tzOffsetMinutes)
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = day * 24L * 60 * 60 * 1000
        }
        return String.format(
            Locale.ROOT, "physiolens-export-%04d-%02d-%02d.json",
            cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    /**
     * Builds the document. Records that belong to another uid are skipped as a safeguard, so a mix-up
     * in what was loaded can never put someone else's data in the file.
     */
    fun build(
        uid: String,
        now: Long,
        sessions: List<ExerciseSessionRecord>,
        painLogs: List<PainLogRecord>,
        cloud: Map<String, List<CloudDoc>>,
        profile: Map<String, Any?>?
    ): String {
        val doc = linkedMapOf<String, Any?>(
            "format" to FORMAT,
            "exportedAt" to now,
            "uid" to uid,
            "profile" to profile,
            "exerciseSessions" to sessions.filter { it.ownerUid == uid }.sortedBy { it.startedAt }.map(::sessionMap),
            "painLogs" to painLogs.filter { it.ownerUid == uid }.sortedBy { it.createdAt }.map(::painMap)
        )
        for ((name, docs) in cloud.toSortedMap()) {
            doc[name] = docs.sortedBy { it.id }.map { linkedMapOf<String, Any?>("id" to it.id, "data" to it.data) }
        }
        return Json.write(doc)
    }

    private fun sessionMap(s: ExerciseSessionRecord) = linkedMapOf<String, Any?>(
        "sessionId" to s.sessionId,
        "exerciseId" to s.exerciseId,
        "exerciseVersion" to s.exerciseVersion,
        "enrollmentId" to s.enrollmentId,
        "startedAt" to s.startedAt,
        "tzOffsetMinutes" to s.tzOffsetMinutes,
        "durationMs" to s.durationMs,
        "mode" to s.mode.wire,
        "repsTotal" to s.repsTotal,
        "repsGood" to s.repsGood,
        "formScore" to s.formScore,
        "romDegrees" to s.romDegrees,
        "painEvents" to s.painEvents.map { e: PainEvent -> linkedMapOf<String, Any?>("atRep" to e.atRep, "level" to e.level) }
    )

    private fun painMap(p: PainLogRecord) = linkedMapOf<String, Any?>(
        "painId" to p.painId,
        "level" to p.level,
        "note" to p.note,
        "sessionId" to p.sessionId,
        "createdAt" to p.createdAt
    )
}

/** A small JSON writer for maps, lists, strings, numbers, booleans and null. Anything else is written as its text. */
internal object Json {

    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> quote(out, value)
            is Boolean -> out.append(value)
            is Int, is Long, is Short, is Byte -> out.append(value.toString())
            is Float -> number(out, value.toDouble())
            is Double -> number(out, value)
            is Number -> number(out, value.toDouble())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    quote(out, k.toString())
                    out.append(':')
                    append(out, v)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (v in value) {
                    if (!first) out.append(',')
                    first = false
                    append(out, v)
                }
                out.append(']')
            }
            else -> quote(out, value.toString())
        }
    }

    /** JSON has no NaN or infinity: they become null. Whole numbers keep no ".0" so "1" stays "1". */
    private fun number(out: StringBuilder, d: Double) {
        when {
            d.isNaN() || d.isInfinite() -> out.append("null")
            d == Math.rint(d) && Math.abs(d) < 1e15 -> out.append(d.toLong())
            else -> out.append(d.toString())
        }
    }

    private fun quote(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append(String.format(Locale.ROOT, "\\u%04x", c.code)) else out.append(c)
            }
        }
        out.append('"')
    }
}
