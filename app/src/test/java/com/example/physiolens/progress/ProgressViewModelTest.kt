package com.example.physiolens.progress

import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.ExerciseSessionRepository
import com.example.physiolens.exercise.PainEvent
import com.example.physiolens.exercise.RemoteSessionStore
import com.example.physiolens.exercise.SessionMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** T094 to T098: the Progress view model turns stored sessions and pain logs into what the screens show. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProgressViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day + 12 * 60 * 60 * 1000

    private class SessionDao : ExerciseSessionDao {
        val rows = MutableStateFlow<Map<String, ExerciseSessionEntity>>(emptyMap())
        override suspend fun insert(session: ExerciseSessionEntity) { rows.value = rows.value + (session.sessionId to session) }
        override fun forOwnerFlow(uid: String): Flow<List<ExerciseSessionEntity>> = rows.map { m -> m.values.filter { it.ownerUid == uid }.sortedByDescending { it.startedAt } }
        override suspend fun unsyncedFor(uid: String) = rows.value.values.filter { it.ownerUid == uid && !it.synced }
        override suspend fun markSynced(id: String) { rows.value[id]?.let { rows.value = rows.value + (id to it.copy(synced = true)) } }
        override suspend fun deleteForOwner(uid: String) { rows.value = rows.value.filterValues { it.ownerUid != uid } }
        override suspend fun deleteById(uid: String, id: String) { rows.value = rows.value.filterValues { !(it.ownerUid == uid && it.sessionId == id) } }
    }

    private class PainDao : PainLogDao {
        val rows = MutableStateFlow<Map<String, PainLogEntity>>(emptyMap())
        override suspend fun insert(entry: PainLogEntity) { rows.value = rows.value + (entry.painId to entry) }
        override fun forOwnerFlow(uid: String): Flow<List<PainLogEntity>> = rows.map { m -> m.values.filter { it.ownerUid == uid }.sortedByDescending { it.createdAt } }
        override suspend fun unsyncedFor(uid: String) = rows.value.values.filter { it.ownerUid == uid && !it.synced }
        override suspend fun markSynced(id: String) { rows.value[id]?.let { rows.value = rows.value + (id to it.copy(synced = true)) } }
        override suspend fun deleteForOwner(uid: String) { rows.value = rows.value.filterValues { it.ownerUid != uid } }
        override suspend fun deleteById(uid: String, id: String) { rows.value = rows.value.filterValues { !(it.ownerUid == uid && it.painId == id) } }
    }

    private class Cloud : RemoteSessionStore, RemotePainStore {
        var online = true
        val docs = mutableSetOf<String>()
        override suspend fun create(uid: String, sessionId: String, data: Map<String, Any>) { check(online); docs += "$uid/$sessionId" }
        override suspend fun existsOnServer(uid: String, sessionId: String): Boolean { check(online); return "$uid/$sessionId" in docs }
        override suspend fun delete(uid: String, sessionId: String) { check(online); docs -= "$uid/$sessionId" }
        override suspend fun fetchAll(uid: String, limit: Int): List<com.example.physiolens.exercise.CloudDoc> = emptyList()
    }

    private val sessionDao = SessionDao()
    private val painDao = PainDao()
    private val cloud = Cloud()

    @Before fun setUp() { kotlinx.coroutines.Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { kotlinx.coroutines.Dispatchers.resetMain() }

    private fun vm() = ProgressViewModel(
        ExerciseSessionRepository(sessionDao, cloud, dispatcher),
        PainLogRepository(painDao, cloud, dispatcher)
    ).also { it.clock = { now } }

    private fun session(id: String, daysAgo: Int, pain: List<Int> = emptyList()) = ExerciseSessionRecord.create(
        ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = (100 - daysAgo) * day + 9 * 3_600_000L,
        durationMs = 60_000, mode = SessionMode.LIVE, repsTotal = 10, repsGood = 8, formScore = 0.8, romDegrees = null,
        painEvents = pain.mapIndexed { i, l -> PainEvent(i + 1, l) }, sessionId = id, tzOffsetMinutes = 0
    )

    private suspend fun store(vararg s: ExerciseSessionRecord) = s.forEach {
        sessionDao.insert(com.example.physiolens.exercise.ExerciseSessionMapper.toEntity(it))
    }

    @Test
    fun `a new person sees the empty state, not a spinner forever`() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1"); advanceUntilIdle()
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.isEmpty)
    }

    @Test
    fun `sessions and pain logs become trends and the period changes what is counted`() = runTest(dispatcher) {
        store(session("a", 1), session("b", 20))
        painDao.insert(PainLogMapper.toEntity(PainLogRecord.create("u1", 4, null, now - day, painId = "p1")))
        val vm = vm()
        vm.bind("u1"); advanceUntilIdle()
        assertEquals(1, vm.state.value.adherence.activeDays)
        assertEquals(1, vm.state.value.pain.size)

        vm.setPeriod(TrendPeriod.MONTH)
        assertEquals(2, vm.state.value.adherence.activeDays)
        assertEquals(30, vm.state.value.adherence.periodDays)
    }

    @Test
    fun `the clinician suggestion shows when pain rises and goes when it settles`() = runTest(dispatcher) {
        store(session("a", 3, pain = listOf(2)), session("b", 2, pain = listOf(3)), session("c", 1, pain = listOf(4)))
        val vm = vm()
        vm.bind("u1"); advanceUntilIdle()
        assertTrue(vm.state.value.painRising)

        store(session("d", 0, pain = listOf(2)))
        advanceUntilIdle()
        assertFalse(vm.state.value.painRising) // latest run is 3, 4, 2
    }

    @Test
    fun `logging pain from the screen is saved, uploaded and shown`() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1"); advanceUntilIdle()
        vm.logPain(6, "  sore  "); advanceUntilIdle()
        val log = vm.state.value.logs.single()
        assertEquals(6, log.level)
        assertEquals("sore", log.note)
        assertEquals(now, log.createdAt)
        assertTrue(log.synced)
    }

    @Test
    fun `a failed delete explains itself and removes nothing`() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1"); advanceUntilIdle()
        vm.logPain(5, null); advanceUntilIdle()
        val id = vm.state.value.logs.single().painId
        cloud.online = false
        vm.deleteLog(id); advanceUntilIdle()
        assertEquals(1, vm.state.value.logs.size)
        assertTrue(vm.state.value.message!!.contains("Nothing was removed"))
        assertFalse(vm.state.value.busy)

        cloud.online = true
        vm.deleteLog(id); advanceUntilIdle()
        assertTrue(vm.state.value.logs.isEmpty())
        assertEquals("Deleted.", vm.state.value.message)
    }

    @Test
    fun `deleting a session updates the trends`() = runTest(dispatcher) {
        store(session("a", 1))
        val vm = vm()
        vm.bind("u1"); advanceUntilIdle()
        assertEquals(1, vm.state.value.adherence.activeDays)
        vm.deleteSession("a"); advanceUntilIdle()
        assertTrue(vm.state.value.isEmpty)
        assertEquals(0, vm.state.value.adherence.activeDays)
    }
}
