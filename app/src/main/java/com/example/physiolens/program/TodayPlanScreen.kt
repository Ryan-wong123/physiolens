package com.example.physiolens.program

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the plan screen can ask for. Plain lambdas so the screen can be tested without a ViewModel. */
class TodayPlanActions(
    val onStartExercise: (PlanItem) -> Unit,
    val onPause: () -> Unit,
    val onResume: () -> Unit,
    val onRestart: () -> Unit,
    val onStop: () -> Unit,
    val onChooseAnother: () -> Unit,
    val onShowUpdate: () -> Unit,
    val onClearMessage: () -> Unit
)

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())

/** "Tuesday 8 December". */
internal fun dayText(date: LocalDate): String = date.format(DAY_FORMAT)

/** "3 sets × 10 reps" with the hold and rest when the program sets them. */
internal fun targetText(item: ProgramItem): String = buildString {
    append(if (item.sets == 1) "1 set" else "${item.sets} sets")
    append(" × ")
    append(if (item.reps == 1) "1 rep" else "${item.reps} reps")
    if (item.holdSeconds > 0) append(", hold ${item.holdSeconds} s")
    if (item.restSeconds > 0) append(", rest ${item.restSeconds} s between sets")
}

/**
 * Today's plan (FR-032, SC-006): the exercises of the current training day with their targets and
 * how much is done. Progress is shown in words and a tick, not by colour alone. Missed days never
 * show a count of what was missed (FR-035).
 */
@Composable
fun TodayPlanScreen(
    state: ProgramHomeState,
    actions: TodayPlanActions,
    modifier: Modifier = Modifier
) {
    val enrollment = state.enrollment ?: return
    val plan = state.plan
    var confirmRestart by rememberSaveable { mutableStateOf(false) }
    var confirmStop by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("todayPlan"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Today", style = MaterialTheme.typography.headlineSmall)
        Text(enrollment.programTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("planProgramTitle"))
        if (plan != null && plan.weekNumber > 0) {
            Text(
                "Week ${plan.weekNumber} of ${maxOf(enrollment.durationWeeks, plan.weekCount)} · Day ${plan.dayNumber}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("planPosition")
            )
        }
        if (enrollment.isTherapistAssigned) {
            Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("assignedByCard")) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Assigned by ${enrollment.assignedByUsername?.let { "@$it" } ?: "your physiotherapist"}",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("assignedBy")
                    )
                    enrollment.therapistNote?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("therapistNote"))
                    }
                }
            }
        }
        Text("Stop and get help if you feel sharp or unusual pain.", style = MaterialTheme.typography.bodySmall)

        state.message?.let {
            Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("planMessage")) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = actions.onClearMessage, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
                }
            }
        }

        // FR-034: the person is told when the program's targets changed.
        if (state.update != null && enrollment.status == EnrollmentStatus.ACTIVE) {
            Card(Modifier.fillMaxWidth().testTag("planUpdateBanner")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your program was updated", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Some targets changed. Your plan stays as it is until you accept the new one.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = actions.onShowUpdate, modifier = Modifier.heightIn(min = 48.dp).testTag("planUpdateOpen")) {
                        Text("See what changed")
                    }
                }
            }
        }

        if (enrollment.status == EnrollmentStatus.PAUSED) {
            PausedCard(onResume = actions.onResume, busy = state.busy, canResume = !enrollment.isTherapistAssigned)
        } else if (plan != null) {
            PlanBody(plan, enrollment, state.busy, actions)
        }

        // A therapist's plan is changed by the therapist; the person ends it by ending the link.
        if (enrollment.isTherapistAssigned) {
            Text(
                "Your physiotherapist manages this plan. You can end the link under Profile, My therapist.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("therapistManaged")
            )
            return@Column
        }

        Text("Options", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        if (enrollment.status == EnrollmentStatus.ACTIVE && plan?.kind != PlanKind.FINISHED) {
            TextButton(onClick = actions.onPause, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("planPause")) {
                Text("Pause this program")
            }
        }
        TextButton(onClick = { confirmRestart = true }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("planRestart")) {
            Text("Start this program again")
        }
        TextButton(onClick = actions.onChooseAnother, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("planChoose")) {
            Text("Choose a different program")
        }
        TextButton(onClick = { confirmStop = true }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("planStop")) {
            Text("Stop this program")
        }
    }

    if (confirmRestart) {
        AlertDialog(
            onDismissRequest = { confirmRestart = false },
            title = { Text("Start again?") },
            text = { Text("You begin week 1, day 1 again from today. What you have done so far stays in your history.") },
            confirmButton = {
                TextButton(onClick = { confirmRestart = false; actions.onRestart() }, modifier = Modifier.testTag("planRestartConfirm")) { Text("Start again") }
            },
            dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("Cancel") } }
        )
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Stop this program?") },
            text = { Text("It leaves your Home screen. What you have done stays in your history, and you can choose a program again any time.") },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; actions.onStop() }, modifier = Modifier.testTag("planStopConfirm")) { Text("Stop program") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PausedCard(onResume: () -> Unit, busy: Boolean, canResume: Boolean = true) {
    Card(Modifier.fillMaxWidth().testTag("programPaused")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your program is paused", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (canResume) "Nothing is lost. Resume whenever you are ready and you carry on where you stopped."
                else "Your physiotherapist paused this plan. They will resume it when you are ready.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (canResume) Button(onClick = onResume, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("planResume")) { Text("Resume") }
        }
    }
}

