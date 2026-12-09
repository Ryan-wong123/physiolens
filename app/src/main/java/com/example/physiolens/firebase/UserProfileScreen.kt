package com.example.physiolens.firebase

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.firebase.viewmodel.ProfileUiState
import com.example.physiolens.progress.ALL_BADGES
import com.example.physiolens.progress.AchievementLevel
import com.example.physiolens.progress.levelForPoints
import com.example.physiolens.progress.nextLevelForPoints
import com.example.physiolens.ui.theme.PhysioLensTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The sections under the stats. They are the old profile's tabs with exercise wording: a
 * physiotherapist's exercises (was Uploads), private ones, liked exercises, activity and patients
 * (was Learners); a patient has liked exercises, activity and the link to a therapist.
 */
private enum class ProfileTab(val title: String, val icon: ImageVector) {
    PUBLIC("Exercises", Icons.Outlined.GridView),
    LIKED("Liked", Icons.Outlined.FavoriteBorder),
    ACTIVITY("Activity", Icons.Outlined.Insights),
    THERAPIST("Therapist", Icons.Outlined.Person);

    companion object {
        fun forRole(role: UserRole): List<ProfileTab> =
            if (role == UserRole.THERAPIST) listOf(PUBLIC)
            else listOf(LIKED, ACTIVITY, THERAPIST)
    }
}

