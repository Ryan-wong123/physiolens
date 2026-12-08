package com.example.physiolens.therapist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.program.Program

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/**
 * Assign a program to a linked patient (T089; FR-101): pick one of your published programs, adjust
 * sets, reps and rest days for this patient only, add a note and choose the start day. The
 * program itself is never changed.
 */
@Composable
fun AssignProgramScreen(
    state: AssignState,
    patientName: String,
    onBack: () -> Unit,
    onChoose: (Program) -> Unit,
    onBackToList: () -> Unit,
    onSets: (week: Int, day: Int, exerciseId: String, delta: Int) -> Unit,
    onReps: (week: Int, day: Int, exerciseId: String, delta: Int) -> Unit,
    onToggleRest: (week: Int, weekday: Int) -> Unit,
    onNote: (String) -> Unit,
    onStartOffset: (Int) -> Unit,
    onAssign: () -> Unit,
    onRetry: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("assignProgram"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(
            onClick = if (state.program == null) onBack else onBackToList,
            modifier = Modifier.heightIn(min = 48.dp).testTag("assignBack")
        ) { Text(if (state.program == null) "Back to $patientName" else "Choose a different program") }
        Text("Assign a program to $patientName", style = MaterialTheme.typography.headlineSmall)
        LinkMessage(state.message, onClearMessage)

        val program = state.program
        when {
            state.loading -> CircularProgressIndicator(Modifier.testTag("assignLoading"))
            state.loadFailed -> Column(Modifier.testTag("assignError"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your programs could not be loaded. Check your connection and try again.")
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
            }
            program == null -> {
                if (state.programs.isEmpty()) {
                    Text(
                        "You have no published programs. Publish a program in My Content first.",
                        modifier = Modifier.testTag("noPublishedPrograms")
                    )
                }
                state.programs.forEach { p ->
                    Card(
                        Modifier.fillMaxWidth().heightIn(min = 72.dp)
                            .clickable(role = Role.Button, onClickLabel = "Choose program") { onChoose(p) }
                            .testTag("assignProgram_${p.id}")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(p.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("${p.durationWeeks} ${if (p.durationWeeks == 1) "week" else "weeks"} · ${p.bodyArea.ifBlank { "any area" }}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            else -> Editor(state, program, onSets, onReps, onToggleRest, onNote, onStartOffset, onAssign)
        }
    }
}

@Composable
private fun Editor(
    state: AssignState,
    program: Program,
    onSets: (Int, Int, String, Int) -> Unit,
    onReps: (Int, Int, String, Int) -> Unit,
    onToggleRest: (Int, Int) -> Unit,
    onNote: (String) -> Unit,
    onStartOffset: (Int) -> Unit,
    onAssign: () -> Unit
) {
    Text(program.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("assignChosen"))
    Text(
        "Changes here apply to this patient only. Your program stays as you wrote it.",
        style = MaterialTheme.typography.bodySmall
    )
    program.weeks.forEachIndexed { w, week ->
        Card(Modifier.fillMaxWidth().testTag("assignWeek_$w")) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Week ${w + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val rest = state.restDays[w] ?: week.restDays.toSet()
                Text("Rest days", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WEEKDAYS.forEachIndexed { d, label ->
                        FilterChip(
                            selected = d in rest, onClick = { onToggleRest(w, d) },
                            label = { Text(label) }, modifier = Modifier.testTag("rest_${w}_$d")
                        )
                    }
                }
                week.days.forEachIndexed { d, day ->
                    day.items.forEach { item ->
                        val edit = state.editFor(w, d, item.exerciseId)
                        val sets = edit?.sets ?: item.sets
                        val reps = edit?.reps ?: item.reps
                        Column {
                            Text(state.titles[item.exerciseId] ?: "Exercise", style = MaterialTheme.typography.bodyLarge)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Stepper("Sets", sets, { onSets(w, d, item.exerciseId, -1) }, { onSets(w, d, item.exerciseId, 1) }, "sets_${w}_${d}_${item.exerciseId}")
                                Stepper("Reps", reps, { onReps(w, d, item.exerciseId, -1) }, { onReps(w, d, item.exerciseId, 1) }, "reps_${w}_${d}_${item.exerciseId}")
                            }
                        }
                    }
                }
            }
        }
    }

    OutlinedTextField(
        value = state.note, onValueChange = onNote,
        label = { Text("Note for the patient (optional)") },
        supportingText = { Text("${state.note.length}/500") },
        modifier = Modifier.fillMaxWidth().testTag("assignNote")
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Starts", style = MaterialTheme.typography.bodyLarge)
        FilterChip(selected = state.startOffsetDays == 0, onClick = { onStartOffset(0) }, label = { Text("Today") }, modifier = Modifier.testTag("startToday"))
        FilterChip(selected = state.startOffsetDays == 1, onClick = { onStartOffset(1) }, label = { Text("Tomorrow") }, modifier = Modifier.testTag("startTomorrow"))
    }
    Text(
        "Starting this program ends any other plan the patient has open. They are told their plan changed, without any health detail.",
        style = MaterialTheme.typography.bodySmall
    )
    Button(
        onClick = onAssign, enabled = !state.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("assignConfirm")
    ) { Text(if (state.busy) "Assigning…" else "Assign program") }
}

@Composable
private fun Stepper(label: String, value: Int, onMinus: () -> Unit, onPlus: () -> Unit, tag: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label:", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onMinus, modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_minus")) { Text("−") }
        Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("${tag}_value"))
        TextButton(onClick = onPlus, modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_plus")) { Text("+") }
    }
}
