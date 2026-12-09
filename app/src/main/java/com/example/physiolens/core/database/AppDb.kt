package com.example.physiolens.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.physiolens.progress.ExerciseSessionDao
import com.example.physiolens.progress.ExerciseSessionEntity
import com.example.physiolens.progress.PainLogDao
import com.example.physiolens.progress.PainLogEntity


/**
 * The local database (exercise sessions and pain logs waiting to sync). Every
 * schema change needs a version bump, a [Migration] added to DatabaseModule, and
 * the new exported schema in app/schemas committed; there is no destructive
 * fallback, so unsynced sessions are never wiped by an update.
 */
@Database(
    entities = [ExerciseSessionEntity::class, PainLogEntity::class],
    version = 9,
    exportSchema = true
)
abstract class AppDb : RoomDatabase() {
    /** Exercise sessions waiting to sync. */
    abstract fun exerciseSessionDao(): ExerciseSessionDao

    /** Pain entries waiting to sync. */
    abstract fun painLogDao(): PainLogDao

    companion object {
        /** v6 adds dance_sessions.ownerUid so unsynced sessions are retried for the right account. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE dance_sessions ADD COLUMN ownerUid TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v7 adds the exercise_sessions and pain_logs tables (new tables only; existing data is untouched). */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Statements match schemas/7.json exactly; dance_sessions is not touched.
                db.execSQL("CREATE TABLE IF NOT EXISTS `exercise_sessions` (`sessionId` TEXT NOT NULL, `ownerUid` TEXT NOT NULL, `exerciseId` TEXT NOT NULL, `exerciseVersion` INTEGER NOT NULL, `enrollmentId` TEXT, `startedAt` INTEGER NOT NULL, `tzOffsetMinutes` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `mode` TEXT NOT NULL, `repsTotal` INTEGER NOT NULL, `repsGood` INTEGER NOT NULL, `formScore` REAL NOT NULL, `romDegrees` REAL, `painEventsJson` TEXT NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`sessionId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exercise_sessions_ownerUid` ON `exercise_sessions` (`ownerUid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exercise_sessions_synced` ON `exercise_sessions` (`synced`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pain_logs` (`painId` TEXT NOT NULL, `ownerUid` TEXT NOT NULL, `level` INTEGER NOT NULL, `note` TEXT, `sessionId` TEXT, `createdAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`painId`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pain_logs_ownerUid` ON `pain_logs` (`ownerUid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pain_logs_synced` ON `pain_logs` (`synced`)")
            }
        }

        /** v9 adds the timeline columns to exercise_sessions (T197); existing sessions get an empty timeline. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `exercise_sessions` ADD COLUMN `segmentsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `exercise_sessions` ADD COLUMN `cuesJson` TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /**
         * v8 drops the old dance_sessions table (T153, research R15). Dance sessions that
         * never synced cannot be uploaded any more, so they are counted first and
         * [onDiscarded] gets the count for the one-time notice ([LegacyDanceNotice]);
         * nothing is reported when every session had synced. Other tables are untouched.
         */
        fun migration7To8(onDiscarded: (Int) -> Unit): Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val unsynced = db.query("SELECT COUNT(*) FROM dance_sessions WHERE synced = 0").use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
                db.execSQL("DROP TABLE IF EXISTS `dance_sessions`")
                if (unsynced > 0) onDiscarded(unsynced)
            }
        }
    }
}
