package com.example.physiolens.exercise

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.core.AnimatedEmptyState

/**
 * The exercise library (T107, FR-010): browse by body area and goal, narrow by difficulty and
 * search by name. The filters are kept across configuration changes. Education cards follow the
 * list (T110).
 */
@Composable
fun ExerciseLibraryScreen(
    state: ExerciseListState,
    audioOn: Boolean,
    onAudio: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onOpen: (Exercise) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableStateOf<String?>(null) }
    var goal by rememberSaveable { mutableStateOf<String?>(null) }
    var difficulty by rememberSaveable { mutableStateOf<Int?>(null) }
    val filter = LibraryFilter(query, area, goal, difficulty)
    val shown = remember(state.exercises, query, area, goal, difficulty) { ExerciseBrowse.filter(state.exercises, filter) }

    Column(modifier = Modifier.fillMaxSize().testTag("exerciseList")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text("Exercises", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text("Spoken cues", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = audioOn,
                onCheckedChange = onAudio,
                modifier = Modifier.padding(start = 8.dp).testTag("audioCuesSwitch")
            )
        }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.loadFailed && state.exercises.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).testTag("exerciseLoadError"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Exercises could not be loaded. Check your connection and try again.",
                    style = MaterialTheme.typography.bodyLarge
                )
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp)) { Text("Try again") }
            }
            state.exercises.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                AnimatedEmptyState(
                    icon = Icons.Outlined.FitnessCenter,
                    title = "No exercises yet",
                    message = "No physiotherapist has published exercises yet. Check back later."
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "filters") {
                    Filters(
                        exercises = state.exercises,
                        filter = filter,
                        onQuery = { query = it },
                        onArea = { area = it },
                        onGoal = { goal = it },
                        onDifficulty = { difficulty = it },
                        onClear = { query = ""; area = null; goal = null; difficulty = null }
                    )
                }
                if (shown.isEmpty()) {
                    item(key = "none") {
                        Text(
                            "No exercises match. Try a different word or clear the filters.",
                            modifier = Modifier.padding(vertical = 16.dp).testTag("libraryNoMatch"),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                } else {
                    item(key = "count") {
                        Text(
                            "${shown.size} ${if (shown.size == 1) "exercise" else "exercises"}",
                            modifier = Modifier.testTag("libraryCount"),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    items(shown, key = { it.id }) { ex -> ExerciseCard(ex, onOpen) }
                }
                item(key = "education") { EducationCardsSection(Modifier.padding(top = 8.dp, bottom = 16.dp)) }
            }
        }
    }
}

@Composable
private fun Filters(
    exercises: List<Exercise>,
    filter: LibraryFilter,
    onQuery: (String) -> Unit,
    onArea: (String?) -> Unit,
    onGoal: (String?) -> Unit,
    onDifficulty: (Int?) -> Unit,
    onClear: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = filter.query,
            onValueChange = { onQuery(it.take(80)) },
            label = { Text("Search by name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("librarySearch")
        )
        ChipRow(
            "Body area", ExerciseBrowse.bodyAreas(exercises), filter.bodyArea,
            label = { ExerciseBrowse.bodyAreaLabel(it) }, tag = "area", onPick = onArea
        )
        ChipRow(
            "Goal", ExerciseBrowse.goals(exercises), filter.goal,
            label = { ExerciseBrowse.goalKey(it).replaceFirstChar { c -> c.titlecase() } }, tag = "goal", onPick = onGoal
        )
        ChipRow(
            "Difficulty", ExerciseBrowse.difficulties(exercises), filter.difficulty,
            label = { ExerciseBrowse.difficultyLabel(it) }, tag = "difficulty", onPick = onDifficulty
        )
        if (filter.isActive) {
            TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp).testTag("libraryClear")) { Text("Clear filters") }
        }
    }
}

/** One row of single-choice chips; tapping the chosen one again clears it. Hidden when there is nothing to choose. */
@Composable
private fun <T> ChipRow(
    title: String,
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    tag: String,
    onPick: (T?) -> Unit
) {
    if (options.size < 2 && selected == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onPick(if (option == selected) null else option) },
                    label = { Text(label(option)) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}Chip_$option")
                )
            }
        }
    }
}

@Composable
private fun ExerciseCard(ex: Exercise, onOpen: (Exercise) -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClickLabel = "Open ${ex.title}") { onOpen(ex) }
            .testTag("exercise_${ex.id}")
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(ex.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val mode = if (ex.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Timer only"
            val area = ex.bodyArea.takeIf { it.isNotBlank() }?.let { ExerciseBrowse.bodyAreaLabel(it) }
            Text(
                listOfNotNull(area, ex.goal.takeIf { it.isNotBlank() }, ExerciseBrowse.difficultyLabel(ex.difficulty), mode)
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
