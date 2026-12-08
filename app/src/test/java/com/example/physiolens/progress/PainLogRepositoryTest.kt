package com.example.physiolens.progress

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

/** T094: pain logs are kept on the phone first, synced once, and deleted from both places (FR-040, FR-042). */
class PainLogRepositoryTest {

    private class FakeDao : PainLogDao {
        val rows = MutableStateFlow<Map<String, PainLogEntity>>(emptyMap())
        override suspend fun insert(entry: PainLogEntity) { rows.value = rows.value + (entry.painId to entry) }
        override fun forOwnerFlow(uid: String): Flow<List<PainLogEntity>> =
            rows.map { m -> m.values.filter { it.ownerUid == uid }.sortedByDescending { it.createdAt } }
        override suspend fun unsyncedFor(uid: String) = rows.value.values.filter { it.ownerUid == uid && !it.synced }.sortedBy { it.createdAt }
        override suspend fun markSynced(id: String) { rows.value[id]?.let { rows.value = rows.value + (id to it.copy(synced = true)) } }
        override suspend fun deleteForOwner(uid: String) { rows.value = rows.value.filterValues { it.ownerUid != uid } }
        override suspend fun deleteById(uid: String, id: String) { rows.value = rows.value.filterValues { !(it.ownerUid == uid && it.painId == id) } }
    }

    /** Behaves like Firestore with create-once and owner-delete rules. */
    private class FakeRemote : RemotePainStore {
        val docs = mutableMapOf<String, Map<String, Any>>()
        var online = true
        var failAfterWrite = false
        override suspend fun create(uid: String, painId: String, data: Map<String, Any>) {
            check(online) { "offline" }
            val key = "$uid/$painId"
            if (docs.containsKey(key)) throw IllegalStateException("PERMISSION_DENIED: update not allowed")
            docs[key] = data
            if (failAfterWrite) throw IllegalStateException("timeout")
        }
        override suspend fun delete(uid: String, painId: String) {
            check(online) { "offline" }
            docs.remove("$uid/$painId")
        }
        override suspend fun existsOnServer(uid: String, painId: String): Boolean {
            check(online) { "offline" }
            return docs.containsKey("$uid/$painId")
        }
        override suspend fun fetchAll(uid: String, limit: Int): List<com.example.physiolens.exercise.CloudDoc> {
            check(online) { "offline" }
            return docs.filterKeys { it.startsWith("$uid/") }.map { (k, v) -> com.example.physiolens.exercise.CloudDoc(k.substringAfter("/"), v) }
        }
    }

    private fun entry(id: String, level: Int = 4, at: Long = 1_000L) =
        PainLogRecord.create(ownerUid = "u1", level = level, note = "knee", createdAt = at, painId = id)

    @Test
    fun `an entry made offline is kept and uploaded once after reconnecting`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote().apply { online = false }
        val repo = PainLogRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(entry("p1"))
        assertEquals(0, repo.syncPending("u1"))
        assertEquals(1, repo.logs("u1").first().size)
        assertFalse(repo.logs("u1").first().single().synced)

        remote.online = true
        assertEquals(1, repo.syncPending("u1"))
        assertEquals(0, repo.syncPending("u1"))
        assertTrue(repo.logs("u1").first().single().synced)
        assertEquals(setOf("level", "note", "createdAt"), remote.docs["u1/p1"]!!.keys)
    }

    @Test
    fun `a lost reply does not make a copy and the retry marks the row synced`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote().apply { failAfterWrite = true }
        val repo = PainLogRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(entry("p1"))
        assertEquals(1, repo.syncPending("u1")) // create threw after writing; the server check confirms it
        assertEquals(1, remote.docs.size)
    }

    @Test
    fun `deleting removes the cloud copy and the phone copy`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote()
        val repo = PainLogRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(entry("p1")); repo.syncPending("u1")
        assertTrue(repo.delete("u1", "p1"))
        assertTrue(remote.docs.isEmpty())
        assertTrue(repo.logs("u1").first().isEmpty())
    }

    @Test
    fun `an entry that never uploaded can be deleted offline`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote().apply { online = false }
        val repo = PainLogRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(entry("p1"))
        assertTrue(repo.delete("u1", "p1"))
        assertTrue(repo.logs("u1").first().isEmpty())
    }

    @Test
    fun `an uploaded entry is kept when the cloud copy cannot be removed`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote()
        val repo = PainLogRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(entry("p1")); repo.syncPending("u1")
        remote.online = false
        assertFalse(repo.delete("u1", "p1"))
        assertEquals(1, repo.logs("u1").first().size) // nothing is half deleted
        assertEquals(1, remote.docs.size)
    }

    @Test
    fun `one person's entries and deletes never touch another's`() = runTest {
        val dao = FakeDao(); val remote = FakeRemote()
        val repo = PainLogRepository(dao, remote, Dispatchers.Unconfined)
        repo.saveLocally(entry("p1"))
        repo.saveLocally(PainLogRecord.create("u2", 5, null, 2_000L, painId = "p1x"))
        repo.delete("u2", "p1")
        assertEquals(1, repo.logs("u1").first().size)
        assertEquals(1, repo.logs("u2").first().size)
    }

    @Test
    fun `a reinstalled phone gets its pain logs back, synced, with notes and session links`() = runTest {
        val remote = FakeRemote()
        val first = PainLogRepository(FakeDao(), remote, Dispatchers.Unconfined)
        first.saveLocally(PainLogRecord.create("u1", 7, "stairs", 2_000L, sessionId = "s1", painId = "p1"))
        first.saveLocally(entry("p2", at = 3_000L))
        first.syncPending("u1")

        val fresh = PainLogRepository(FakeDao(), remote, Dispatchers.Unconfined)
        assertEquals(2, fresh.restoreFromCloud("u1"))
        val back = fresh.logs("u1").first()
        assertEquals(listOf("p2", "p1"), back.map { it.painId })
        assertTrue(back.all { it.synced })
        assertEquals("s1", back.last().sessionId)
        assertEquals("stairs", back.last().note)
        assertEquals(0, fresh.restoreFromCloud("u1")) // second run adds nothing
    }

    @Test
    fun `restore skips unusable documents and does nothing offline`() = runTest {
        val remote = FakeRemote()
        remote.docs["u1/nolevel"] = mapOf("createdAt" to 1L)
        remote.docs["u1/high"] = mapOf("level" to 40L, "createdAt" to 1L)
        val repo = PainLogRepository(FakeDao(), remote, Dispatchers.Unconfined)
        assertEquals(1, repo.restoreFromCloud("u1"))
        assertEquals(10, repo.logs("u1").first().single().level)
        remote.online = false
        assertEquals(0, PainLogRepository(FakeDao(), remote, Dispatchers.Unconfined).restoreFromCloud("u1"))
    }
}
