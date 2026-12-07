package com.example.physiolens.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.every
import io.mockk.mockk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks MIGRATION_6_7 (data-model.md: Exercise session and Pain log tables) against the
 * exported schema files. The statements are recorded through a fake database, so this
 * proves the SQL equals what Room expects for v7 and never touches dance_sessions; running
 * it on a real SQLite file needs a device (not covered here).
 */
class MigrationTest {

    /** Every CREATE statement of an exported schema in file order, with the table-name placeholder filled in. */
    private fun statements(version: Int): List<String> {
        val text = File("schemas/com.example.physiolens.core.database.AppDb/$version.json").readText()
        // Room writes tableName before the createSql of the entity and of its indices.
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

    /** What version 7 adds over version 6. */
    private fun addedIn7(): List<String> = statements(7) - statements(6).toSet()

    private fun run(): List<String> {
        val recorded = mutableListOf<String>()
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        every { db.execSQL(any()) } answers { recorded += firstArg<String>() }
        AppDb.MIGRATION_6_7.migrate(db)
        return recorded
    }

    @Test
    fun migrationCoversVersions6To7() {
        assertEquals(6, AppDb.MIGRATION_6_7.startVersion)
        assertEquals(7, AppDb.MIGRATION_6_7.endVersion)
    }

    @Test
    fun migrationCreatesExactlyTheNewTablesAndIndexesOfSchema7() {
        assertEquals(addedIn7(), run())
    }

    @Test
    fun migrationOnlyAddsAndNeverDropsOrAltersExistingData() {
        val sql = run().joinToString("\n").uppercase()
        assertFalse(sql.contains("DROP"))
        assertFalse(sql.contains("DELETE"))
        assertFalse(sql.contains("ALTER"))
        assertFalse(sql.contains("DANCE_SESSIONS"))
    }

    @Test
    fun everyVersion6StatementSurvivesUnchangedInVersion7() {
        assertTrue(statements(7).containsAll(statements(6)))
        assertTrue(statements(6).any { it.contains("dance_sessions") })
    }

    @Test
    fun newTablesCarryTheOwnerAndSyncColumnsTheRulesNeed() {
        val sql = run().joinToString("\n")
        assertTrue(sql.contains("`ownerUid` TEXT NOT NULL"))
        assertTrue(sql.contains("`synced` INTEGER NOT NULL"))
    }
}