@Composable
private fun PlanBody(plan: TodayPlan, enrollment: Enrollment, busy: Boolean, actions: TodayPlanActions) {
    when (plan.kind) {
        PlanKind.WORKOUT -> {
            if (plan.returningAfterBreak) {
                // FR-035: no shaming, no count of missed days.
                Card(Modifier.fillMaxWidth().testTag("planWelcomeBack")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Welcome back", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Pick up where you left off. Nothing is skipped and there is nothing to catch up on.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            plan.items.forEach { PlanItemCard(it, enrollment.titleOf(it.item.exerciseId), plan.dayComplete, actions) }
            if (plan.dayComplete) DayCompleteCard(plan)
        }
        PlanKind.REST -> Card(Modifier.fillMaxWidth().testTag("restDay")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Rest day", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Rest is part of recovery. Nothing is planned for today.", style = MaterialTheme.typography.bodyMedium)
                plan.next?.let { Text("Next: week ${it.weekNumber}, day ${it.dayNumber} on ${dayText(it.date)}", style = MaterialTheme.typography.bodyMedium) }
            }
        }
        PlanKind.NOT_STARTED -> Card(Modifier.fillMaxWidth().testTag("planNotStarted")) {
            Column(Modifier.padding(16.dp)) {
                Text("Your program starts on ${plan.startsOn?.let(::dayText).orEmpty()}.", style = MaterialTheme.typography.bodyLarge)
            }
        }
        PlanKind.FINISHED -> Card(Modifier.fillMaxWidth().testTag("programFinished")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Program complete", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("You did every training day of ${enrollment.programTitle}. Well done. Talk to your physiotherapist about what comes next, or choose another program.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = actions.onChooseAnother, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("finishedChoose")) { Text("Choose another program") }
            }
        }
        PlanKind.EMPTY -> Card(Modifier.fillMaxWidth().testTag("planEmpty")) {
            Column(Modifier.padding(16.dp)) {
                Text("This program has no exercises yet. Choose a different program.", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun PlanItemCard(item: PlanItem, title: String, dayComplete: Boolean, actions: TodayPlanActions) {
    val done = item.complete
    val progress = if (item.targetReps == 0) 0f else (item.repsDone.toFloat() / item.targetReps).coerceIn(0f, 1f)
    val status = when {
        done -> "Done: ${item.repsDone} of ${item.targetReps} reps"
        item.repsDone == 0 -> "Not started: ${item.targetReps} reps to do"
        else -> "${item.repsDone} of ${item.targetReps} reps done"
    }
    Card(Modifier.fillMaxWidth().testTag("planItem_${item.item.exerciseId}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (done) {
                    Icon(Icons.Filled.Check, contentDescription = "Done", modifier = Modifier.size(24.dp).testTag("itemDone_${item.item.exerciseId}"))
                }
            }
            Text(targetText(item.item), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = status }
            )
            Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("itemStatus_${item.item.exerciseId}"))
            if (done) {
                OutlinedButton(
                    onClick = { actions.onStartExercise(item) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("startExercise_${item.item.exerciseId}")
                ) { Text("Do it again") }
            } else {
                Button(
                    onClick = { actions.onStartExercise(item) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("startExercise_${item.item.exerciseId}")
                ) { Text(if (item.repsDone == 0) "Start" else "Continue") }
            }
        }
    }
}

@Composable
private fun DayCompleteCard(plan: TodayPlan) {
    Card(Modifier.fillMaxWidth().testTag("dayComplete")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(24.dp).padding(end = 8.dp))
                Text("Today is done", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (plan.programComplete) {
                Text("That was the last training day of the program. You finished it.", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text("Well done. Rest now.", style = MaterialTheme.typography.bodyMedium)
                plan.next?.let { Text("Next: week ${it.weekNumber}, day ${it.dayNumber} on ${dayText(it.date)}", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