/**
 * The signed-in person's profile: name, photo and email, a few numbers about their own activity,
 * the week's streak and their points and level (FR-051, FR-052) and, for patients, a Therapist tab to link
 * with a physiotherapist (US9). The consistency board is in Community, not here. Settings and sign-out
 * are in the header.
 *
 * A patient sees their sessions and streak; a physiotherapist sees their exercises,
 * programs and linked patients. [state] holds those numbers and lists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(
    profile: UserProfile,
    onLogout: () -> Unit,
    onOpenSettings: () -> Unit,
    state: ProfileUiState = ProfileUiState(role = profile.role),
    /** The patient's link with a physiotherapist, shown in the Therapist tab. */
    therapist: @Composable () -> Unit = {},
    /** A physiotherapist opens the editor for one of their own exercises from its preview. */
    onEditExercise: (com.example.physiolens.exercise.Exercise) -> Unit = {},
    onDeleteExercise: (com.example.physiolens.exercise.Exercise) -> Unit = {},
    onDismissMessage: () -> Unit = {},
    /** The patient deletes one of their sessions from its summary (FR-042). */
    onDeleteSession: (String) -> Unit = {},
    /** Exercise titles by id, for the summary of a session opened from the Activity tab. */
    exerciseNames: Map<String, String> = emptyMap(),
) {
    val accent = PhysioLensTheme.colors.accent
    val secondaryTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val isTherapist = profile.role == UserRole.THERAPIST
    val tabs = ProfileTab.forRole(profile.role)
    var selected by remember(profile.role) { mutableStateOf(tabs.first()) }
    val name = profile.displayName?.ifBlank { "User" } ?: "User"
    val email = profile.email ?: "-"
    var previewing by remember { mutableStateOf<com.example.physiolens.exercise.Exercise?>(null) }
    var audience by remember { mutableStateOf(ExerciseAudience.EVERYONE) }
    var viewingSession by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }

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
                // The ring lights up when the person exercised this week; the badge counts those days.
                ProfileAvatar(photoUrl = profile.photoUrl, activeDays = if (isTherapist) 0 else state.rewards.weekDays)
                profile.username?.takeIf { it.isNotBlank() }?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("@$it", style = MaterialTheme.typography.titleSmall)
                        if (isTherapist && state.verified) {
                            Icon(
                                Icons.Filled.Verified,
                                contentDescription = "Verified physiotherapist",
                                tint = accent,
                                modifier = Modifier.size(18.dp).testTag("verifiedTick")
                            )
                        }
                    }
                }
                Text(
                    text = email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.loadFailed) {
                    Text(
                        "Some details could not be loaded. Leave and come back to this screen to try again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor,
                        modifier = Modifier.testTag("profileLoadFailed")
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .testTag("profileStats"),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (isTherapist) {
                        ProfileStat(value = state.exercises.size.toString(), label = "Exercises")
                        ProfileStat(value = state.patients.size.toString(), label = "Patients")
                    } else {
                        ProfileStat(value = state.sessionCount.toString(), label = "Sessions")
                    }
                    if (!isTherapist) ProfileStat(value = state.likedExercises.size.toString(), label = "Liked")
                    if (!isTherapist) {
                        ProfileStat(value = "${state.rewards.weekDays}/7", label = "Streak")
                        ProfileStat(value = state.rewards.totalPoints.toString(), label = "Points")
                    }
                }
            }
        }

        if (!isTherapist) item {
            WeeklyStreakCard(
                daysMask = state.rewards.weekDaysMask,
                totalActiveDays = state.rewards.totalActiveDays,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        if (!isTherapist) item {
            AchievementPanel(
                currentLevel = levelForPoints(state.rewards.totalPoints),
                nextLevel = nextLevelForPoints(state.rewards.totalPoints),
                totalPoints = state.rewards.totalPoints,
                badges = state.rewards.badges,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        if (tabs.size > 1) item {
            TabRow(
                selectedTabIndex = tabs.indexOf(selected).coerceAtLeast(0),
                containerColor = Color.Transparent,
                contentColor = accent,
                indicator = { positions ->
                    val index = tabs.indexOf(selected).coerceAtLeast(0)
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[index]),
                        height = 3.dp,
                        color = accent
                    )
                },
                divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
            ) {
                tabs.forEach { t ->
                    val on = t == selected
                    Tab(
                        selected = on,
                        onClick = { selected = t },
                        modifier = Modifier.testTag("profileTab_${t.name}"),
                        icon = {
                            Icon(t.icon, contentDescription = null, tint = if (on) accent else secondaryTextColor)
                        },
                        text = {
                            Text(
                                t.title,
                                maxLines = 1,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (on) accent else secondaryTextColor
                            )
                        }
                    )
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }

        when (selected) {
            ProfileTab.LIKED -> {
                if (state.likedExercises.isEmpty()) {
                    item { EmptyNote("No liked exercises yet. Like an exercise and it will appear here.", "profileLikedEmpty") }
                } else {
                    exerciseGrid(state.likedExercises, state.mediaUrls) { previewing = it }
                }
            }
            ProfileTab.ACTIVITY -> {
                if (state.recentSessions.isEmpty()) {
                    item { EmptyNote("No sessions yet. Do an exercise and it will appear here.", "profileActivityEmpty") }
                } else {
                    items(state.recentSessions, key = { it.sessionId }) { SessionLine(it, onClick = { viewingSession = it.sessionId }) }
                }
            }
            ProfileTab.THERAPIST -> item { therapist() }
            ProfileTab.PUBLIC -> {
                item(key = "audience") {
                    AudienceDropdown(
                        selected = audience,
                        onPick = { audience = it },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                state.message?.let { msg ->
                    item(key = "profileMessage") {
                        Text(
                            msg,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("profileMessage")
                        )
                    }
                }
                val wanted = if (audience == ExerciseAudience.EVERYONE) com.example.physiolens.exercise.Visibility.PUBLIC
                else com.example.physiolens.exercise.Visibility.PRIVATE
                val list = state.exercises.filter { it.visibility == wanted }
                if (list.isEmpty()) {
                    item(key = "empty_$audience") {
                        if (audience == ExerciseAudience.EVERYONE) {
                            EmptyNote("No public exercises yet.", "profilePublicEmpty")
                        } else {
                            EmptyNote("No exercises kept for your patients only.", "profilePatientsOnlyEmpty")
                        }
                    }
                } else {
                    exerciseGrid(list, state.mediaUrls) { previewing = it }
                }
            }
        }
    }

    state.recentSessions.firstOrNull { it.sessionId == viewingSession }?.let { r ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { viewingSession = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize().testTag("activitySummary")) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    com.example.physiolens.exercise.SessionResultView(
                        com.example.physiolens.exercise.SessionResult.fromRecord(r, exerciseNames[r.exerciseId] ?: "Exercise", dateText(r.startedAt))
                    )
                    state.message?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("activityDeleteError"))
                    }
                    androidx.compose.material3.Button(
                        onClick = { viewingSession = null },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("activitySummaryClose")
                    ) { Text("Close") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onDismissMessage(); confirmDelete = r.sessionId },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("activityDelete")
                    ) { Text("Delete this session") }
                }
            }
        }
    }

    confirmDelete?.let { id ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = null },
            modifier = Modifier.testTag("activityConfirmDelete"),
            title = { Text("Delete this session?") },
            text = { Text("It is removed from this phone and from your account, with any pain you logged in it. This cannot be undone.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { onDeleteSession(id); confirmDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("activityConfirmDeleteYes")
                ) { Text("Delete") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { confirmDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("activityConfirmDeleteNo")
                ) { Text("Keep it") }
            }
        )
    }

    previewing?.let { ex ->
        ExercisePreviewDialog(
            exercise = ex,
            videoUrl = state.mediaUrls[ex.id],
            onDismiss = { previewing = null },
            onEdit = if (isTherapist) ({ previewing = null; onEditExercise(ex) }) else null,
            onDelete = if (isTherapist) ({ previewing = null; onDismissMessage(); onDeleteExercise(ex) }) else null
        )
    }
}

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())

