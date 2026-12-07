package com.example.physiolens.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Shown when an exercise lists no precautions: published exercises always have one, so this is a fallback. */
const val NO_PRECAUTIONS_TEXT = "No precautions are listed for this exercise. Ask a doctor or physiotherapist before you start."

/** Always shown under the exercise's own precautions (spec FR-005). */
const val WHO_SHOULD_NOT_TEXT =
    "Do not do this exercise if it causes pain, if you feel unwell, or if a doctor or physiotherapist has told you not to."

/**
 * Precautions and who should not do the exercise, shown before any exercise starts (spec FR-005).
 * Uses the exercise's own `precautions` (data-model.md `Exercise.precautions`) as written.
 */
@Composable
fun PrecautionsPanel(precautions: List<String>, modifier: Modifier = Modifier) {
    val items = precautions.map { it.trim() }.filter { it.isNotEmpty() }
    Card(
        modifier = modifier.fillMaxWidth().testTag("precautionsPanel"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Before you start", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (items.isEmpty()) {
                Text(NO_PRECAUTIONS_TEXT, modifier = Modifier.testTag("precautionsEmpty"), style = MaterialTheme.typography.bodyMedium)
            } else {
                items.forEachIndexed { i, text ->
                    Row {
                        Text("•", modifier = Modifier.padding(end = 8.dp))
                        Text(text, modifier = Modifier.testTag("precaution_$i"), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Text(
                "Who should not do this",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(WHO_SHOULD_NOT_TEXT, modifier = Modifier.testTag("whoShouldNot"), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
