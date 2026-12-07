package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.physiolens.dancelibrarylist.DanceLibraryListView
import com.example.physiolens.dancelibrarylist.DanceLibraryModel
import com.example.physiolens.dancelibrarylist.viewmodel.DanceLibraryListViewModel

/** Renders the home feed where users browse dance routines. */
@Composable
fun HomeRoute(
    uid: String,
    username: String,
    onPickDance: (DanceLibraryModel) -> Unit,
    onBack: () -> Unit,
    vm: DanceLibraryListViewModel,
    sharedDance: DanceLibraryModel? = null
) {
    DanceLibraryListView(
        onPickDance = onPickDance,
        onBack = onBack,
        vm = vm,
        uid = uid,
        username = username,
        pinnedDance = sharedDance
    )
}