private fun dateText(epochMillis: Long): String =
    dayFormat.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

@Composable
private fun SessionLine(s: ExerciseSessionRecord, onClick: () -> Unit = {}) {
    val detail = if (s.repsTotal > 0) {
        "${s.repsGood} of ${s.repsTotal} good reps, form ${(s.formScore * 100).roundToInt()}%"
    } else {
        "${(s.durationMs / 60_000L).coerceAtLeast(1L)} min"
    }
    ListItem(
        headlineContent = { Text("Session on ${dateText(s.startedAt)}") },
        supportingContent = { Text(detail) },
        modifier = Modifier.clickable(onClickLabel = "View summary", onClick = onClick).testTag("profileSessionRow")
    )
}

@Composable
private fun EmptyNote(text: String, tag: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(tag)
    )
}

/** This week's days as a row of ticks, and how many days the person has exercised in all. */
@Composable
private fun WeeklyStreakCard(daysMask: Int, totalActiveDays: Int, modifier: Modifier = Modifier) {
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    Card(
        modifier = modifier.fillMaxWidth().testTag("weeklyStreakCard"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Weekly Streak", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                days.forEachIndexed { idx, label ->
                    val done = ((daysMask shr idx) and 1) == 1
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                .background(if (done) PhysioLensTheme.colors.success else MaterialTheme.colorScheme.surfaceVariant)
                                .testTag(if (done) "streakDayDone" else "streakDayOpen"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (done) Text("\u2713", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("$totalActiveDays active days", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        }
    }
}

/** The person's level with progress to the next one, and the badges they have earned. */
@Composable
private fun AchievementPanel(
    currentLevel: AchievementLevel,
    nextLevel: AchievementLevel?,
    totalPoints: Int,
    badges: List<String>,
    modifier: Modifier = Modifier
) {
    val progress = if (nextLevel != null) {
        val range = nextLevel.pointsRequired - currentLevel.pointsRequired
        ((totalPoints - currentLevel.pointsRequired).toFloat() / range.toFloat()).coerceIn(0f, 1f)
    } else 1f
    val earned = ALL_BADGES.filter { it.id in badges }

    Card(
        modifier = modifier.fillMaxWidth().testTag("achievementPanel"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Achievements", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${currentLevel.emoji} ${currentLevel.title}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "$totalPoints pts",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
                if (nextLevel != null) {
                    Text(
                        "${nextLevel.pointsRequired - totalPoints} to ${nextLevel.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                } else {
                    Text("Top level", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = PhysioLensTheme.colors.accent,
                trackColor = PhysioLensTheme.colors.accent.copy(alpha = 0.2f)
            )
            if (earned.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    earned.joinToString("  ") { "${it.emoji} ${it.name}" },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("earnedBadges")
                )
            }
        }
    }
}

/** One number and its label in the stats row. */
@Composable
private fun ProfileStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The profile photo, or a person icon when there is none. When the person exercised on
 * [activeDays] days this week (above 0) it sits in a gradient ring with that count beneath.
 */
@Composable
private fun ProfileAvatar(photoUrl: String?, activeDays: Int) {
    val colors = PhysioLensTheme.colors
    val ring = if (activeDays > 0) colors.brandGradient else Brush.linearGradient(
        listOf(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.outline)
    )
    Box(contentAlignment = Alignment.BottomCenter) {
        Box(
            modifier = Modifier
                .size(104.dp)
                .clip(CircleShape)
                .background(ring)
                .padding(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .padding(3.dp)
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
        if (activeDays > 0) {
            Row(
                modifier = Modifier
                    .offset(y = 8.dp)
                    .clip(CircleShape)
                    .background(colors.brandGradient)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("streakBadge"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.LocalFireDepartment,
                    contentDescription = null,
                    tint = colors.onGradient,
                    modifier = Modifier.size(14.dp)
                )
                Text("$activeDays", style = MaterialTheme.typography.labelMedium, color = colors.onGradient)
            }
        }
    }
}
