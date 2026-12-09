package com.example.physiolens.progress

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One performed exercise session waiting to sync (data-model.md, "Exercise session").
 * [synced] is the local syncState: false until the cloud copy is confirmed.
 * [painEventsJson] holds the `painEvents` list as JSON `[{"atRep":n,"level":n}]`.
 */
@Entity(tableName = "exercise_sessions", indices = [Index("ownerUid"), Index("synced")])
data class ExerciseSessionEntity(
    @PrimaryKey val sessionId: String,
    val ownerUid: String,
    val exerciseId: String,
    val exerciseVersion: Int,
    val enrollmentId: String? = null,
    val startedAt: Long,
    val tzOffsetMinutes: Int,
    val durationMs: Long,
    /** live, timer or manual. */
    val mode: String,
    val repsTotal: Int,
    val repsGood: Int,
    /** 0.0 to 1.0. */
    val formScore: Double,
    val romDegrees: Double? = null,
    val painEventsJson: String = "[]",
    val synced: Boolean = false,
    /** The timeline segments as JSON `[{"startMs":n,"endMs":n,"reps":n,"good":n}]` (database version 9). */
    @ColumnInfo(defaultValue = "'[]'") val segmentsJson: String = "[]",
    /** The cues shown during the session as JSON `[{"tMs":n,"text":"..."}]`. */
    @ColumnInfo(defaultValue = "'[]'") val cuesJson: String = "[]"
)

/** A pain entry waiting to sync (data-model.md, "Pain log"). Level is 0 to 10, note up to 500 characters. */
@Entity(tableName = "pain_logs", indices = [Index("ownerUid"), Index("synced")])
data class PainLogEntity(
    @PrimaryKey val painId: String,
    val ownerUid: String,
    val level: Int,
    val note: String? = null,
    val sessionId: String? = null,
    val createdAt: Long,
    val synced: Boolean = false
)
