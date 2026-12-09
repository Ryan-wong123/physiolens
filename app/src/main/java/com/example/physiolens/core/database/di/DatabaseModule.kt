package com.example.physiolens.core.database.di

import android.content.Context
import androidx.room.Room
import com.example.physiolens.core.database.AppDb
import com.example.physiolens.core.database.LegacyDanceNotice
import com.example.physiolens.progress.ExerciseSessionDao
import com.example.physiolens.progress.PainLogDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /** The one-time notice about discarded unsynced dance sessions (T153); kept on this phone only. */
    @Provides
    @Singleton
    fun provideLegacyDanceNotice(@ApplicationContext context: Context): LegacyDanceNotice =
        LegacyDanceNotice(context.getSharedPreferences(LegacyDanceNotice.PREFS_NAME, Context.MODE_PRIVATE))

    /** Provides app db. */
    @Provides
    @Singleton
    fun provideAppDb(
        @ApplicationContext context: Context,
        legacyDanceNotice: LegacyDanceNotice
    ): AppDb {
        return Room.databaseBuilder(
            context,
            AppDb::class.java,
            "app.db"
        )
            .addMigrations(
                AppDb.MIGRATION_5_6,
                AppDb.MIGRATION_6_7,
                AppDb.migration7To8(legacyDanceNotice::recordDiscarded),
                AppDb.MIGRATION_8_9
            )
            // Only pre-release development versions (1–4) and downgrades are
            // wiped; any other missing migration fails loudly instead of
            // deleting users' unsynced sessions.
            .fallbackToDestructiveMigrationFrom(true, 1, 2, 3, 4)
            .fallbackToDestructiveMigrationOnDowngrade(true)
            .build()
    }

    /** Provides exercise session dao. */
    @Provides
    fun provideExerciseSessionDao(db: AppDb): ExerciseSessionDao = db.exerciseSessionDao()

    /** Provides pain log dao. */
    @Provides
    fun providePainLogDao(db: AppDb): PainLogDao = db.painLogDao()
}
