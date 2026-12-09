package com.example.physiolens.therapist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.exercise.SessionResult
import com.example.physiolens.exercise.SessionResultView
import kotlin.math.roundToInt

/**
 * One linked patient (T088; FR-102, FR-105): the plan the therapist assigned and the summary,
 * limited to the categories this patient agreed to share. A category that is off is left out.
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
    modifier: Modifier = Modifier,
    /** Spec 002 US2: the AI progress note. */
    onDraftNote: () -> Unit = {},
    onEditNote: (String) -> Unit = {},
    onCloseNote: () -> Unit = {}
) {
    val link = state.selected ?: return
    val name = link.patientUsername ?: "Patient"
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("patientDetail"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("patientBack")) { Text("Back to patients") }
        Text(name, style = MaterialTheme.typography.headlineSmall)
        LinkMessage(state.message, onClearMessage)

        AssignmentCard(link, state.busy, onAssign, onSaveNote, onSetStatus)

        when {
            !link.shared.any -> Text("This patient is not sharing anything with you yet.", modifier = Modifier.testTag("nothingShared"))
            state.summaryLoading -> CircularProgressIndicator(Modifier.testTag("summaryLoading"))
            state.summaryFailed -> Column(Modifier.testTag("summaryError"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The summary could not be loaded. Check your connection and try again.")
                OutlinedButton(onClick = onRetrySummary, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
            }
            state.summary == null -> Text("Nothing to show yet. It appears after the patient's next session.", modifier = Modifier.testTag("summaryEmpty"))
            else -> SummaryBody(link.shared, state.summary, titles)
        }

        ProgressNoteCard(link, state.note, onDraftNote)

        OutlinedButton(
            onClick = onAskEnd, enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("endPatientLink")
        ) { Text("End link with this patient") }
    }

    if (state.note.open) ProgressNoteSheet(state.note, onEditNote, onCloseNote)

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
    var viewing by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("summaryBody")) {
        if (shared.adherence) {
            Section("Adherence, last 30 days", "summaryAdherence") {
                val a = s.adherence
                if (a == null) Text("No data yet.") else {
                    val fraction = if (a.plannedDays > 0) (a.completedDays.toFloat() / a.plannedDays).coerceIn(0f, 1f) else 0f
                    Text("Completed ${a.completedDays} of ${a.plannedDays} planned days")
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).testTag("adherenceBar")
                            .semantics { contentDescription = "${(fraction * 100).roundToInt()} percent of planned days completed" }
                    )
                    Text("Current streak: ${a.streak} ${if (a.streak == 1) "day" else "days"}")
                }
            }
        }
        if (shared.painTrend) {
            Section("Pain trend", "summaryPain") {
                val p = s.painTrend.orEmpty()
                if (p.isEmpty()) Text("No pain reports in the last 30 days.")
                else TrendChart(
                    p.takeLast(30).map { TrendPoint(it.date, it.level.toDouble()) },
                    TrendChartSpec(10.0, listOf("10", "5", "0")) { "${it.roundToInt()} out of 10" },
                    Color(0xFFB04AD8), "painChart"
                )
            }
        }
        if (shared.formQuality) {
            Section("Form quality", "summaryForm") {
                val f = s.formQuality.orEmpty()
                if (f.isEmpty()) Text("No sessions with counted reps yet.")
                else TrendChart(
                    f.takeLast(30).map { TrendPoint(it.date, it.goodRepRate) },
                    TrendChartSpec(1.0, listOf("100%", "50%", "0%")) { "${(it * 100).roundToInt()}% of reps with good form" },
                    Color(0xFF4CC38A), "formChart"
                )
            }
        }
        if (shared.sessionHistory) {
            Section("Recent sessions", "summarySessions") {
                val r = s.recentSessions.orEmpty()
                if (r.isEmpty()) Text("No sessions in the last 30 days.")
                r.take(15).forEachIndexed { i, row ->
                    TextButton(
                        onClick = { viewing = i },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("session_$i")
                    ) {
                        Text(sessionLine(row, titles), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                    }
                }
            }
        }
    }
    s.recentSessions?.take(15)?.getOrNull(viewing ?: -1)?.let { row ->
        Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize().testTag("sessionDetail")) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SessionResultView(row.toResult(titles[row.exerciseId] ?: "Exercise"))
                    Button(onClick = { viewing = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("sessionDetailClose")) { Text("Close") }
                }
            }
        }
    }
}

