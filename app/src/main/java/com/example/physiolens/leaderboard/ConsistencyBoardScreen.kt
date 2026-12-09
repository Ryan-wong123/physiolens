package com.example.physiolens.leaderboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.leaderboard.viewmodel.BoardUiState

/**
 * The consistency leaderboard (T125, FR-114). Nobody is on it until they choose to be, they can leave at
 * any time, and it ranks showing up, never how well an exercise was done or how someone's recovery is going.
 */
@Composable
fun ConsistencyBoardScreen(
    state: BoardUiState,
    onOptIn: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("consistencyBoard"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Consistency board", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Ranked by days in a row. Nothing about your exercises, pain or recovery is shown.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item { OptInCard(state, onOptIn) }
        state.message?.let { msg ->
            item { Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("boardMessage")) }
        }
        when {
            state.loading -> item { Text("Loading…", modifier = Modifier.testTag("boardLoading")) }
            state.entries.isEmpty() -> item {
                Text(
                    "No one has joined the board yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("boardEmpty")
                )
            }
            else -> items(state.entries, key = { it.uid }) { e -> EntryRow(e) }
        }
    }
}

@Composable
private fun OptInCard(state: BoardUiState, onOptIn: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("boardOptInCard")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.optedIn) {
                Text("You are on the board", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Others see your username, your days in a row and your planned days this week. Leaving removes you straight away.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(
                    onClick = { onOptIn(false) },
                    enabled = !state.working,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("leaveBoard")
                ) { Text("Leave the board") }
            } else {
                Text("Join the board?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Optional. If you join, others see your username, your days in a row and your planned days this week, and nothing else. You can leave at any time.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = { onOptIn(true) },
                    enabled = !state.working,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("joinBoard")
                ) { Text("Join the board") }
            }
        }
    }
}

@Composable
private fun EntryRow(e: BoardEntry) {
    Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("boardEntry_${e.uid}")) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${e.rank}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(40.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "@${e.username}" + if (e.isMe) " (you)" else "",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (e.isMe) FontWeight.Bold else FontWeight.Normal
                )
                Text(BoardRanking.streakLabel(e.streak), style = MaterialTheme.typography.bodyMedium)
                Text(BoardRanking.weekLabel(e), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
