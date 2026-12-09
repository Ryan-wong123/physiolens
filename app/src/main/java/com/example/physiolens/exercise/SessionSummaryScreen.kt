package com.example.physiolens.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * The end-of-session summary (US1 scenario 5, FR-023, T048, T194): the form-score ring, reps, good-form
 * reps, time and range of motion, and a banner when the patient beat their best form score.
 */
@Composable
fun SessionSummaryScreen(
    saved: SavedSession,
    exerciseTitle: String,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val record = saved.record
    // Worked out once per session (the sync flag changes later and must not record a second "best").
    val personalBest = rememberSaveable(record.sessionId) {
        PersonalBests(context).record(
            record.ownerUid, record.exerciseId, record.mode, record.repsTotal,
            SessionResult.percentOf(record.mode, record.repsGood, record.repsTotal)
        )
    }
    val result = SessionResult.from(saved, exerciseTitle, personalBest)
    Surface(modifier = Modifier.fillMaxSize().testTag("sessionSummary")) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SessionResultView(result)
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("summaryDone")) {
                Text("Done")
            }
        }
    }
}
