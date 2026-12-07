package com.example.physiolens.safety

import com.example.physiolens.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Recovery context editing and deletion (spec FR-004; data-model.md `Recovery context`). */
@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryContextTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRepo(var saved: RecoveryContext? = null) : RecoveryContextRepository {
        var fail = false
        override suspend fun load(uid: String) = Result.success(saved)
        override suspend fun save(uid: String, context: RecoveryContext): Result<Unit> {
            if (fail) return Result.failure(IllegalStateException("offline"))
            saved = context
            return Result.success(Unit)
        }
        override suspend fun delete(uid: String): Result<Unit> {
            if (fail) return Result.failure(IllegalStateException("offline"))
            saved = null
            return Result.success(Unit)
        }
    }

    @Test
    fun conditionLabelLimitIs100() {
        assertTrue(RecoveryContext(conditionLabel = "x".repeat(100)).problems().isEmpty())
        assertTrue(RecoveryContext(conditionLabel = "x".repeat(101)).problems().isNotEmpty())
    }

    @Test
    fun bodyAreaNamesMatchTheRulesList() {
        assertEquals(
            listOf("KNEE", "HIP", "ANKLE_FOOT", "SHOULDER", "ELBOW_WRIST", "BACK", "NECK", "OTHER"),
            BodyArea.entries.map { it.name }
        )
    }

    @Test
    fun loadsASavedContext() = runTest {
        val repo = FakeRepo(RecoveryContext(listOf(BodyArea.KNEE), "Knee replacement", true))
        val vm = RecoveryContextViewModel(repo)
        vm.load("u1")
        advanceUntilIdle()
        val s = vm.uiState.value
        assertFalse(s.loading)
        assertTrue(s.hasSaved)
        assertEquals("Knee replacement", s.context.conditionLabel)
    }

    @Test
    fun startsEmptyWhenNothingIsSaved() = runTest {
        val vm = RecoveryContextViewModel(FakeRepo())
        vm.load("u1")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasSaved)
        assertEquals(RecoveryContext(), vm.uiState.value.context)
    }

    @Test
    fun editsAreSaved() = runTest {
        val repo = FakeRepo()
        val vm = RecoveryContextViewModel(repo)
        vm.load("u1")
        advanceUntilIdle()
        vm.toggleArea(BodyArea.HIP)
        vm.toggleArea(BodyArea.BACK)
        vm.toggleArea(BodyArea.HIP)
        vm.setLabel("Hip surgery")
        vm.setCleared(true)
        vm.save()
        advanceUntilIdle()
        assertEquals(RecoveryContext(listOf(BodyArea.BACK), "Hip surgery", true), repo.saved)
        assertTrue(vm.uiState.value.hasSaved)
    }

    @Test
    fun aTooLongLabelIsNotSaved() = runTest {
        val repo = FakeRepo()
        val vm = RecoveryContextViewModel(repo)
        vm.load("u1")
        advanceUntilIdle()
        vm.setLabel("x".repeat(101))
        assertTrue(vm.uiState.value.labelTooLong)
        vm.save()
        advanceUntilIdle()
        assertNull(repo.saved)
    }

    @Test
    fun deleteRemovesItAndClearsTheForm() = runTest {
        val repo = FakeRepo(RecoveryContext(listOf(BodyArea.KNEE), "x", true))
        val vm = RecoveryContextViewModel(repo)
        vm.load("u1")
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()
        assertNull(repo.saved)
        assertFalse(vm.uiState.value.hasSaved)
        assertEquals(RecoveryContext(), vm.uiState.value.context)
    }

    @Test
    fun aFailedSaveKeepsTheTypedValuesAndShowsAMessage() = runTest {
        val repo = FakeRepo().apply { fail = true }
        val vm = RecoveryContextViewModel(repo)
        vm.load("u1")
        advanceUntilIdle()
        vm.setLabel("Ankle sprain")
        vm.save()
        advanceUntilIdle()
        assertEquals("Ankle sprain", vm.uiState.value.context.conditionLabel)
        assertFalse(vm.uiState.value.saving)
        assertTrue(vm.uiState.value.message!!.contains("Could not save"))
    }
}
