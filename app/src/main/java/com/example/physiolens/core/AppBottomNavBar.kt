package com.example.physiolens.core

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.physiolens.core.viewmodel.Screen
import com.example.physiolens.firebase.UserRole
import com.example.physiolens.ui.theme.PhysioLensTheme
import com.example.physiolens.ui.theme.PillShape

/**
 * Bottom navigation destinations. Patients see Home, Exercises, Progress,
 * Community and Profile; therapists see My Content, My Patients, Community and Profile.
 */
enum class BottomNavItem(val label: String, val contentDescription: String) {
    HOME("Home", "Home plan"),
    EXERCISES("Exercises", "Exercises"),
    PROGRESS("Progress", "Progress"),
    MY_CONTENT("My Content", "My content"),
    MY_PATIENTS("My Patients", "My patients"),
    COMMUNITY("Community", "Community"),
    PROFILE("Profile", "Profile");

    companion object {
        /** The tabs shown for [role], in display order. */
        fun forRole(role: UserRole): List<BottomNavItem> =
            if (role == UserRole.THERAPIST) listOf(MY_CONTENT, MY_PATIENTS, COMMUNITY, PROFILE)
            else listOf(HOME, EXERCISES, PROGRESS, COMMUNITY, PROFILE)

        /** The tab that appears selected on [screen]. */
        fun forScreen(screen: Screen): BottomNavItem = when (screen) {
            Screen.AUTH, Screen.HOME, Screen.DANCE_PRACTICE, Screen.UPLOAD, Screen.LEADERBOARD -> HOME
            Screen.EXERCISES -> EXERCISES
            Screen.PROGRESS -> PROGRESS
            Screen.MY_CONTENT -> MY_CONTENT
            Screen.MY_PATIENTS -> MY_PATIENTS
            Screen.COMMUNITY -> COMMUNITY
            Screen.PROFILE, Screen.SETTINGS, Screen.WEEKLY_CHALLENGES, Screen.MY_THERAPIST -> PROFILE
        }
    }
}

/** Height of the floating bar itself. */
val FloatingBarHeight: Dp = 64.dp

/** Gap between the floating bar and the bottom of the screen. */
val FloatingBarBottomMargin: Dp = 12.dp

/**
 * Space a full-bleed screen should leave at the bottom so its content sits
 * above the floating bar. Zero on screens without the bar.
 */
val LocalFloatingBarInset = staticCompositionLocalOf { 0.dp }

/** Lets immersive screens (the video feed) tuck the bar away while scrolling. */
@Stable
class FloatingBarState {
    var hidden by mutableStateOf(false)
}

val LocalFloatingBarState = staticCompositionLocalOf { FloatingBarState() }

/** Floating, translucent pill navigation bar showing the tabs for the signed-in role. */
@Composable
fun AppBottomNavBar(
    items: List<BottomNavItem>,
    selected: BottomNavItem,
    onSelect: (BottomNavItem) -> Unit,
    modifier: Modifier = Modifier,
    /** Pending group invitations, shown as a badge on the Community tab. */
    groupsBadge: Int = 0
) {
    val colors = PhysioLensTheme.colors

    Surface(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .height(FloatingBarHeight)
            .shadow(elevation = 18.dp, shape = PillShape, clip = false)
            .testTag("floatingBottomBar"),
        shape = PillShape,
        color = colors.glass,
        border = BorderStroke(1.dp, colors.glassBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            items.forEach { item ->
                val (filled, outlined) = item.icons()
                NavTab(
                    item = item,
                    selected = selected,
                    selectedIcon = filled,
                    icon = outlined,
                    contentDescription = item.contentDescription,
                    onSelect = onSelect,
                    badge = if (item == BottomNavItem.COMMUNITY) groupsBadge else 0
                )
            }
        }
    }
}

private fun BottomNavItem.icons(): Pair<ImageVector, ImageVector> = when (this) {
    BottomNavItem.HOME -> Icons.Filled.Home to Icons.Outlined.Home
    BottomNavItem.EXERCISES -> Icons.Filled.FitnessCenter to Icons.Outlined.FitnessCenter
    BottomNavItem.PROGRESS -> Icons.Filled.ShowChart to Icons.Outlined.ShowChart
    BottomNavItem.MY_CONTENT -> Icons.Filled.VideoLibrary to Icons.Outlined.VideoLibrary
    BottomNavItem.MY_PATIENTS -> Icons.Filled.People to Icons.Outlined.People
    BottomNavItem.COMMUNITY -> Icons.Filled.Groups to Icons.Outlined.Groups
    BottomNavItem.PROFILE -> Icons.Filled.Person to Icons.Outlined.Person
}

@Composable
private fun RowScope.NavTab(
    item: BottomNavItem,
    selected: BottomNavItem,
    selectedIcon: ImageVector,
    icon: ImageVector,
    contentDescription: String,
    onSelect: (BottomNavItem) -> Unit,
    badge: Int = 0
) {
    val isSelected = item == selected
    val accent = PhysioLensTheme.colors.accent
    val tint by animateColorAsState(
        targetValue = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "navTint"
    )

    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(PillShape)
            .clickable(role = Role.Tab, onClick = { onSelect(item) })
            .testTag("bottomNav_${item.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(PillShape)
                .background(if (isSelected) accent.copy(alpha = 0.16f) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            BadgedBox(
                badge = {
                    if (badge > 0) {
                        Badge(modifier = Modifier.testTag("bottomNavBadge_${item.name}")) {
                            Text(if (badge > 9) "9+" else badge.toString())
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = if (isSelected) selectedIcon else icon,
                    contentDescription = if (badge > 0) "$contentDescription, $badge new" else contentDescription,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Text(
            text = item.label,
            // Slightly smaller and untracked so "Community" and "My Patients" fit their slot.
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
