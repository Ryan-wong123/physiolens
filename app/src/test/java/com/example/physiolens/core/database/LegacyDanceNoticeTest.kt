package com.example.physiolens.core.database

import android.content.SharedPreferences
import com.example.physiolens.core.routes.LegacyDanceNoticeCopy
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-time notice store for discarded unsynced dance sessions (T153, research R15). */
class LegacyDanceNoticeTest {

    /** A SharedPreferences backed by a map, enough for the notice. */
    private class Prefs {
        val values = mutableMapOf<String, Int>()
        val committed = mutableListOf<Int>()
        val prefs: SharedPreferences = mockk {
            every { getInt(any(), any()) } answers { values[firstArg()] ?: secondArg() }
            every { edit() } answers {
                val editor = mockk<SharedPreferences.Editor>()
                var put: Pair<String, Int>? = null
                var remove: String? = null
                every { editor.putInt(any(), any()) } answers { put = firstArg<String>() to secondArg(); editor }
                every { editor.remove(any()) } answers { remove = firstArg(); editor }
                every { editor.commit() } answers {
                    put?.let { values[it.first] = it.second; committed += it.second }
                    remove?.let { values.remove(it) }
                    true
                }
                every { editor.apply() } answers {
                    put?.let { values[it.first] = it.second }
                    remove?.let { values.remove(it) }
                }
                editor
            }
        }
    }

    @Test
    fun nothingToShow_whenNoSessionsWereDiscarded() {
        val p = Prefs()
        val notice = LegacyDanceNotice(p.prefs)
        notice.recordDiscarded(0)
        assertEquals(0, notice.discarded.value)
        verify(exactly = 0) { p.prefs.edit() }
    }

    @Test
    fun discardedCount_isSavedSynchronously_andShown() {
        val p = Prefs()
        val notice = LegacyDanceNotice(p.prefs)
        notice.recordDiscarded(3)
        assertEquals(3, notice.discarded.value)
        // commit(), not apply(): on disk before the migration's transaction drops the table.
        assertEquals(listOf(3), p.committed)
    }

    @Test
    fun theNoticeSurvivesARestart_untilItIsShown() {
        val p = Prefs()
        LegacyDanceNotice(p.prefs).recordDiscarded(2)

        val afterRestart = LegacyDanceNotice(p.prefs)
        assertEquals(2, afterRestart.discarded.value)

        afterRestart.markShown()
        assertEquals(0, afterRestart.discarded.value)
        assertEquals(0, LegacyDanceNotice(p.prefs).discarded.value)
    }

    @Test
    fun wording_saysHowManyWereRemovedAndWhatIsKept() {
        val one = LegacyDanceNoticeCopy.body(1)
        assertTrue(one, one.contains("1 dance practice session saved on this phone hadn't been uploaded yet, so it was removed"))
        val many = LegacyDanceNoticeCopy.body(4)
        assertTrue(many, many.contains("4 dance practice sessions saved on this phone hadn't been uploaded yet, so they were removed"))
        assertTrue(many.contains("Your account, groups and exercise progress are not affected."))
    }
}
