package com.example.physiolens.therapist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramItem

/**
 * T064 (FR-033, FR-094, FR-092): build a program from exercises with weeks, training days,
 * per-exercise sets, reps, hold and rest, rest days, a progression note and visibility.
 * Limits follow data-model.md Program.durationWeeks, .weeks, .targetAudience, .visibility.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgramBuilderScreen(
    state: ProgramBuilderState,
    onEdit: (Program.() -> Program) -> Unit,
    onDuration: (Int) -> Unit,
    onWeek: (Int) -> Unit,
    onCopyPreviousWeek: () -> Unit,
    onAddDay: () -> Unit,
    onRemoveDay: (Int) -> Unit,
    onToggleRestDay: (Int) -> Unit,
    onAddItem: (Int, Exercise) -> Unit,
    onRemoveItem: (Int, Int) -> Unit,
    onUpdateItem: (Int, Int, ProgramItem.() -> ProgramItem) -> Unit,
    onChangeNote: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit
) {
    val p = state.program
    if (p == null) {
        Box(Modifier.fillMaxSize().padding(24.dp)) { if (state.message != null) Text(state.message) else CircularProgressIndicator() }
        return
    }
    var pickFor by remember { mutableStateOf<Int?>(null) }
    val week = p.weeks.getOrNull(state.week)
    val titles = state.available.associate { it.id to it.title }

    Column(Modifier.fillMaxSize().testTag("programBuilder")) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (state.isNew) "New program" else "Edit program", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
            LimitedField("Title", p.title, Program.MAX_TITLE, "programTitle") { v -> onEdit { copy(title = v) } }
            LimitedField("Who it is for", p.targetAudience, Program.MAX_AUDIENCE, "programAudience", singleLine = false) { v ->
                onEdit { copy(targetAudience = v) }
            }
            Text("Body area", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExerciseEditorViewModel.BODY_AREAS.forEach { area ->
                    FilterChip(selected = p.bodyArea == area, onClick = { onEdit { copy(bodyArea = area) } },
                        label = { Text((if (p.bodyArea == area) "✓ " else "") + bodyAreaLabel(area)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            Stepper("Length", p.durationWeeks, 1, 26, unit = if (p.durationWeeks == 1) "week" else "weeks", tag = "duration", onChange = onDuration)

            Text("Week", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                p.weeks.indices.forEach { i ->
                    FilterChip(selected = i == state.week, onClick = { onWeek(i) },
                        label = { Text((if (i == state.week) "✓ " else "") + "Week ${i + 1}") }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            if (state.week > 0) {
                TextButton(onClick = onCopyPreviousWeek, modifier = Modifier.heightIn(min = 48.dp)) { Text("Copy week ${state.week} into this week") }
            }

            if (week != null) {
                Text("Rest days", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProgramBuilderViewModel.WEEKDAYS.forEachIndexed { i, name ->
                        val rest = i in week.restDays
                        FilterChip(selected = rest, onClick = { onToggleRestDay(i) },
                            label = { Text((if (rest) "✓ " else "") + name) },
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$name ${if (rest) "rest day" else "training allowed"}" })
                    }
                }
                week.days.forEachIndexed { d, day ->
                    Card(Modifier.fillMaxWidth().testTag("day_$d")) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Training day ${d + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = { onRemoveDay(d) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove day") }
                            }
                            if (day.items.isEmpty()) Text("No exercises yet.", style = MaterialTheme.typography.bodyMedium)
                            day.items.forEachIndexed { j, item ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(titles[item.exerciseId] ?: "Exercise unavailable", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { onRemoveItem(d, j) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Stepper("Sets", item.sets, 1, 10, tag = "sets_${d}_$j") { v -> onUpdateItem(d, j) { copy(sets = v) } }
                                        Stepper("Reps", item.reps, 1, 50, tag = "reps_${d}_$j") { v -> onUpdateItem(d, j) { copy(reps = v) } }
                                        Stepper("Hold", item.holdSeconds, 0, 120, unit = "s", step = 5, tag = "hold_${d}_$j") { v -> onUpdateItem(d, j) { copy(holdSeconds = v) } }
                                        Stepper("Rest", item.restSeconds, 0, 600, unit = "s", step = 15, tag = "rest_${d}_$j") { v -> onUpdateItem(d, j) { copy(restSeconds = v) } }
                                    }
                                }
                            }
                            OutlinedButton(onClick = { pickFor = d }, enabled = p.items.size < Program.MAX_ITEMS,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("addItem_$d")) { Text("Add exercise") }
                        }
                    }
                }
                if (week.days.size < 7) {
                    OutlinedButton(onClick = onAddDay, modifier = Modifier.heightIn(min = 48.dp).testTag("addDay")) { Text("Add training day") }
                }
            }

            LimitedField("Progression (how it changes week to week)", p.progressionNote, Program.MAX_PROGRESSION_NOTE, "programProgression",
                singleLine = false) { v -> onEdit { copy(progressionNote = v) } }
            Text("Who can see it?", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = p.visibility == Visibility.PRIVATE, onClick = { onEdit { copy(visibility = Visibility.PRIVATE) } },
                    label = { Text((if (p.visibility == Visibility.PRIVATE) "✓ " else "") + "My patients only") }, modifier = Modifier.heightIn(min = 48.dp))
                FilterChip(selected = p.visibility == Visibility.PUBLIC, onClick = { onEdit { copy(visibility = Visibility.PUBLIC) } },
                    label = { Text((if (p.visibility == Visibility.PUBLIC) "✓ " else "") + "Everyone") }, modifier = Modifier.heightIn(min = 48.dp))
            }
            if (state.wasPublished || state.askChangeNote) {
                LimitedField("What changed (shown to patients)", state.changeNote, Program.MAX_CHANGE_NOTE, "programChangeNote",
                    singleLine = false, onChange = onChangeNote)
            }
            val problems = p.publishProblems()
            if (problems.isNotEmpty()) {
                Text("Before publishing:", style = MaterialTheme.typography.titleSmall)
                problems.forEach { Text("• $it") }
            }
            state.message?.let {
                Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("programMessage"))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
            Box(Modifier.weight(1f))
            Button(onClick = onSave, enabled = !state.saving, modifier = Modifier.heightIn(min = 48.dp).testTag("saveProgram")) {
                Text(if (state.saving) "Saving…" else "Save")
            }
        }
    }

    pickFor?.let { day ->
        AlertDialog(
            onDismissRequest = { pickFor = null },
            title = { Text("Add an exercise") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.available.isEmpty()) Text("No exercises available. Create one in My Content first.")
                    state.available.forEach { ex ->
                        TextButton(onClick = { onAddItem(day, ex); pickFor = null },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pick_${ex.id}")) {
                            Text("${ex.title} · ${if (ex.feedbackMode == FeedbackMode.LIVE) "live" else "timer"}", modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { pickFor = null }) { Text("Cancel") } }
        )
    }
}

/** A number with minus and plus buttons (48 dp targets), announced with its label. */
@Composable
internal fun Stepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    unit: String = "",
    step: Int = 1,
    tag: String,
    onChange: (Int) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag(tag)) {
        Text("$label ", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { onChange((value - step).coerceAtLeast(min)) }, enabled = value > min,
            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).semantics { contentDescription = "Less $label" }) { Text("−") }
        Text("$value${if (unit.isNotEmpty()) " $unit" else ""}", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { contentDescription = "$label $value $unit" })
        TextButton(onClick = { onChange((value + step).coerceAtMost(max)) }, enabled = value < max,
            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).semantics { contentDescription = "More $label" }) { Text("+") }
    }
}
