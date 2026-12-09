package com.example.physiolens.core.database

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.every
import io.mockk.mockk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the version 7 to 8 migration (tasks.md T153, research R15): it counts the
 * dance sessions that never synced, reports that count for the one-time notice, then
 * drops dance_sessions and nothing else. The statements are recorded through a fake
 * database; MigrationOnDeviceTest runs it on a real SQLite file.
 */
class Migration7To8Test {

    /** Every CREATE statement of an exported schema in file order, with the table-name placeholder filled in. */
    private fun statements(version: Int): List<String> {
        val text = File("schemas/com.example.physiolens.core.database.AppDb/$version.json").readText()
        val token = Regex("\"(tableName|createSql)\":\\s*\"([^\"]*)\"")
        val placeholder = "$" + "{TABLE_NAME}"
        var table = ""
        val out = mutableListOf<String>()
        for (m in token.findAll(text)) {
            val value = m.groupValues[2]
            if (m.groupValues[1] == "tableName") table = value
            else out += value.replace(placeholder, table)
        }
        return out
    }

    private class Run(val sql: List<String>, val queries: List<String>, val reported: List<Int>)

    private fun run(unsynced: Int): Run {
        val sql = mutableListOf<String>()
        val queries = mutableListOf<String>()
        val reported = mutableListOf<Int>()
        val cursor = mockk<Cursor>(relaxed = true)
        every { cursor.moveToFirst() } returns true
        every { cursor.getInt(0) } returns unsynced
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(any()) } answers { sql += firstArg<String>() }
        every { db.query(any<String>()) } answers { queries += firstArg<String>(); cursor }
        AppDb.migration7To8 { reported += it }.migrate(db)
        return Run(sql, queries, reported)
    }

    @Test
    fun migrationCoversVersions7To8() {
        val m = AppDb.migration7To8 { }
        assertEquals(7, m.startVersion)
        assertEquals(8, m.endVersion)
    }

    @Test
    fun migrationDropsOnlyTheDanceSessionTable() {
        val r = run(unsynced = 0)
        assertEquals(listOf("DROP TABLE IF EXISTS `dance_sessions`"), r.sql)
    }

    @Test
    fun unsyncedSessionsAreCountedBeforeTheTableIsDroppedAndReportedForTheNotice() {
        val r = run(unsynced = 3)
        assertEquals(listOf("SELECT COUNT(*) FROM dance_sessions WHERE synced = 0"), r.queries)
        assertEquals(listOf(3), r.reported)
    }

    @Test
    fun nothingIsReportedWhenEverySessionHadSynced() {
        assertEquals(emptyList<Int>(), run(unsynced = 0).reported)
    }

    @Test
    fun schema8IsSchema7WithoutTheDanceSessionTable() {
        val v7 = statements(7)
        val v8 = statements(8)
        assertTrue(v7.any { it.contains("dance_sessions") })
        assertFalse(v8.any { it.contains("dance_sessions") })
        assertEquals(v7.filterNot { it.contains("dance_sessions") }, v8)
    }
}
