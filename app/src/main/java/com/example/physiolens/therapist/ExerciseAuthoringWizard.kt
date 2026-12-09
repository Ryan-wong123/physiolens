package com.example.physiolens.therapist

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.FeedbackMode
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.core.media.LocalVideoFrame

/** Readable names for the body-area values (data-model.md Recovery context.bodyAreas). */
fun bodyAreaLabel(value: String): String = when (value) {
    "KNEE" -> "Knee"
    "HIP" -> "Hip"
    "ANKLE_FOOT" -> "Ankle and foot"
    "SHOULDER" -> "Shoulder"
    "ELBOW_WRIST" -> "Elbow and wrist"
    "BACK" -> "Back"
    "NECK" -> "Neck"
    "OTHER" -> "Other"
    else -> value
}

internal fun countOf(n: Int, noun: String) = "$n $noun${if (n == 1) "" else "s"}"

private fun difficultyLabel(d: Int) = when (d) { 1 -> "Easy"; 2 -> "Moderate"; else -> "Hard" }

/**
 * T060 (FR-011, FR-091, FR-092): the exercise authoring wizard, adapted from the dance upload
 * wizard (same step flow, video picker, compression and frame preview). Client validation
 * mirrors data-model.md Exercise.title, .difficulty, .instructions, .commonMistakes,
 * .precautions and .visibility; the rules enforce the same limits on the server.
 */
