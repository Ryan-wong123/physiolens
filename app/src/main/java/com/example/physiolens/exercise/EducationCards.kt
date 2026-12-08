package com.example.physiolens.exercise

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.R

/** One short recovery education card (T110). */
data class EducationCard(val id: String, @StringRes val title: Int, @StringRes val body: Int)

/** The recovery education cards shown on the exercise library (FR-011). Static, no personal data. */
object EducationCards {
    val all: List<EducationCard> = listOf(
        EducationCard("pain", R.string.education_pain_title, R.string.education_pain_body),
        EducationCard("rest", R.string.education_rest_title, R.string.education_rest_body),
        EducationCard("pace", R.string.education_pace_title, R.string.education_pace_body)
    )

    /**
     * The physiotherapist who reviewed the card texts, or null while they are awaiting review.
     * Release builds must not ship until this is set (tasks.md T110).
     */
    val REVIEWED_BY: String? = null
}

/** The education cards with their footer. */
@Composable
fun EducationCardsSection(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().testTag("educationCards"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.education_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        EducationCards.all.forEach { card ->
            Card(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("educationCard_${card.id}")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(card.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(card.body), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text(stringResource(R.string.education_footer), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("educationFooter"))
    }
}