/** When a session was done, in the patient's own time: "8 Dec, 14:30" (the time is missing in a summary made before it was included). */
internal fun whenText(row: SessionRow): String = listOfNotNull(shortDate(row.date), row.time).joinToString(", ")

/** One line of the recent sessions: when it was done and the exercise's name. */
internal fun sessionLine(row: SessionRow, titles: Map<String, String>): String =
    "${whenText(row)}: ${titles[row.exerciseId] ?: "Exercise"}"

/** The shared row in the same summary view the patient sees; no pain or note is part of it. */
private fun SessionRow.toResult(title: String) = SessionResult(
    title = title, whenLabel = whenText(this), mode = SessionMode.fromWire(mode), repsTotal = repsTotal, repsGood = repsGood,
    durationMs = durationSec?.let { it * 1000L }, romDegrees = romDegrees,
    extraNote = if (mode == null) "Time and range of motion appear after the patient's next session." else null,
    timeline = com.example.physiolens.exercise.SessionTimeline(segments.orEmpty(), cues.orEmpty()),
    pain = com.example.physiolens.exercise.TimelineBuilder.painMarks(
        com.example.physiolens.exercise.SessionTimeline(segments.orEmpty(), cues.orEmpty()), pain.orEmpty()
    )
)

@Composable
private fun Section(title: String, tag: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/**
 * "Draft progress note" (spec 002 FR-020, FR-026): offered only for a patient who shares something
 * and allows AI-assisted notes; otherwise it says why.
 */
@Composable
private fun ProgressNoteCard(link: TherapistLink, note: ProgressNoteUi, onDraft: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("progressNoteCard")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Progress note", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() })
            when {
                !link.aiNotesAllowed -> Text(CopilotMessages.AI_NOT_ALLOWED, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("noteNotAllowed"))
                !link.shared.any -> Text(CopilotMessages.NOTHING_SHARED, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("noteNothingShared"))
                else -> {
                    Text(
                        "Drafts a note on the last 30 days from what this patient shares. Check it before you use it; it is not saved.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = onDraft, enabled = !note.drafting,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("draftNote")
                    ) {
                        if (note.drafting) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.heightIn(max = 20.dp), strokeWidth = 2.dp)
                                Text("Drafting…")
                            }
                        } else Text("Draft progress note")
                    }
                }
            }
            note.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("noteError"))
            }
        }
    }
}

/** The drafted note: labelled, editable, copy and share; closing discards it (FR-023, FR-025, FR-036). */
@Composable
private fun ProgressNoteSheet(note: ProgressNoteUi, onEdit: (String) -> Unit, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.testTag("noteSheet"),
        title = { Text("Progress note") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI draft – check before use", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.testTag("noteAiLabel"))
                Text(
                    "Covers ${note.covered.joinToString(", ") { it.label }}, " +
                        "${ProgressNoteDraft.noteDate(note.from)} to ${ProgressNoteDraft.noteDate(note.to)}.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("noteCovers")
                )
                note.withheldMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("noteWithheld"))
                }
                OutlinedTextField(
                    value = note.text, onValueChange = onEdit, label = { Text("Note") }, minLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag("noteText")
                )
                Text("This note is not saved. Copy or share it before you close.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { clipboard.setText(AnnotatedString(note.text)) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("noteCopy")) { Text("Copy") }
                TextButton(
                    onClick = {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, note.text)
                        runCatching {
                            context.startActivity(
                                android.content.Intent.createChooser(send, "Share progress note")
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("noteShare")
                ) { Text("Share") }
            }
        },
        dismissButton = {
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp).testTag("noteClose")) { Text("Close") }
        }
    )
}