@Composable
fun ExerciseAuthoringRoute(
    state: ExerciseEditorState,
    vm: ExerciseEditorViewModel,
    onReviewReference: (Exercise) -> Unit,
    onClose: () -> Unit
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) vm.pickVideo(uri)
    }
    ExerciseAuthoringWizard(
        state = state,
        onEdit = vm::edit,
        onStep = vm::goTo,
        onPickVideo = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
        onChangeNote = vm::setChangeNote,
        onSave = vm::save,
        onGenerate = { vm.generateReference(onReviewReference) },
        onReviewReference = { vm.reviewReference(onReviewReference) },
        onClose = onClose
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseAuthoringWizard(
    state: ExerciseEditorState,
    onEdit: (Exercise.() -> Exercise) -> Unit,
    onStep: (AuthoringStep) -> Unit,
    onPickVideo: () -> Unit,
    onChangeNote: (String) -> Unit,
    onSave: () -> Unit,
    onGenerate: () -> Unit,
    onReviewReference: () -> Unit,
    onClose: () -> Unit
) {
    val ex = state.exercise
    if (ex == null) {
        Box(Modifier.fillMaxSize().padding(24.dp)) {
            if (state.message != null) Text(state.message) else CircularProgressIndicator()
        }
        return
    }
    val steps = AuthoringStep.entries
    val index = steps.indexOf(state.step)
    Column(Modifier.fillMaxSize().testTag("exerciseWizard")) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (state.isNew) "New exercise" else "Edit exercise", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
            Text("Step ${index + 1} of ${steps.size}: ${state.step.title}", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("wizardStep"))
            LinearProgressIndicator(progress = { (index + 1f) / steps.size }, modifier = Modifier.fillMaxWidth())

            when (state.step) {
                AuthoringStep.BASICS -> {
                    LimitedField("Title", ex.title, Exercise.MAX_TITLE, "fieldTitle") { v -> onEdit { copy(title = v) } }
                    Text("Body area", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExerciseEditorViewModel.BODY_AREAS.forEach { area ->
                            FilterChip(
                                selected = ex.bodyArea == area,
                                onClick = { onEdit { copy(bodyArea = area) } },
                                label = { Text((if (ex.bodyArea == area) "✓ " else "") + bodyAreaLabel(area)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    LimitedField("Goal (for example: strength, mobility)", ex.goal, Exercise.MAX_GOAL, "fieldGoal") { v -> onEdit { copy(goal = v) } }
                    Text("Difficulty", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..3).forEach { d ->
                            FilterChip(
                                selected = ex.difficulty == d,
                                onClick = { onEdit { copy(difficulty = d) } },
                                label = { Text((if (ex.difficulty == d) "✓ " else "") + difficultyLabel(d)) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    LimitedField("Purpose: what it helps with", ex.purpose, Exercise.MAX_PURPOSE, "fieldPurpose", singleLine = false) { v ->
                        onEdit { copy(purpose = v) }
                    }
                }

                AuthoringStep.STEPS -> TextListEditor(
                    title = "Numbered steps", items = ex.instructions, max = Exercise.MAX_INSTRUCTIONS, numbered = true,
                    addLabel = "Add a step", tag = "steps"
                ) { list -> onEdit { copy(instructions = list) } }

                AuthoringStep.SAFETY -> {
                    TextListEditor(
                        title = "Common mistakes", items = ex.commonMistakes, max = Exercise.MAX_MISTAKES, numbered = false,
                        addLabel = "Add a mistake", tag = "mistakes"
                    ) { list -> onEdit { copy(commonMistakes = list) } }
                    TextListEditor(
                        title = "Precautions (at least one before publishing)", items = ex.precautions, max = Exercise.MAX_PRECAUTIONS,
                        numbered = false, addLabel = "Add a precaution", tag = "precautions"
                    ) { list -> onEdit { copy(precautions = list) } }
                    Text("Say who should not do this exercise and when to stop. Patients see these before every start.",
                        style = MaterialTheme.typography.bodySmall)
                }

                AuthoringStep.DEMO -> {
                    Text("Film yourself doing the exercise at a normal pace, side on, whole body in view. " +
                        "To set up live feedback, do the repetitions clearly and count them, you will enter the number later.", style = MaterialTheme.typography.bodyMedium)
                    val local = state.localDemo
                    when {
                        state.preparingVideo -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(); Text("Preparing the video…")
                        }
                        local != null -> LocalVideoFrame(videoUri = Uri.fromFile(local), frameMs = 1_000L,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        ex.demoVideoPath != null -> Text("A demo video is uploaded.", style = MaterialTheme.typography.bodyMedium)
                        else -> Text("No demo video yet.", style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(onClick = onPickVideo, enabled = !state.preparingVideo,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pickDemo")) {
                        Text(if (local == null && ex.demoVideoPath == null) "Choose demo video" else "Choose another video")
                    }
                    Text("Uploading a demo needs a verified account.", style = MaterialTheme.typography.bodySmall)
                    Text("Who can see it?", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = ex.visibility == Visibility.PRIVATE, onClick = { onEdit { copy(visibility = Visibility.PRIVATE) } },
                            label = { Text((if (ex.visibility == Visibility.PRIVATE) "✓ " else "") + "My patients only") },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("visibilityPrivate"))
                        FilterChip(selected = ex.visibility == Visibility.PUBLIC, onClick = { onEdit { copy(visibility = Visibility.PUBLIC) } },
                            label = { Text((if (ex.visibility == Visibility.PUBLIC) "✓ " else "") + "Everyone") },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("visibilityPublic"))
                    }
                    Text(
                        if (ex.visibility == Visibility.PUBLIC) "Published, it appears in every patient's exercise library."
                        else "Only patients you assign it to can see it.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                AuthoringStep.REVIEW -> {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(ex.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("${bodyAreaLabel(ex.bodyArea)} · ${difficultyLabel(ex.difficulty)} · ${countOf(ex.instructions.size, "step")} · " +
                                countOf(ex.precautions.size, "precaution"))
                            Text(if (ex.feedbackMode == FeedbackMode.LIVE) "Live feedback available" else "Timer only")
                            Text(if (ex.status == PublishStatus.PUBLISHED) "Published (version ${ex.version})" else "Draft")
                        }
                    }
                    val toPublish = ex.copy(demoVideoPath = ex.demoVideoPath ?: state.localDemo?.let { "pending" }).publishProblems()
                    if (toPublish.isNotEmpty()) {
                        Text("Before publishing:", style = MaterialTheme.typography.titleSmall)
                        toPublish.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    }
                    Text("Save here, then publish from My Content when everything is ready.", style = MaterialTheme.typography.bodyMedium)
                    if (state.wasPublished || state.askChangeNote) {
                        LimitedField("What changed (shown to patients)", state.changeNote, Exercise.MAX_CHANGE_NOTE, "fieldChangeNote",
                            singleLine = false, onChange = onChangeNote)
                    }
                    Text("Live feedback", style = MaterialTheme.typography.titleSmall)
                    Text("The app can analyse your demo on this phone and propose how repetitions are counted. " +
                        "Nothing is used for patients until you review and approve it.", style = MaterialTheme.typography.bodySmall)
                    val generateHint = when {
                        state.localDemo == null -> "Choose the demo video in step 4 on this phone first."
                        state.isNew -> "This saves the exercise as a private draft first. Nothing is published."
                        else -> null
                    }
                    generateHint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("generateHint")) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onGenerate, enabled = state.localDemo != null && !state.saving,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("generateReference")) { Text("Generate from demo") }
                        TextButton(onClick = onReviewReference, enabled = !state.saving, modifier = Modifier.heightIn(min = 48.dp)) { Text("Review") }
                    }
                }
            }

            state.message?.let {
                Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("wizardMessage"),
                    color = if (state.saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { if (index == 0) onClose() else onStep(steps[index - 1]) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (index == 0) "Close" else "Back")
            }
            Box(Modifier.weight(1f))
            OutlinedButton(onClick = onSave, enabled = !state.saving && !state.preparingVideo,
                modifier = Modifier.heightIn(min = 48.dp).testTag("saveExercise")) {
                Text(if (state.saving) "Saving…" else "Save")
            }
            if (index < steps.lastIndex) {
                Button(onClick = { onStep(steps[index + 1]) }, modifier = Modifier.heightIn(min = 48.dp).testTag("wizardNext")) { Text("Next") }
            }
        }
    }
}

@Composable
internal fun LimitedField(
    label: String,
    value: String,
    max: Int,
    tag: String,
    singleLine: Boolean = true,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(max)) },
        label = { Text(label) },
        supportingText = { Text("${value.length}/$max") },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}

/** Edits a short list of texts (steps, mistakes, precautions) with a fixed maximum. */
@Composable
internal fun TextListEditor(
    title: String,
    items: List<String>,
    max: Int,
    numbered: Boolean,
    addLabel: String,
    tag: String,
    onChange: (List<String>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag(tag)) {
        Text("$title (${items.size}/$max)", style = MaterialTheme.typography.titleSmall)
        items.forEachIndexed { i, text ->
            Row {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> onChange(items.toMutableList().also { it[i] = v.take(Exercise.MAX_STEP) }) },
                    label = { Text(if (numbered) "Step ${i + 1}" else "Item ${i + 1}") },
                    modifier = Modifier.weight(1f).testTag("${tag}_$i")
                )
                TextButton(onClick = { onChange(items.filterIndexed { j, _ -> j != i }) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Remove")
                }
            }
        }
        if (items.size < max) {
            OutlinedButton(onClick = { onChange(items + "") }, modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_add")) { Text(addLabel) }
        }
    }
}
