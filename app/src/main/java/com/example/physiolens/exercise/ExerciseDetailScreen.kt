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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.core.DemoPlayer
import com.example.physiolens.core.share.ShareLinkButton
import com.example.physiolens.core.share.ShareLinks

/**
 * The exercise detail (T108, FR-011, FR-012, FR-013): demonstration, purpose, difficulty, numbered
 * steps, common mistakes, precautions, and who wrote it and when. The precautions stay in front of
 * the start buttons (US3 scenario 4); a missing demo never hides the written steps.
 */
@Composable
internal fun ExerciseDetail(
    exercise: Exercise,
    changeNotice: String?,
    onLive: () -> Unit,
    onTimer: () -> Unit,
    onBack: () -> Unit,
    demo: DemoState = DemoState.None,
    social: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).testTag("exerciseDetail"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(exercise.title, style = MaterialTheme.typography.headlineSmall)
        // Constitution I and FR-013: content carries its author and when it was last updated.
        val byline = buildString {
            if (exercise.authorUsername.isNotBlank()) append("By ${exercise.authorUsername}, physiotherapist")
            updatedText(exercise.updatedAt)?.let { if (isNotEmpty()) append(" · "); append(it) }
        }
        if (byline.isNotEmpty()) Text(byline, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("exerciseByline"))
        // Spec 002 FR-015: text drafted with the AI copilot names the physiotherapist who reviewed it.
        aiAttributionText(exercise)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("exerciseAiAttribution"))
        }
        Text(
            listOfNotNull(
                exercise.bodyArea.takeIf { it.isNotBlank() }?.let { ExerciseBrowse.bodyAreaLabel(it) },
                exercise.goal.takeIf { it.isNotBlank() },
                ExerciseBrowse.difficultyLabel(exercise.difficulty)
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("exerciseDifficulty")
        )
        // FR-095: what changed since this user last did it.
        if (changeNotice != null) {
            Card(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("exerciseChangeNotice")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Updated since you last did it", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(changeNotice, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        when (demo) {
            is DemoState.Ready -> DemoPlayer(url = demo.url)
            DemoState.Loading -> Text("Loading the demonstration…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("demoLoading"))
            DemoState.Unavailable -> Text(
                "The demonstration video cannot be played right now. The steps below still apply.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("demoUnavailable")
            )
            DemoState.None -> Unit
        }
        if (exercise.purpose.isNotBlank()) {
            Text("Purpose", style = MaterialTheme.typography.titleMedium)
            Text(exercise.purpose, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("exercisePurpose"))
        }
        if (exercise.instructions.isNotEmpty()) {
            Text("How to do it", style = MaterialTheme.typography.titleMedium)
            exercise.instructions.forEachIndexed { i, step ->
                Text("${i + 1}. $step", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("exerciseStep_$i"))
            }
        }
        if (exercise.commonMistakes.isNotEmpty()) {
            Text("Common mistakes", style = MaterialTheme.typography.titleMedium)
            exercise.commonMistakes.forEachIndexed { i, mistake ->
                Text("• $mistake", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("exerciseMistake_$i"))
            }
        }
        // US3 scenario 4: every exercise shows its precautions before it starts.
        PrecautionsPanel(precautions = exercise.precautions)
        if (exercise.feedbackMode == FeedbackMode.LIVE) {
            Button(onClick = onLive, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startLive")) {
                Text("Start with camera feedback")
            }
            OutlinedButton(onClick = onTimer, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startTimer")) {
                Text("Use a timer instead")
            }
        } else {
            Button(onClick = onTimer, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("startTimer")) {
                Text("Start")
            }
        }
        // FR-117: public, published, visible exercises can be shared as a link.
        if (ShareLinks.canShare(exercise.visibility, exercise.status, exercise.hidden)) {
            ShareLinkButton(exercise.title, ShareLinks.exerciseLink(exercise.id), tag = "shareExercise")
        }
        social?.invoke()
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
    }
}
