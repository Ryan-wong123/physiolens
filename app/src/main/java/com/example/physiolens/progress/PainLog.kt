package com.example.physiolens.progress

import java.util.UUID

/**
 * One pain entry (data-model.md "Pain log"): a 0 to 10 level, an optional note and, when it was
 * entered after a session, that session's id. [synced] is the local syncState.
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
        /** `Pain log.note` is at most 500 characters (data-model.md, firestore.rules). */
        const val MAX_NOTE = 500
        const val MAX_ID_LENGTH = 128

        /**
         * Builds a valid entry: the level is clamped to 0..10, a blank note becomes none and a long
         * note is cut to [MAX_NOTE], so what the rules accept is what the app sends.
         */
        fun create(
            ownerUid: String,
            level: Int,
            note: String?,
            createdAt: Long,
            sessionId: String? = null,
            painId: String = UUID.randomUUID().toString()
        ) = PainLogRecord(
            painId = painId,
            ownerUid = ownerUid,
            level = level.coerceIn(0, 10),
            note = note?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NOTE),
            sessionId = sessionId?.takeIf { it.isNotBlank() && it.length <= MAX_ID_LENGTH },
            createdAt = createdAt
        )
    }
}

object PainLogMapper {
    fun toEntity(r: PainLogRecord) = PainLogEntity(
        painId = r.painId, ownerUid = r.ownerUid, level = r.level, note = r.note,
        sessionId = r.sessionId, createdAt = r.createdAt, synced = r.synced
    )

    fun fromEntity(e: PainLogEntity) = PainLogRecord(
        painId = e.painId, ownerUid = e.ownerUid, level = e.level, note = e.note,
        sessionId = e.sessionId, createdAt = e.createdAt, synced = e.synced
    )

    /** The Firestore document: only the fields the rules allow; absent optionals are left out. */
    /** Reads a pain log back from a Firestore document (restore after a reinstall); null when unusable. */
    fun fromFirestore(uid: String, id: String, data: Map<String, Any?>): PainLogRecord? {
        if (id.isBlank() || id.length > PainLogRecord.MAX_ID_LENGTH) return null
        val level = (data["level"] as? Number)?.toInt() ?: return null
        val createdAt = (data["createdAt"] as? Number)?.toLong() ?: return null
        return PainLogRecord(
            painId = id, ownerUid = uid, level = level.coerceIn(0, 10),
            note = (data["note"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.take(PainLogRecord.MAX_NOTE),
            sessionId = (data["sessionId"] as? String)?.takeIf { it.isNotBlank() },
            createdAt = createdAt, synced = true
        )
    }

    fun toFirestore(e: PainLogEntity): Map<String, Any> = buildMap {
        put("level", e.level)
        put("createdAt", e.createdAt)
        e.note?.let { put("note", it) }
        e.sessionId?.let { put("sessionId", it) }
    }
}
