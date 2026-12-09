package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.physiolens.analytics.viewmodel.AnalyticsDashboardViewModel
import com.example.physiolens.core.viewmodel.AppViewModel
import com.example.physiolens.core.viewmodel.Screen
import com.example.physiolens.dancelibrarylist.viewmodel.DanceLibraryListViewModel
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.UserProfileScreen
import com.example.physiolens.firebase.viewmodel.ProfileViewModel
import com.example.physiolens.notification.SettingsScreen
import com.example.physiolens.videouploads.viewmodel.VideoUploadsViewModel
import com.example.physiolens.weeklychallenge.WeeklyChallengesScreen
import com.example.physiolens.weeklychallenge.viewmodel.WeeklyChallengeViewModel

/** Renders the profile area and switches between profile, settings, and weekly-challenges content. */
@Composable
fun ProfileSectionRoute(
    screen: Screen,
    profile: UserProfile,
    appViewModel: AppViewModel,
    videoUploadsVm: VideoUploadsViewModel,
    danceLibraryVm: DanceLibraryListViewModel,
    profileVm: ProfileViewModel = hiltViewModel(),
    analyticsVm: AnalyticsDashboardViewModel = hiltViewModel(),
    weeklyChallengeVm: WeeklyChallengeViewModel = hiltViewModel()
) {
    when (screen) {
        Screen.PROFILE -> {
            UserProfileScreen(
                profile = profile,
                onLogout = appViewModel::logout,
                onOpenSettings = appViewModel::openSettings,
                onOpenWeeklyChallenges = appViewModel::openWeeklyChallenges,
                analyticsVm = analyticsVm,
                videoUploadsVm = videoUploadsVm,
                profileVm = profileVm,
                danceLibraryVm = danceLibraryVm,
                weeklyChallengeVm = weeklyChallengeVm,
                onOpenMyTherapist = appViewModel::openMyTherapist,
                onOpenBoard = appViewModel::openLeaderboard
            )
        }

        Screen.SETTINGS -> {
            SettingsScreen(
                appViewModel = appViewModel,
                profile = profile,
                onBack = appViewModel::openProfile,
                onLogout = appViewModel::logout
            )
        }

        Screen.WEEKLY_CHALLENGES -> {
            WeeklyChallengesScreen(
                uid = profile.uid,
                vm = weeklyChallengeVm,
                onBack = appViewModel::openProfile
            )
        }

        else -> Unit
    }
}