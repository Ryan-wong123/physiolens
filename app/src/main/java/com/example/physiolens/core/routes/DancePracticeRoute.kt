package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.physiolens.danceactivity.DanceARPracticeScreen
import com.example.physiolens.danceactivity.viewmodel.AchievementViewModel
import com.example.physiolens.dancelibrarylist.DanceLibraryModel
import com.example.physiolens.dancelibrarylist.viewmodel.DanceLibraryListViewModel
import com.example.physiolens.weeklychallenge.viewmodel.WeeklyChallengeViewModel

/** Renders the dance practice screen for the selected routine. */
@Composable
fun DancePracticeRoute(
    item: DanceLibraryModel,
    uid: String,
    onBack: () -> Unit,
    onNavigateToProfile: () -> Unit,
    danceLibraryVm: DanceLibraryListViewModel,
    achievementVm: AchievementViewModel = hiltViewModel(),
    weeklyChallengeVm: WeeklyChallengeViewModel = hiltViewModel()
) {
    DanceARPracticeScreen(
        item = item,
        onBack = onBack,
        onNavigateToProfile = onNavigateToProfile,
        vm = danceLibraryVm,
        uid = uid,
        achievementVm = achievementVm,
        weeklyChallengeVm = weeklyChallengeVm
    )
}
