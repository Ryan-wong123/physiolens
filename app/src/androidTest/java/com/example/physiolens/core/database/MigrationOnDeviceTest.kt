package com.example.physiolens.core.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.physiolens.progress.ExerciseSessionEntity
import com.example.physiolens.progress.PainLogEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the explicit migrations on a real SQLite file: builds an old database from its
 * exported schema, adds dance sessions, opens it with Room at version 8 (Room validates
 * the result against the v8 schema) and checks that dance_sessions is gone, the
 * unsynced dance sessions were counted for the one-time notice (T153, research R15)
 * and the exercise and pain tables work.
 */
@RunWith(AndroidJUnit4::class)
class MigrationOnDeviceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"
    private val placeholder = "$" + "{TABLE_NAME}"

    @After
    fun cleanUp() {
        context.deleteDatabase(name)
    }

    private fun schema(version: Int): JSONObject {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val text = assets.open("com.example.physiolens.core.database.AppDb/$version.json")
            .bufferedReader().use { it.readText() }
        return JSONObject(text).getJSONObject("database")
    }

    private fun createFromSchema(db: SupportSQLiteDatabase, version: Int) {
        val s = schema(version)
        val entities = s.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            db.execSQL(e.getString("createSql").replace(placeholder, table))
            val idx = e.optJSONArray("indices")
            if (idx != null) for (j in 0 until idx.length()) {
                db.execSQL(idx.getJSONObject(j).getString("createSql").replace(placeholder, table))
            }
        }
        val setup = s.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
    }

    /** Writes an old database at [version] with the given dance sessions, closed again. */
    private fun writeOldDatabase(version: Int, unsynced: Int, synced: Int) {
        context.deleteDatabase(name)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) = createFromSchema(db, version)
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }
            ).build()
        )
        val old = helper.writableDatabase
        assertEquals(version, old.version)
        var n = 0
        repeat(unsynced) { insertDanceSession(old, "unsynced${n++}", synced = false) }
        repeat(synced) { insertDanceSession(old, "synced${n++}", synced = true) }
        old.close()
    }

    /** A dance_sessions row with every NOT NULL column filled from its declared type. */
    private fun insertDanceSession(db: SupportSQLiteDatabase, id: String, synced: Boolean) {
        data class Col(val name: String, val type: String, val notNull: Boolean)
        val cols = db.query("PRAGMA table_info(dance_sessions)").use { c ->
            generateSequence { if (c.moveToNext()) Col(c.getString(1), c.getString(2), c.getInt(3) == 1) else null }.toList()
        }
        val names = cols.joinToString(",") { "`${it.name}`" }
        val values = cols.joinToString(",") {
            when {
                it.name == "sessionId" -> "'$id'"
                it.name == "ownerUid" -> "'u1'"
                it.name == "synced" -> if (synced) "1" else "0"
                !it.notNull -> "NULL"
                it.type.uppercase().let { t -> t.startsWith("INT") || t.startsWith("REAL") } -> "0"
                else -> "'x'"
            }
        }
        db.execSQL("INSERT INTO dance_sessions ($names) VALUES ($values)")
    }

    /** Opens the file with Room at the current version, as the app does, and checks the result. */
    private fun openAndCheck(expectedReported: List<Int>) = runBlocking {
        val reported = mutableListOf<Int>()
        val db = Room.databaseBuilder(context, AppDb::class.java, name)
            .addMigrations(AppDb.MIGRATION_5_6, AppDb.MIGRATION_6_7, AppDb.migration7To8 { reported += it }, AppDb.MIGRATION_8_9)
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            assertEquals(9, sqlite.version)
            val tables = sqlite.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList()
            }
            assertFalse("dance_sessions should be dropped", "dance_sessions" in tables)
            assertTrue(tables.containsAll(listOf("exercise_sessions", "pain_logs")))
            assertEquals(expectedReported, reported)

            db.exerciseSessionDao().insert(
                ExerciseSessionEntity(
                    sessionId = "s1", ownerUid = "u1", exerciseId = "e1", exerciseVersion = 1,
                    startedAt = 1000L, tzOffsetMinutes = 0, durationMs = 5000L, mode = "live",
                    repsTotal = 10, repsGood = 8, formScore = 0.8
                )
            )
            db.painLogDao().insert(PainLogEntity(painId = "p1", ownerUid = "u1", level = 3, sessionId = "s1", createdAt = 2000L))
            assertEquals(1, db.exerciseSessionDao().unsyncedFor("u1").size)
            assertEquals(1, db.painLogDao().unsyncedFor("u1").size)
            // T197: the new columns exist and a session without a timeline reads back empty.
            val stored = db.exerciseSessionDao().unsyncedFor("u1").single()
            assertEquals("[]", stored.segmentsJson)
            assertEquals("[]", stored.cuesJson)
        } finally {
            db.close()
        }
    }

    @Test
    fun version6DatabaseUpgradesToVersion8_droppingDanceSessions_andReportingTheUnsyncedOne() {
        writeOldDatabase(version = 6, unsynced = 1, synced = 0)
        openAndCheck(expectedReported = listOf(1))
    }

    @Test
    fun version7DatabaseUpgradesToVersion8_countingOnlyUnsyncedDanceSessions() {
        writeOldDatabase(version = 7, unsynced = 2, synced = 3)
        openAndCheck(expectedReported = listOf(2))
    }

    @Test
    fun version7DatabaseWithEverySessionSynced_reportsNothing() {
        writeOldDatabase(version = 7, unsynced = 0, synced = 2)
        openAndCheck(expectedReported = emptyList())
    }
}
