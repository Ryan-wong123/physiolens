package com.example.physiolens.exercise

import com.example.physiolens.progress.ExerciseSessionDao
import com.example.physiolens.progress.ExerciseSessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T047: local-first saving and duplicate-free sync of exercise sessions (FR-027, SC-007). */
class ExerciseSessionRepositoryTest {

    private class FakeDao : ExerciseSessionDao {
        val rows = MutableStateFlow<Map<String, ExerciseSessionEntity>>(emptyMap())
        override suspend fun insert(session: ExerciseSessionEntity) {
            rows.value = rows.value + (session.sessionId to session)
        }
        override fun forOwnerFlow(uid: String): Flow<List<ExerciseSessionEntity>> =
            rows.map { m -> m.values.filter { it.ownerUid == uid }.sortedByDescending { it.startedAt } }
        override suspend fun unsyncedFor(uid: String): List<ExerciseSessionEntity> =
            rows.value.values.filter { it.ownerUid == uid && !it.synced }.sortedBy { it.startedAt }
        override suspend fun markSynced(id: String) {
            rows.value[id]?.let { rows.value = rows.value + (id to it.copy(synced = true)) }
        }
        override suspend fun deleteForOwner(uid: String) {
            rows.value = rows.value.filterValues { it.ownerUid != uid }
        }
        override suspend fun deleteById(uid: String, id: String) {
            rows.value = rows.value.filterValues { !(it.ownerUid == uid && it.sessionId == id) }
        }
    }

    /** Behaves like Firestore with the create-only rule: a second write to the same id is refused. */
    private class FakeRemote : RemoteSessionStore {
        val docs = mutableMapOf<String, Map<String, Any>>()
        var online = true
        var failAfterWrite = false
        var writes = 0
        override suspend fun create(uid: String, sessionId: String, data: Map<String, Any>) {
            check(online) { "offline" }
            val key = "$uid/$sessionId"
            if (docs.containsKey(key)) throw IllegalStateException("PERMISSION_DENIED: update not allowed")
            docs[key] = data
            writes++
            // The write reached the server but the reply was lost (app killed, timeout).
            if (failAfterWrite) throw IllegalStateException("timeout")
        }
        override suspend fun existsOnServer(uid: String, sessionId: String): Boolean {
            check(online) { "offline" }
            return docs.containsKey("$uid/$sessionId")
        }
        override suspend fun delete(uid: String, sessionId: String) {
            check(online) { "offline" }
            docs.remove("$uid/$sessionId")
        }
        override suspend fun fetchAll(uid: String, limit: Int): List<CloudDoc> {
            check(online) { "offline" }
            return docs.filterKeys { it.startsWith("$uid/") }.map { (k, v) -> CloudDoc(k.substringAfter("/"), v) }
        }
    }

    private fun record(id: String, uid: String = "u1", startedAt: Long = 1_000L, exerciseId: String = "ex-1") = ExerciseSessionRecord.create(
        ownerUid = uid, exerciseId = exerciseId, exerciseVersion = 2, startedAt = startedAt, durationMs = 90_000,
        mode = SessionMode.LIVE, repsTotal = 10, repsGood = 8, formScore = 0.8, romDegrees = 74.5,
        painEvents = listOf(PainEvent(atRep = 6, level = 3)), sessionId = id, tzOffsetMinutes = 480
    )

    @Test
    fun `offline session is kept on the phone and synced once after reconnecting`() = runTest {
        val dao = FakeDao()
        val remote = FakeRemote().apply { online = false }
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)

        repo.saveLocally(record("s1"))
        assertEquals(0, repo.syncPending("u1"))
        assertFalse(repo.isSynced("u1", "s1"))
        assertEquals(1, repo.sessions("u1").first().size)

