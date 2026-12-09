package com.example.physiolens.firebase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.physiolens.progress.ConsistencyCardHost

/**
 * The signed-in person's profile: name, photo and email, their own consistency
 * (FR-051, FR-052), and the way to the optional consistency board (FR-114) and,
 * for patients, to "My therapist" (US9). Settings and sign-out are in the header.
 *
 * [consistency] draws the consistency card; tests replace it because the real
 * card gets its view model from Hilt.
 */
@Composable
fun UserProfileScreen(
    profile: UserProfile,
    onLogout: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMyTherapist: (() -> Unit)? = null,
    onOpenBoard: (() -> Unit)? = null,
    consistency: @Composable (Modifier) -> Unit = { modifier -> ConsistencyCardHost(uid = profile.uid, modifier = modifier) }
) {
    val secondaryTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val name = profile.displayName?.ifBlank { "User" } ?: "User"
    val email = profile.email ?: "-"

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
                TextButton(onClick = onLogout) {
                    Text("Logout", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ProfileAvatar(photoUrl = profile.photoUrl)
                profile.username?.takeIf { it.isNotBlank() }?.let {
                    Text("@$it", style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    text = email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // The person's own consistency: streak and this week's plan, no ranking (FR-051, FR-052).
        item { consistency(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }

        // The optional consistency board (FR-114): off until the person joins.
        if (onOpenBoard != null) {
            item {
                OutlinedButton(
                    onClick = onOpenBoard,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .heightIn(min = 56.dp).testTag("openConsistencyBoard")
                ) { Text("Consistency board") }
            }
        }

        // Patients link with a physiotherapist here (US9).
        if (onOpenMyTherapist != null && profile.role == UserRole.PATIENT) {
            item {
                OutlinedButton(
                    onClick = onOpenMyTherapist,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .heightIn(min = 56.dp).testTag("openMyTherapist")
                ) { Text("My therapist") }
            }
        }
    }
}

/** The profile photo, or a person icon when there is none. */
@Composable
private fun ProfileAvatar(photoUrl: String?) {
    Box(
        modifier = Modifier
            .size(96.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .testTag("profileAvatar"),
        contentAlignment = Alignment.Center
    ) {
        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = "Profile photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape)
            )
        } else {
            Icon(
                Icons.Outlined.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
            )
        }
    }
}
