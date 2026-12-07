package com.example.physiolens.core.routes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Construction
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.physiolens.core.AnimatedEmptyState

/**
 * Temporary screen for a tab whose real content is built in a later phase, so
 * navigation never points at a missing screen. It says plainly that nothing is
 * here yet and offers no controls.
 */
@Composable
fun PlaceholderRoute(title: String, message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp)
            .testTag("placeholder_$title"),
        contentAlignment = Alignment.Center
    ) {
        AnimatedEmptyState(
            icon = Icons.Outlined.Construction,
            title = title,
            message = message
        )
    }
}
