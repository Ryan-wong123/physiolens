package com.example.physiolens.progress

import java.util.UUID

/**
 * One pain entry, as saved on the device and synced to `users/{uid}/painLogs/{painId}`
 * (data-model.md "Pain log"; firestore.rules `validPainLog`).
 */
data class PainLogRecord(
    val painId: String,
    val ownerUid: String,
    val level: Int,
    val note: String? = null,
    val sessionId: String? = null,
    val createdAt: Long,
    val synced: Boolean = false
) {
    companion object {
        const val MAX_LEVEL = 10
        const val MAX_NOTE_LENGTH = 500
        const val MAX_ID_LENGTH = 128

        /** Builds a record that always passes the server rules: level clamped, note and id capped. */
        fun create(
            ownerUid: String,
            level: Int,
            note: String?,
            sessionId: String?,
            createdAt: Long,
            painId: String = UUID.randomUUID().toString()
        ): PainLogRecord = PainLogRecord(
            painId = painId,
            ownerUid = ownerUid,
            level = level.coerceIn(0, MAX_LEVEL),
            note = note?.takeIf { it.isNotBlank() }?.take(MAX_NOTE_LENGTH),
            sessionId = sessionId?.takeIf { it.isNotBlank() }?.take(MAX_ID_LENGTH),
            createdAt = createdAt
        )
    }
}

/** Converts between the record, the Room row and the Firestore document. */
object PainLogMapper {

    fun toEntity(r: PainLogRecord): PainLogEntity = PainLogEntity(
        painId = r.painId,
        ownerUid = r.ownerUid,
        level = r.level,
        note = r.note,
        sessionId = r.sessionId,
        createdAt = r.createdAt,
        synced = r.synced
    )

    fun fromEntity(e: PainLogEntity): PainLogRecord = PainLogRecord(
        painId = e.painId,
        ownerUid = e.ownerUid,
        level = e.level,
        note = e.note,
        sessionId = e.sessionId,
        createdAt = e.createdAt,
        synced = e.synced
    )

    /** The Firestore document, matching the `painLogs` rule's field list exactly. */
    fun toFirestore(e: PainLogEntity): Map<String, Any> = buildMap {
        put("level", e.level.toLong())
        e.note?.takeIf { it.isNotBlank() }?.let { put("note", it) }
        e.sessionId?.takeIf { it.isNotBlank() }?.let { put("sessionId", it) }
        put("createdAt", e.createdAt)
    }
}
