package com.example.physiolens.firebase.viewmodel

import com.example.physiolens.danceactivity.repository.PointsSnapshot
import com.example.physiolens.danceactivity.repository.WeeklyStreak
import com.example.physiolens.dancelibrarylist.DanceLibraryModel

data class ProfileUiState(
    val streak: WeeklyStreak = WeeklyStreak(),
    val points: PointsSnapshot = PointsSnapshot(),
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val likedDances: List<DanceLibraryModel> = emptyList(),
    val isLoadingLikes: Boolean = false
)