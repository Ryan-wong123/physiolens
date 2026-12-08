package com.example.physiolens.program

import com.example.physiolens.therapist.ProgramMapper
import java.time.LocalDate

/** Where an enrollment is in its life (data-model.md `Enrollment.status`). */
enum class EnrollmentStatus(val wire: String) {
    ACTIVE("active"), PAUSED("paused"), COMPLETED("completed"), ENDED("ended");

    /** Active or paused: the person still has this program. */
    val isOpen: Boolean get() = this == ACTIVE || this == PAUSED

    companion object {
        fun fromWire(value: String?): EnrollmentStatus? = entries.firstOrNull { it.wire == value }
    }
}

/** Who put the person on the program (data-model.md `Enrollment.source`). */
enum class EnrollmentSource(val wire: String) {
    SELF("self"), THERAPIST("therapist");

    companion object {
        fun fromWire(value: String?): EnrollmentSource? = entries.firstOrNull { it.wire == value }
    }
}

/**
 * A person's run through a program (data-model.md `Enrollment`, Firestore `users/{uid}/enrollments/{id}`).
 * The schedule is a snapshot taken at the start, so a later edit by the author never changes a plan
 * under the person's feet (research R5, FR-095). [startDate] is a local calendar date.
 */
data class Enrollment(
    val id: String,
    val programId: String,
    val programVersion: Int,
    val programTitle: String,
    val source: EnrollmentSource,
    /** The therapist who assigned it, for [EnrollmentSource.THERAPIST]. */
    val assignedBy: String?,
    val therapistNote: String?,
    val durationWeeks: Int,
    val weeks: List<ProgramWeek>,
    /** Exercise titles at the time of enrolling, so today's plan reads offline. */
    val exerciseTitles: Map<String, String>,
    val startDate: LocalDate,
    val status: EnrollmentStatus,
    val createdAt: Long,
    val updatedAt: Long,
    /** The assigning therapist's username, for display ("Assigned by @name"). */
    val assignedByUsername: String? = null
) {
    val isTherapistAssigned: Boolean get() = source == EnrollmentSource.THERAPIST

    fun titleOf(exerciseId: String): String = exerciseTitles[exerciseId]?.takeIf { it.isNotBlank() } ?: "Exercise"
}

/** Converts an enrollment to and from its Firestore document. */
object EnrollmentMapper {

    /**
     * The document a person writes when starting a program themselves. Only the fields the rules
     * allow for `source == "self"`; therapist assignments are written by Cloud Functions.
     */
    fun toMap(e: Enrollment): Map<String, Any?> = buildMap {
        put("programId", e.programId)
        put("programVersion", e.programVersion.toLong())
        put("programTitle", e.programTitle)
        put("source", e.source.wire)
        put("durationWeeks", e.durationWeeks.toLong())
        put("weeks", ProgramMapper.weeksToMaps(e.weeks))
        put("exerciseTitles", e.exerciseTitles)
        put("startDate", e.startDate.toString())
        put("status", e.status.wire)
        put("createdAt", e.createdAt)
        put("updatedAt", e.updatedAt)
    }

    /** Null when the document is not a usable enrollment (unknown status or source, bad date, no program). */
    fun fromMap(id: String, m: Map<String, Any?>): Enrollment? {
        val programId = (m["programId"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val status = EnrollmentStatus.fromWire(m["status"] as? String) ?: return null
        val source = EnrollmentSource.fromWire(m["source"] as? String) ?: return null
        val start = (m["startDate"] as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val weeks = ProgramMapper.weeksFromMaps(m["weeks"])
        return Enrollment(
            id = id,
            programId = programId,
            programVersion = (m["programVersion"] as? Number)?.toInt() ?: 1,
            programTitle = m["programTitle"] as? String ?: "",
            source = source,
            assignedBy = m["assignedBy"] as? String,
            therapistNote = m["therapistNote"] as? String,
            durationWeeks = (m["durationWeeks"] as? Number)?.toInt() ?: weeks.size,
            weeks = weeks,
            exerciseTitles = (m["exerciseTitles"] as? Map<*, *>).orEmpty()
                .mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }.toMap(),
            startDate = start,
            status = status,
            createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L,
            updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L,
            assignedByUsername = m["assignedByUsername"] as? String
        )
    }
}
