package com.example.physiolens.leaderboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.physiolens.core.AnimatedEmptyState
import com.example.physiolens.core.ShimmerList
import com.example.physiolens.leaderboard.viewmodel.BoardUiState
import com.example.physiolens.ui.theme.PhysioLensTheme

/**
 * The consistency leaderboard (T125, T167, FR-114), the first tab of Community. It has the look of the
 * original leaderboard: a podium for the top three, ranked rows below, metric chips and a pinned "Your
 * position" card. What it ranks is different: only showing up (days in a row, planned days done this
 * week), never form, reps, pain or how someone's recovery is going. People appear by username only, with
 * no photo or real name (FR-110). Everyone with a username is on it.
 */
@Composable
fun ConsistencyBoardScreen(
    state: BoardUiState,
    onMetric: (BoardMetric) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val accent = PhysioLensTheme.colors.accent
    val cardBg = colors.surfaceVariant.copy(alpha = 0.35f)
    val myCardBg = accent.copy(alpha = 0.12f)

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp).testTag("consistencyBoard")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoardMetric.entries.forEach { metric ->
                FilterChip(
                    selected = state.metric == metric,
                    onClick = { onMetric(metric) },
                    label = { Text(metric.label) },
                    modifier = Modifier.testTag("boardMetric_${metric.name}"),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = cardBg,
                        labelColor = colors.onSurfaceVariant,
                        selectedContainerColor = accent.copy(alpha = 0.14f),
                        selectedLabelColor = colors.onSurface
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (state.metric == metric) accent.copy(alpha = 0.35f) else colors.outlineVariant
                    )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Ranked by showing up. Nothing about your exercises, pain or recovery is shown.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        if (!state.hasUsername) {
            Text(
                "Choose a username in your profile to appear on the board. It is the only name others see.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("boardNeedsUsername")
            )
            Spacer(Modifier.height(8.dp))
        }

        when {
            state.loading && state.entries.isEmpty() -> Box(Modifier.testTag("boardLoading")) { ShimmerList(rows = 6) }
            state.entries.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.testTag("boardEmpty")) {
                    AnimatedEmptyState(
                        icon = Icons.Filled.EmojiEvents,
                        title = "No one is on the board yet.",
                        message = "Do an exercise to start your streak and take the first spot."
                    )
                }
            }
            else -> {
                val podium = state.entries.take(3)
                val rest = state.entries.drop(3)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "podium") { Podium(podium, state.metric, accent) }
                    items(rest, key = { "${it.uid}_${it.rank}" }) { entry ->
                        Card(
                            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("boardEntry_${entry.uid}"),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = if (entry.isMe) myCardBg else cardBg),
                            border = BorderStroke(1.dp, if (entry.isMe) accent.copy(alpha = 0.30f) else colors.outlineVariant)
                        ) {
                            Box(Modifier.padding(12.dp)) { BoardRow(entry, state.metric, entry.isMe, accent) }
                        }
                    }
                }
            }
        }

        // Your rank stays pinned under the list, wherever you are on the board.
        state.me?.let { me ->
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth().testTag("myPositionCard"),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = myCardBg),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.30f))
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text("Your position", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = accent)
                    Spacer(Modifier.height(6.dp))
                    BoardRow(me, state.metric, true, accent)
                }
            }
        }
    }
}

// Medal colours for the podium (not part of the brand palette on purpose).
private val GoldColor = Color(0xFFFFC94D)
private val SilverColor = Color(0xFFC3CAD4)
private val BronzeColor = Color(0xFFD38B5D)

private fun medalColor(rank: Int): Color = when (rank) {
    1 -> GoldColor
    2 -> SilverColor
    else -> BronzeColor
}

/** Short value shown under a name on the podium. */
private fun podiumValue(entry: BoardEntry, metric: BoardMetric): String = when (metric) {
    BoardMetric.STREAK -> if (entry.streak == 1) "1 day" else "${entry.streak} days"
    BoardMetric.THIS_WEEK -> if (entry.weekPlanned > 0) "${entry.weekCompleted} of ${entry.weekPlanned} days" else "No plan yet"
}

/**
 * Top three on a podium: 2nd on the left, 1st raised in the middle with a crown, 3rd on the right. The
 * blocks rise in when the board loads. Ties share a rank, so the medal follows the rank, not the place.
 */
@Composable
private fun Podium(entries: List<BoardEntry>, metric: BoardMetric, accent: Color) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    // Display order: 2nd, 1st, 3rd.
    val slots = listOf(1, 0, 2).map { entries.getOrNull(it) }
    val blockHeights = listOf(78.dp, 108.dp, 58.dp)

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("podium"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        slots.forEachIndexed { index, entry ->
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (entry != null) {
                    PodiumPerson(entry, metric, accent)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(blockHeights[index] * rise.value)
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(medalColor(entry.rank).copy(alpha = 0.55f), medalColor(entry.rank).copy(alpha = 0.12f))
                                )
                            )
                            .testTag("podium_rank_${entry.rank}"),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Text(
                            entry.rank.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PodiumPerson(entry: BoardEntry, metric: BoardMetric, accent: Color) {
    val medal = medalColor(entry.rank)
    val isFirst = entry.rank == 1
    val avatarSize = if (isFirst) 76.dp else 60.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("boardEntry_${entry.uid}")
    ) {
        if (isFirst) {
            Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = medal, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(2.dp))
        }
        Box(
            modifier = Modifier
                .size(avatarSize)
                .border(3.dp, medal, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            // No photo here: others see a username only (FR-110).
            Text(entry.username.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = accent)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (entry.isMe) "@${entry.username} (You)" else "@${entry.username}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (entry.isMe) accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            podiumValue(entry, metric),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** One ranked row: rank, initial avatar, username and the number being ranked. */
@Composable
private fun BoardRow(entry: BoardEntry, metric: BoardMetric, highlightMe: Boolean, accent: Color) {
    val colors = MaterialTheme.colorScheme
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "#${entry.rank}",
            modifier = Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (highlightMe) accent else colors.onSurface
        )
        Box(
            modifier = Modifier.size(42.dp).clip(CircleShape).background(accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(entry.username.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent)
        }
        Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
            Text(
                if (entry.isMe) "@${entry.username} (you)" else "@${entry.username}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                when (metric) {
                    BoardMetric.STREAK -> BoardRanking.streakLabel(entry.streak)
                    BoardMetric.THIS_WEEK -> BoardRanking.weekLabel(entry)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            if (metric == BoardMetric.STREAK) {
                Text(BoardRanking.weekLabel(entry), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else {
                Text(BoardRanking.streakLabel(entry.streak), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
