package com.example.physiolens.community

import com.example.physiolens.exercise.ExerciseSocialRepository
import com.example.physiolens.exercise.SocialStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the social interfaces to their Firestore implementations (T121, T123). */
@Module
@InstallIn(SingletonComponent::class)
abstract class SocialModule {
    @Binds abstract fun bindReportSink(impl: ReportRepository): ReportSink
    @Binds abstract fun bindSocialStore(impl: ExerciseSocialRepository): SocialStore
    @Binds abstract fun bindBoardStore(impl: com.example.physiolens.leaderboard.FirestoreBoardStore): com.example.physiolens.leaderboard.BoardStore
}
