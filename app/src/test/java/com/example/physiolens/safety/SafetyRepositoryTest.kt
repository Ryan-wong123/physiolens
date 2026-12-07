package com.example.physiolens.safety

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The acknowledgement is stored in `users/{uid}/consents/safety` and remembered on the device (FR-002). */
class SafetyRepositoryTest {

    private class MemoryStore : SafetyLocalStore {
        val versions = mutableMapOf<String, Int>()
        val synced = mutableMapOf<String, Boolean>()
        override suspend fun version(uid: String) = versions[uid]
        override suspend fun synced(uid: String) = synced[uid] ?: false
        override suspend fun save(uid: String, version: Int, synced: Boolean) {
            versions[uid] = version
            this.synced[uid] = synced
        }
    }

    private class Fixture(remoteVersion: Int?, readFails: Boolean = false, writeFails: Boolean = false) {
        val written = slot<Map<String, Any>>()
        val store = MemoryStore()
        val docRef = mockk<DocumentReference>()
        val repo: FirebaseSafetyRepository

        init {
            val db = mockk<FirebaseFirestore>()
            val users = mockk<CollectionReference>()
            val userDoc = mockk<DocumentReference>()
            val consents = mockk<CollectionReference>()
            val snap = mockk<DocumentSnapshot>()
            every { db.collection("users") } returns users
            every { users.document("u1") } returns userDoc
            every { userDoc.collection("consents") } returns consents
            every { consents.document("safety") } returns docRef
            every { snap.exists() } returns (remoteVersion != null)
            every { snap.getLong("version") } returns remoteVersion?.toLong()
            every { docRef.get() } returns
                if (readFails) Tasks.forException(RuntimeException("offline")) else Tasks.forResult(snap)
            every { docRef.set(capture(written)) } returns
                if (writeFails) Tasks.forException(RuntimeException("offline")) else Tasks.forResult(null)
            repo = FirebaseSafetyRepository(db, store)
        }
    }

    @Test
    fun acknowledgingWritesTheVersionAndTime() = runTest {
        val f = Fixture(remoteVersion = null)
        f.repo.acknowledge("u1")
        assertEquals(setOf("version", "acknowledgedAt"), f.written.captured.keys)
        assertEquals(SAFETY_NOTICE_VERSION, f.written.captured["version"])
        assertTrue((f.written.captured["acknowledgedAt"] as Long) > 0L)
        assertEquals(SAFETY_NOTICE_VERSION, f.store.versions["u1"])
        assertTrue(f.store.synced["u1"]!!)
    }

    @Test
    fun offlineAcknowledgementStillCountsOnTheDeviceAndIsRetried() = runTest {
        val offline = Fixture(remoteVersion = null, readFails = true, writeFails = true)
        offline.repo.acknowledge("u1")
        assertEquals(SAFETY_NOTICE_VERSION, offline.repo.acknowledgedVersion("u1"))
        assertFalse(offline.store.synced["u1"]!!)

        // Back online: the same device copy is pushed to the server.
        val online = Fixture(remoteVersion = null)
        online.store.save("u1", SAFETY_NOTICE_VERSION, synced = false)
        assertEquals(SAFETY_NOTICE_VERSION, online.repo.acknowledgedVersion("u1"))
        verify(exactly = 1) { online.docRef.set(any<Map<String, Any>>()) }
        assertTrue(online.store.synced["u1"]!!)
    }

    @Test
    fun aServerAcknowledgementIsFoundOnANewDevice() = runTest {
        val f = Fixture(remoteVersion = SAFETY_NOTICE_VERSION)
        assertEquals(SAFETY_NOTICE_VERSION, f.repo.acknowledgedVersion("u1"))
        assertEquals(SAFETY_NOTICE_VERSION, f.store.versions["u1"])
    }

    @Test
    fun noAcknowledgementAnywhereMeansNull() = runTest {
        assertNull(Fixture(remoteVersion = null).repo.acknowledgedVersion("u1"))
    }

    @Test
    fun aSyncedDeviceCopyIsNotSentAgain() = runTest {
        val f = Fixture(remoteVersion = SAFETY_NOTICE_VERSION)
        f.store.save("u1", SAFETY_NOTICE_VERSION, synced = true)
        f.repo.acknowledgedVersion("u1")
        verify(exactly = 0) { f.docRef.set(any<Map<String, Any>>()) }
    }
}
