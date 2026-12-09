package com.example.physiolens.program

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.core.share.ShareLinkButton
import com.example.physiolens.core.share.ShareLinks
import com.example.physiolens.safety.SafetyCopy

internal val WEEKDAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

/** "Rest days: Sunday" or "" when the week has none. */
internal fun restDaysText(week: ProgramWeek): String =
    week.restDays.filter { it in 0..6 }.distinct().sorted().joinToString(", ") { WEEKDAY_NAMES[it] }
        .let { if (it.isBlank()) "" else "Rest days: $it" }

/**
 * One program in full before the person commits (FR-031): who it is for, how it progresses, what each
 * training day contains, and the standing reminder that this is not medical advice.
 */
@Composable
fun ProgramDetailScreen(
    program: Program,
    titles: Map<String, String>,
    busy: Boolean,
    onStart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).testTag("programDetail"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(program.title, style = MaterialTheme.typography.headlineSmall)
        Text(programFacts(program), style = MaterialTheme.typography.bodyMedium)
        if (program.authorUsername.isNotBlank()) {
            Text("By ${program.authorUsername}, physiotherapist", style = MaterialTheme.typography.bodyMedium)
        }
        if (program.targetAudience.isNotBlank()) {
            Text("Who it is for", style = MaterialTheme.typography.titleMedium)
            Text(program.targetAudience, style = MaterialTheme.typography.bodyLarge)
        }
        if (program.progressionNote.isNotBlank()) {
            Text("How it progresses", style = MaterialTheme.typography.titleMedium)
            Text(program.progressionNote, style = MaterialTheme.typography.bodyLarge)
        }

        program.weeks.forEachIndexed { w, week ->
            Card(modifier = Modifier.fillMaxWidth().testTag("detailWeek_$w")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Week ${w + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    week.days.forEachIndexed { d, day ->
                        if (day.items.isNotEmpty()) {
                            Text("Day ${d + 1}", style = MaterialTheme.typography.labelLarge)
                            day.items.forEach { item ->
                                Text(
                                    "${titles[item.exerciseId] ?: "Exercise"}: ${ProgramChange.target(item)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                    restDaysText(week).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        // Constitution I: no medical claim; the same reminder the person acknowledged on first use.
        Text(SafetyCopy.NOTICE_POINTS.first(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("programDisclaimer"))

        Button(
            onClick = onStart,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startProgram")
        ) { Text(if (busy) "Starting…" else "Start this program") }
        // FR-117: public, published, visible programs can be shared as a link.
        if (ShareLinks.canShare(program.visibility, program.status, program.hidden)) {
            ShareLinkButton(program.title, ShareLinks.programLink(program.id), tag = "shareProgram")
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("programDetailBack")) { Text("Back") }
    }
}
