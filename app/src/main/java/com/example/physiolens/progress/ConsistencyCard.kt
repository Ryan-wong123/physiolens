package com.example.physiolens.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The person's streak, this week's progress and the latest milestone (FR-051, FR-052). It is about
 * their own habit only: no ranking, no comparison. Rest days are said not to break the streak.
 * [record] is null before the server has written one, which shows an invitation to start.
 */
@Composable
fun ConsistencyCard(record: ConsistencyRecord?, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth().testTag("consistencyCard")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Consistency", style = MaterialTheme.typography.titleMedium)
            if (record == null || (record.streak == 0 && record.bestStreak == 0 && record.weekCompleted == 0)) {
                Text("Do your exercises and your streak starts here.", modifier = Modifier.testTag("consistencyEmpty"))
            } else {
                Text(Consistency.streakText(record.streak), fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("consistencyStreak"))
                Text(Consistency.weekText(record.weekPlanned, record.weekCompleted), modifier = Modifier.testTag("consistencyWeek"))
                if (record.weekPlanned > 0) {
                    LinearProgressIndicator(
                        progress = { (record.weekCompleted.toFloat() / record.weekPlanned).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "${record.weekCompleted} of ${record.weekPlanned} planned days done this week"
                        }
                    )
                }
                if (record.bestStreak > record.streak) {
                    Text("Your best: ${Consistency.streakText(record.bestStreak)}", style = MaterialTheme.typography.bodyMedium)
                }
                record.latestMilestoneDays?.let {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth().testTag("consistencyMilestone")
                    ) { Text(Consistency.milestoneMessage(it), modifier = Modifier.padding(12.dp)) }
                }
            }
            Text("Rest days do not break your streak.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** [ConsistencyCard] fed by the server's record for [uid]; used where no other screen state exists (the profile). */
@Composable
fun ConsistencyCardHost(uid: String, modifier: Modifier = Modifier, vm: ConsistencyViewModel = hiltViewModel()) {
    val record by vm.record.collectAsStateWithLifecycle()
    LaunchedEffect(uid) { vm.bind(uid) }
    ConsistencyCard(record, modifier)
}
