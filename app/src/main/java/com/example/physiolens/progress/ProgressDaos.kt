package com.example.physiolens.progress

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseSessionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: ExerciseSessionEntity)

    @Query("SELECT * FROM exercise_sessions WHERE ownerUid = :uid ORDER BY startedAt DESC")
    fun forOwnerFlow(uid: String): Flow<List<ExerciseSessionEntity>>

    @Query("SELECT * FROM exercise_sessions WHERE ownerUid = :uid AND synced = 0 ORDER BY startedAt ASC")
    suspend fun unsyncedFor(uid: String): List<ExerciseSessionEntity>

    @Query("UPDATE exercise_sessions SET synced = 1 WHERE sessionId = :id")
    suspend fun markSynced(id: String)

    @Query("DELETE FROM exercise_sessions WHERE ownerUid = :uid")
    suspend fun deleteForOwner(uid: String)

    @Query("DELETE FROM exercise_sessions WHERE ownerUid = :uid AND sessionId = :id")
    suspend fun deleteById(uid: String, id: String)
}

@Dao
interface PainLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: PainLogEntity)

    @Query("SELECT * FROM pain_logs WHERE ownerUid = :uid ORDER BY createdAt DESC")
    fun forOwnerFlow(uid: String): Flow<List<PainLogEntity>>

    @Query("SELECT * FROM pain_logs WHERE ownerUid = :uid AND synced = 0 ORDER BY createdAt ASC")
    suspend fun unsyncedFor(uid: String): List<PainLogEntity>

    @Query("UPDATE pain_logs SET synced = 1 WHERE painId = :id")
    suspend fun markSynced(id: String)

    @Query("DELETE FROM pain_logs WHERE ownerUid = :uid")
    suspend fun deleteForOwner(uid: String)

    @Query("DELETE FROM pain_logs WHERE ownerUid = :uid AND painId = :id")
    suspend fun deleteById(uid: String, id: String)
}