        remote.online = true
        assertEquals(1, repo.syncPending("u1"))
        assertTrue(repo.isSynced("u1", "s1"))
        assertEquals(1, remote.docs.size)
        // Syncing again changes nothing.
        assertEquals(0, repo.syncPending("u1"))
        assertEquals(1, remote.writes)
    }

    @Test
    fun `a lost reply does not leave the session stuck or duplicated`() = runTest {
        val dao = FakeDao()
        val remote = FakeRemote().apply { failAfterWrite = true }
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("s1"))
        // The write landed but the app saw an error: the server check finds the document.
        assertEquals(1, repo.syncPending("u1"))
        assertTrue(repo.isSynced("u1", "s1"))
        assertEquals(1, remote.docs.size)
    }

    @Test
    fun `an earlier upload that was never marked synced is confirmed, not rewritten`() = runTest {
        val dao = FakeDao()
        val remote = FakeRemote()
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        val r = record("s1")
        remote.docs["u1/s1"] = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(r))
        repo.saveLocally(r)
        assertEquals(1, repo.syncPending("u1"))
        assertEquals(0, remote.writes)
    }

    @Test
    fun `many offline sessions all arrive, each once`() = runTest {
        val dao = FakeDao()
        val remote = FakeRemote().apply { online = false }
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        (1..12).forEach { repo.saveLocally(record("s$it", startedAt = it * 1000L)); repo.syncPending("u1") }
        remote.online = true
        repo.syncPending("u1")
        repo.syncPending("u1")
        assertEquals(12, remote.docs.size)
        assertEquals(12, remote.writes)
        assertTrue(dao.unsyncedFor("u1").isEmpty())
    }

    @Test
    fun `only the owner's sessions are synced`() = runTest {
        val dao = FakeDao()
        val remote = FakeRemote()
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("a", uid = "u1"))
        repo.saveLocally(record("b", uid = "u2"))
        repo.syncPending("u1")
        assertEquals(setOf("u1/a"), remote.docs.keys)
    }

    @Test
    fun `firestore document matches the rule's field list and types`() {
        val doc = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(record("s1")))
        val allowed = setOf("exerciseId", "exerciseVersion", "enrollmentId", "startedAt", "tzOffsetMinutes",
            "durationMs", "mode", "repsTotal", "repsGood", "formScore", "romDegrees", "painEvents")
        assertTrue(allowed.containsAll(doc.keys))
        assertTrue(doc.keys.containsAll(allowed - setOf("enrollmentId", "romDegrees")))
        assertFalse("null enrollmentId must be left out", doc.containsKey("enrollmentId"))
        assertEquals("live", doc["mode"])
        assertEquals(2L, doc["exerciseVersion"])
        assertEquals(10L, doc["repsTotal"])
        assertEquals(480L, doc["tzOffsetMinutes"])
        assertEquals(listOf(mapOf("atRep" to 6L, "level" to 3L)), doc["painEvents"])
        // Numbers only: no image, landmark or free text field can reach the server (FR-025).
        doc.values.forEach { v -> assertFalse(v is ByteArray) }
    }

    @Test
    fun `room round trip keeps every field`() {
        val r = record("s1").copy(enrollmentId = "en-1")
        assertEquals(r, ExerciseSessionMapper.fromEntity(ExerciseSessionMapper.toEntity(r)))
        assertEquals(emptyList<PainEvent>(), ExerciseSessionMapper.painEventsFromJson("not json"))
    }

    @Test
    fun `records are clamped to what the rules accept`() {
        val r = ExerciseSessionRecord.create(
            ownerUid = "u", exerciseId = "x".repeat(300), exerciseVersion = 0, startedAt = 1, durationMs = -5,
            mode = SessionMode.TIMER, repsTotal = 900, repsGood = 1_000, formScore = 1.7, romDegrees = Double.NaN,
            painEvents = (1..30).map { PainEvent(it, 12) }, enrollmentId = " "
        )
        assertEquals(128, r.exerciseId.length)
        assertEquals(1, r.exerciseVersion)
        assertEquals(0L, r.durationMs)
        assertEquals(500, r.repsTotal)
        assertEquals(500, r.repsGood)
        assertEquals(1.0, r.formScore, 0.0)
        assertEquals(null, r.romDegrees)
        assertEquals(20, r.painEvents.size)
        assertTrue(r.painEvents.all { it.level == 10 })
        assertEquals(null, r.enrollmentId)
        assertTrue(r.sessionId.isNotBlank())
    }

    @Test
    fun `deleting a session removes the cloud copy and the phone copy`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote()
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("s1")); repo.syncPending("u1")
        assertTrue(repo.delete("u1", "s1"))
        assertTrue(remote.docs.isEmpty())
        assertTrue(repo.sessions("u1").first().isEmpty())
    }

    @Test
    fun `a synced session is kept when the cloud copy cannot be removed`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote()
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("s1")); repo.syncPending("u1")
        remote.online = false
        assertFalse(repo.delete("u1", "s1"))
        assertEquals(1, repo.sessions("u1").first().size)
    }

    @Test
    fun `a session that never uploaded can be deleted offline`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote().apply { online = false }
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("s1"))
        assertTrue(repo.delete("u1", "s1"))
        assertTrue(repo.sessions("u1").first().isEmpty())
    }

    @Test
    fun `a reinstalled phone gets its sessions back from the cloud, already synced`() = runTest {
        val remote = FakeRemote()
        val first = ExerciseSessionRepository(FakeDao(), remote, Dispatchers.Unconfined)
        first.saveLocally(record("a", startedAt = 5_000)); first.saveLocally(record("b", startedAt = 6_000))
        first.syncPending("u1")

        val fresh = ExerciseSessionRepository(FakeDao(), remote, Dispatchers.Unconfined)
        assertEquals(2, fresh.restoreFromCloud("u1"))
        val back = fresh.sessions("u1").first()
        assertEquals(listOf("b", "a"), back.map { it.sessionId })
        assertTrue(back.all { it.synced })
        assertEquals(74.5, back.first().romDegrees!!, 0.0)
        assertEquals(listOf(PainEvent(6, 3)), back.first().painEvents)
        assertEquals(0, fresh.syncPending("u1")) // nothing to upload: restored rows are synced
        assertEquals(2, remote.docs.size)
    }

    @Test
    fun `restore never overwrites or duplicates what the phone already has, and offline it does nothing`() = runTest {
        val remote = FakeRemote(); val dao = FakeDao()
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("a")); repo.syncPending("u1")
        assertEquals(0, repo.restoreFromCloud("u1"))
        assertEquals(1, repo.sessions("u1").first().size)
        remote.online = false
        assertEquals(0, ExerciseSessionRepository(FakeDao(), remote, Dispatchers.Unconfined).restoreFromCloud("u1"))
    }

    @Test
    fun `a demo exercise session stays on the phone and is never sent, while a real one syncs (T161)`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote()
        val repo = ExerciseSessionRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(record("demo", exerciseId = "demo-mini-squat"))
        repo.saveLocally(record("real", startedAt = 2_000L))

        assertEquals(1, repo.syncPending("u1"))
        assertEquals(1, remote.writes)
        assertEquals(setOf("u1/real"), remote.docs.keys)
        assertFalse(repo.isSynced("u1", "demo"))
        assertTrue(repo.isSynced("u1", "real"))
        // Later syncs still leave it alone, and it stays in the history.
        assertEquals(0, repo.syncPending("u1"))
        assertEquals(1, remote.writes)
        assertEquals(2, repo.sessions("u1").first().size)
    }

    @Test
    fun `the summary says a demo session stays on the phone (T161)`() {
        val demo = SummaryRows.from(SavedSession(record("d", exerciseId = "demo-arm-raise"), synced = false, endedByPain = false))
        assertEquals("Demo exercise: saved on this phone only, not uploaded.", demo.savedNote)
        val real = SummaryRows.from(SavedSession(record("r"), synced = false, endedByPain = false))
        assertEquals("Saved on this phone. It will sync when you are online.", real.savedNote)
        assertTrue(SeedExerciseIndex.isDemoId("demo-squat-hold"))
        assertFalse(SeedExerciseIndex.isDemoId("ex-1"))
    }

    @Test
    fun `a malformed cloud document is skipped and another person's sessions are not restored`() = runTest {
        val remote = FakeRemote()
        remote.docs["u1/bad"] = mapOf("exerciseId" to "", "startedAt" to 1L, "mode" to "live")
        remote.docs["u1/worse"] = mapOf("exerciseId" to "e", "startedAt" to 1L, "mode" to "flying")
        remote.docs["u2/theirs"] = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(record("theirs", uid = "u2")))
        remote.docs["u1/ok"] = ExerciseSessionMapper.toFirestore(ExerciseSessionMapper.toEntity(record("ok")))
        val repo = ExerciseSessionRepository(FakeDao(), remote, Dispatchers.Unconfined)
        assertEquals(1, repo.restoreFromCloud("u1"))
        assertEquals(listOf("ok"), repo.sessions("u1").first().map { it.sessionId })
    }
}
