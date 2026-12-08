package com.example.physiolens.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.example.physiolens.progress.PainLogSheet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The end-of-session summary (US1 scenario 5, FR-023, T048): reps, good-form reps, time, range of motion. */
@Composable
fun SessionSummaryScreen(
    saved: SavedSession,
    exerciseTitle: String,
    onDone: () -> Unit,
    /** Saves a pain entry for this session (FR-040). Null hides the prompt. */
    onLogPain: ((level: Int, note: String?) -> Unit)? = null
) {
    val summary = SummaryRows.from(saved)
    var askingPain by rememberSaveable { mutableStateOf(false) }
    var painLogged by rememberSaveable { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize().testTag("sessionSummary")) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(summary.headline, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(exerciseTitle, style = MaterialTheme.typography.titleMedium)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    summary.rows.forEach { (label, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
                                .testTag("summary_$label"),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            summary.painNote?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("summaryPainNote"))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("summarySaved").semantics { contentDescription = summary.savedNote }
            ) {
                Icon(if (saved.synced) Icons.Outlined.CloudDone else Icons.Outlined.PhoneAndroid, contentDescription = null)
                Text(summary.savedNote, style = MaterialTheme.typography.bodyMedium)
            }
            if (onLogPain != null) {
                // A card, not a blocking dialog: ignoring it is the same as skipping it.
                Card(modifier = Modifier.fillMaxWidth().testTag("summaryPainPrompt")) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (painLogged) {
                            Text("Pain logged. You can see it under Progress.", modifier = Modifier.testTag("summaryPainLogged"))
                        } else {
                            Text("How does it feel now?", style = MaterialTheme.typography.titleMedium)
                            Text("Logging your pain is optional.", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(
                                onClick = { askingPain = true },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("summaryLogPain")
                            ) { Text("Log pain") }
                        }
                    }
                }
            }
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("summaryDone")) {
                Text("Done")
            }
        }
    }

    if (askingPain && onLogPain != null) {
        PainLogSheet(
            sessionNote = "For the session you just did.",
            onSave = { level, note -> onLogPain(level, note); painLogged = true; askingPain = false },
            onSkip = { askingPain = false }
        )
    }
}
