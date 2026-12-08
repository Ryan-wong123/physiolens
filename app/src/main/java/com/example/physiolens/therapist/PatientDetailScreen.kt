package com.example.physiolens.therapist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * One linked patient (T088; FR-102, FR-105): the plan the therapist assigned and the summary,
 * limited to the categories this patient agreed to share. A category that is off is said to be
 * off, never shown empty as if there were nothing to report.
 */
@Composable
fun PatientDetailScreen(
    state: MyPatientsState,
    titles: Map<String, String>,
    onBack: () -> Unit,
    onAssign: () -> Unit,
    onSaveNote: (String) -> Unit,
    onSetStatus: (String) -> Unit,
    onAskEnd: () -> Unit,
    onCancelEnd: () -> Unit,
    onEnd: () -> Unit,
    onRetrySummary: () -> Unit,
    onClearMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val link = state.selected ?: return
    val name = link.patientUsername?.let { "@$it" } ?: "Patient"
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("patientDetail"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("patientBack")) { Text("Back to patients") }
        Text(name, style = MaterialTheme.typography.headlineSmall)
        LinkMessage(state.message, onClearMessage)

        AssignmentCard(link, state.busy, onAssign, onSaveNote, onSetStatus)

        Text("What $name shares", style = MaterialTheme.typography.titleMedium)
        Text(
            "You see only the categories this patient chose to share. Nothing else about them is available to you.",
            style = MaterialTheme.typography.bodySmall
        )
        ShareCategory.entries.forEach { c ->
            Text(
                "${c.label}: ${if (link.shared[c]) "shared" else "not shared"}",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("sharing_${c.wire}")
            )
        }
        Text(
            if (link.alertsOptIn) "Severe pain alerts: on" else "Severe pain alerts: off",
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("sharing_alerts")
        )

        when {
            !link.shared.any -> Unit
            state.summaryLoading -> CircularProgressIndicator(Modifier.testTag("summaryLoading"))
            state.summaryFailed -> Column(Modifier.testTag("summaryError"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The summary could not be loaded. Check your connection and try again.")
                OutlinedButton(onClick = onRetrySummary, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
            }
            state.summary == null -> Text("Nothing to show yet. It appears after the patient's next session.", modifier = Modifier.testTag("summaryEmpty"))
            else -> SummaryBody(link.shared, state.summary, titles)
        }

        OutlinedButton(
            onClick = onAskEnd, enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("endPatientLink")
        ) { Text("End link with this patient") }
    }

    if (state.confirmEnd) {
        AlertDialog(
            onDismissRequest = onCancelEnd,
            title = { Text("End this link?") },
            text = { Text("You will stop seeing $name's data straight away. Programs you assigned stay with the patient.") },
            confirmButton = { TextButton(onClick = onEnd, modifier = Modifier.testTag("confirmEndPatientLink")) { Text("End link") } },
            dismissButton = { TextButton(onClick = onCancelEnd) { Text("Keep link") } }
        )
    }
}

@Composable
private fun AssignmentCard(
    link: TherapistLink,
    busy: Boolean,
    onAssign: () -> Unit,
    onSaveNote: (String) -> Unit,
    onSetStatus: (String) -> Unit
) {
    val a = link.assignment?.takeIf { it.isOpen }
    var note by remember(a?.enrollmentId, a?.assignmentVersion) { mutableStateOf(a?.note.orEmpty()) }
    Card(Modifier.fillMaxWidth().testTag("assignmentCard")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (a == null) {
                Text("No program assigned", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("noAssignment"))
            } else {
                Text("Plan: ${a.programTitle}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("assignmentTitle"))
                Text(
                    "Started ${shortDate(a.startDate)} · ${if (a.status == "paused") "paused" else "active"}",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("assignmentStatus")
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it.take(500) },
                    label = { Text("Note for the patient") },
                    supportingText = { Text("${note.length}/500. The patient sees this note.") },
                    modifier = Modifier.fillMaxWidth().testTag("assignmentNote")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onSaveNote(note) }, enabled = !busy && note.trim() != a.note.orEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("saveAssignmentNote")
                    ) { Text("Save note") }
                    OutlinedButton(
                        onClick = { onSetStatus(if (a.status == "paused") "active" else "paused") }, enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("toggleAssignmentPause")
                    ) { Text(if (a.status == "paused") "Resume" else "Pause") }
                    OutlinedButton(
                        onClick = { onSetStatus("ended") }, enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("endAssignment")
                    ) { Text("End plan") }
                }
            }
            Button(
                onClick = onAssign, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("assignButton")
            ) { Text(if (a == null) "Assign a program" else "Assign a different program") }
        }
    }
}

@Composable
private fun SummaryBody(shared: SharedCategories, s: PatientSummary, titles: Map<String, String>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("summaryBody")) {
        if (shared.adherence) {
            Section("Adherence, last 30 days", "summaryAdherence") {
                val a = s.adherence
                if (a == null) Text("No data yet.") else {
                    Text("Completed ${a.completedDays} of ${a.plannedDays} planned days")
                    Text("Current streak: ${a.streak} ${if (a.streak == 1) "day" else "days"}")
                }
            }
        }
        if (shared.painTrend) {
            Section("Pain trend", "summaryPain") {
                val p = s.painTrend.orEmpty()
                if (p.isEmpty()) Text("No pain reports in the last 30 days.")
                p.takeLast(10).forEach { Text("${shortDate(it.date)}: ${it.level} out of 10") }
            }
        }
        if (shared.formQuality) {
            Section("Form quality", "summaryForm") {
                val f = s.formQuality.orEmpty()
                if (f.isEmpty()) Text("No sessions with counted reps yet.")
                f.takeLast(10).forEach { Text("${shortDate(it.date)}: ${(it.goodRepRate * 100).roundToInt()}% of reps with good form") }
            }
        }
        if (shared.sessionHistory) {
            Section("Recent sessions", "summarySessions") {
                val r = s.recentSessions.orEmpty()
                if (r.isEmpty()) Text("No sessions in the last 30 days.")
                r.take(15).forEach {
                    Text("${shortDate(it.date)}: ${titles[it.exerciseId] ?: "Exercise"}, ${it.repsGood} of ${it.repsTotal} reps with good form")
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, tag: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
