package com.example.physiolens.core.routes

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.physiolens.videouploads.VideoUploadActivityScreen
import com.example.physiolens.videouploads.viewmodel.VideoUploadsViewModel

/** Renders the upload screen for adding a new dance video. */
@Composable
fun UploadRoute(
    onBack: () -> Unit,
    vm: VideoUploadsViewModel
) {
    VideoUploadActivityScreen(
        videoUploadVm = vm,
        onBack = onBack
    )
}
