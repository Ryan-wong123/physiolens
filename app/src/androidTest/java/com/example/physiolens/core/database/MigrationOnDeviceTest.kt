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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs MIGRATION_6_7 on a real SQLite file: builds a version 6 database from the exported
 * schema, adds a dance session, opens it with Room at version 7 (Room validates the result
 * against the v7 schema) and checks the old row survives and the new tables work.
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

    private fun createVersion6(db: SupportSQLiteDatabase) {
        val s = schema(6)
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

    /** A dance_sessions row with every NOT NULL column filled from its declared type. */
    private fun insertDanceSession(db: SupportSQLiteDatabase) {
        data class Col(val name: String, val type: String, val notNull: Boolean)
        val cols = db.query("PRAGMA table_info(dance_sessions)").use { c ->
            generateSequence { if (c.moveToNext()) Col(c.getString(1), c.getString(2), c.getInt(3) == 1) else null }.toList()
        }
        val names = cols.joinToString(",") { "`${it.name}`" }
        val values = cols.joinToString(",") {
            when {
                it.name == "ownerUid" -> "'u1'"
                !it.notNull -> "NULL"
                it.type.uppercase().let { t -> t.startsWith("INT") || t.startsWith("REAL") } -> "0"
                else -> "'x'"
            }
        }
        db.execSQL("INSERT INTO dance_sessions ($names) VALUES ($values)")
    }

    @Test
    fun version6DatabaseUpgradesToVersion7KeepingDanceSessions() = runBlocking {
        context.deleteDatabase(name)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) = createVersion6(db)
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }
            ).build()
        )
        val old = helper.writableDatabase
        assertEquals(6, old.version)
        insertDanceSession(old)
        old.close()

        val db = Room.databaseBuilder(context, AppDb::class.java, name)
            .addMigrations(AppDb.MIGRATION_5_6, AppDb.MIGRATION_6_7)
            .build()
        try {
            val sqlite = db.openHelper.writableDatabase
            assertEquals(7, sqlite.version)
            val kept = sqlite.query("SELECT COUNT(*) FROM dance_sessions").use { it.moveToFirst(); it.getInt(0) }
            assertEquals(1, kept)

            db.exerciseSessionDao().insert(
                ExerciseSessionEntity(
                    sessionId = "s1", ownerUid = "u1", exerciseId = "e1", exerciseVersion = 1,
                    startedAt = 1000L, tzOffsetMinutes = 0, durationMs = 5000L, mode = "live",
                    repsTotal = 10, repsGood = 8, formScore = 0.8
                )
            )
            db.painLogDao().insert(PainLogEntity(painId = "p1", ownerUid = "u1", level = 3, sessionId = "s1", createdAt = 2000L))
            val tables = sqlite.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList()
            }
            assertTrue(tables.containsAll(listOf("exercise_sessions", "pain_logs", "dance_sessions")))
            assertEquals(1, db.exerciseSessionDao().unsyncedFor("u1").size)
            assertEquals(1, db.painLogDao().unsyncedFor("u1").size)
        } finally {
            db.close()
        }
    }
}
