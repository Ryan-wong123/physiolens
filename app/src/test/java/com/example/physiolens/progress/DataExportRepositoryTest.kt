package com.example.physiolens.progress

import com.example.physiolens.exercise.CloudDoc
import com.example.physiolens.exercise.ExerciseSessionMapper
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.exercise.RemoteSessionStore
import com.example.physiolens.exercise.SessionMode
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** T111/T114: the export collects the phone's data and the person's cloud documents into one file. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataExportRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val noon = 1_773_316_800_000L

    private class SessionDao : ExerciseSessionDao {
        val rows = MutableStateFlow<Map<String, ExerciseSessionEntity>>(emptyMap())
        override suspend fun insert(session: ExerciseSessionEntity) { rows.value = rows.value + (session.sessionId to session) }
        override fun forOwnerFlow(uid: String): Flow<List<ExerciseSessionEntity>> = rows.map { m -> m.values.filter { it.ownerUid == uid } }
        override suspend fun unsyncedFor(uid: String) = emptyList<ExerciseSessionEntity>()
        override suspend fun markSynced(id: String) = Unit
        override suspend fun deleteForOwner(uid: String) = Unit
        override suspend fun deleteById(uid: String, id: String) = Unit
    }

    private class PainDao : PainLogDao {
        val rows = MutableStateFlow<Map<String, PainLogEntity>>(emptyMap())
        override suspend fun insert(entry: PainLogEntity) { rows.value = rows.value + (entry.painId to entry) }
        override fun forOwnerFlow(uid: String): Flow<List<PainLogEntity>> = rows.map { m -> m.values.filter { it.ownerUid == uid } }
        override suspend fun unsyncedFor(uid: String) = emptyList<PainLogEntity>()
        override suspend fun markSynced(id: String) = Unit
        override suspend fun deleteForOwner(uid: String) = Unit
        override suspend fun deleteById(uid: String, id: String) = Unit
    }

    private class Remote : RemoteSessionStore, RemotePainStore {
        override suspend fun create(uid: String, sessionId: String, data: Map<String, Any>) = Unit
        override suspend fun existsOnServer(uid: String, sessionId: String) = false
        override suspend fun delete(uid: String, sessionId: String) = Unit
        override suspend fun fetchAll(uid: String, limit: Int): List<CloudDoc> = emptyList()
    }

    private class Cloud(val failing: Set<String> = emptySet()) : ExportCloudSource {
        override suspend fun profile(uid: String): Map<String, Any?>? {
            if ("profile" in failing) error("offline")
            return mapOf("username" to "sam")
        }

        override suspend fun collection(uid: String, collection: String): List<CloudDoc> {
            if (collection in failing) error("offline")
            return listOf(CloudDoc("d1", mapOf("from" to collection)))
        }
    }

    private val sessionDao = SessionDao()
    private val painDao = PainDao()

    private suspend fun repo(cloud: ExportCloudSource): DataExportRepository {
        sessionDao.insert(
            ExerciseSessionMapper.toEntity(
                ExerciseSessionRecord.create(
                    ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = noon, durationMs = 1000,
                    mode = SessionMode.TIMER, repsTotal = 5, repsGood = 5, formScore = 1.0, romDegrees = null,
                    painEvents = emptyList(), sessionId = "s1", tzOffsetMinutes = 0
                )
            )
        )
        painDao.insert(PainLogMapper.toEntity(PainLogRecord.create("u1", 3, "note", noon, painId = "p1")))
        val remote = Remote()
        return DataExportRepository(
            ExerciseSessionRepository(sessionDao, remote, dispatcher),
            PainLogRepository(painDao, remote, dispatcher),
            cloud, dispatcher
        )
    }

    @Test fun `writes one json file with the phone's data and the cloud documents`() = runTest(dispatcher) {
        val dir = File(tmp.root, "shared_results")
        val result = repo(Cloud()).export("u1", noon, dir)
        val text = result.file.readText()
        assertEquals("physiolens-export-2026-03-12.json", result.file.name)
        assertTrue(text, text.contains("\"sessionId\":\"s1\""))
        assertTrue(text, text.contains("\"painId\":\"p1\""))
        assertTrue(text, text.contains("\"username\":\"sam\""))
        assertTrue(text, text.contains("\"enrollments\""))
        assertTrue(result.missing.isEmpty())
    }

    @Test fun `an offline cloud part is reported as missing, not silently dropped`() = runTest(dispatcher) {
        val result = repo(Cloud(failing = setOf("enrollments", "profile"))).export("u1", noon, File(tmp.root, "x"))
        assertEquals(listOf("profile", "enrollments"), result.missing)
        val text = result.file.readText()
        assertTrue("phone data still exported", text.contains("\"sessionId\":\"s1\""))
        assertFalse(text.contains("\"enrollments\""))
        assertTrue(text.contains("\"consistency\""))
    }

    @Test fun `an older export is deleted so health data does not pile up`() = runTest(dispatcher) {
        val dir = File(tmp.root, "shared_results").also { it.mkdirs() }
        File(dir, "physiolens-export-2025-01-01.json").writeText("old")
        File(dir, "unrelated.txt").writeText("keep")
        repo(Cloud()).export("u1", noon, dir)
        assertFalse(File(dir, "physiolens-export-2025-01-01.json").exists())
        assertTrue(File(dir, "unrelated.txt").exists())
    }

    @Test fun `another person's data on the phone is not exported`() = runTest(dispatcher) {
        val repo = repo(Cloud())
        painDao.insert(PainLogMapper.toEntity(PainLogRecord.create("u2", 9, "theirs", noon, painId = "other")))
        val text = repo.export("u1", noon, File(tmp.root, "y")).file.readText()
        assertFalse(text.contains("theirs"))
        assertFalse(text.contains("other"))
    }
}
