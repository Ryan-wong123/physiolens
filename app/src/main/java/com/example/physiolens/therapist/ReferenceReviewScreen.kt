package com.example.physiolens.therapist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.RepModel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private fun jointLabel(model: RepModel): String = jointName(model.primaryJoints)

/** "Left hip" for a chain whose middle joint is LEFT_HIP. */
internal fun jointName(joints: List<LandmarkName>): String = joints.getOrNull(1)?.name
    ?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Joint"

/**
 * T062 (FR-093, FR-014, SC-002): review of the generated reference. The therapist sees the
 * primary angle over the demo, drags the start and peak lines (or uses the sliders), watches the
 * rep preview, and approves only when the preview counts within 10
 * percent of their own count. Or they mark the exercise "timer only".
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ReferenceReviewScreen(
    exerciseTitle: String,
    state: ReferenceReviewState,
    onAdjust: (RepModel.() -> RepModel) -> Unit,
    onChooseJoint: (List<LandmarkName>) -> Unit,
    onChoosePerson: (String) -> Unit = {},
    onRuleCue: (String, String) -> Unit,
    onRuleRange: (String, Double, Double) -> Unit,
    onRemoveRule: (String) -> Unit,
    onHumanCount: (String) -> Unit,
    onCameraHint: (String) -> Unit,
    onApprove: () -> Unit,
    onTimerOnly: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).testTag("referenceReview"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Live feedback: $exerciseTitle", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })

        when (state.analysis) {
            AnalysisState.WAITING -> Text("No analysis yet. Open the exercise, choose its demo video and tap \"Generate from demo\".")
            AnalysisState.QUEUED -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("analysisQueued")) {
                CircularProgressIndicator(); Text("Waiting for the phone to start the analysis…")
            }
            AnalysisState.RUNNING -> Column(verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("analysisRunning")) {
                val p = state.progress
                Text(if (p == null) "Analysing the demo on this phone…" else "Analysing the demo on this phone: ${(p * 100).toInt()}%")
                if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            }
            AnalysisState.STALLED -> Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("analysisStalled")) {
                Text("The analysis has not moved for a while. Keep the app open, check that it is not restricted in the phone's battery settings, then try again.")
                Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("retryAnalysis")) { Text("Try again") }
            }
            AnalysisState.FAILED -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text((state.failure ?: "The demo could not be used.") + " The exercise can still be offered with a timer.",
                    modifier = Modifier.testTag("analysisProblem"))
                Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("retryAnalysis")) { Text("Try again") }
            }
            AnalysisState.UNUSABLE -> Text(
                (state.failure ?: "The demo could not be used.") + " The exercise can still be offered with a timer.",
                modifier = Modifier.testTag("analysisProblem")
            )
            AnalysisState.READY -> Unit
        }

        val model = state.model
        val proposal = state.proposal
        if (model != null && proposal != null) {
            if (state.peopleFound > 0) {
                Text(
                    when (state.peopleFound) {
                        1 -> "1 person found in the demo. If someone else is in the video, run \"Generate from demo\" again."
                        else -> "${state.peopleFound} people found in the demo."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("peopleFound")
                )
            }
            if (state.people.size > 1) PatientPicker(state.people, state.chosenPersonId, onChoosePerson)
            Text("Primary joint: ${jointLabel(model)} (${model.side.wire} side)", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("primaryJoint"))
            // T154: the therapist decides which joint counts repetitions.
            if (proposal.candidates.size > 1) {
                Text("Joint to count", style = MaterialTheme.typography.titleSmall)
                Text("Pick the joint the exercise is about. The largest movement is suggested first; it may be the arms " +
                    "helping rather than the joint being trained.", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    proposal.candidates.forEach { c ->
                        val selected = c.joints == model.primaryJoints
                        FilterChip(
                            selected = selected,
                            onClick = { onChooseJoint(c.joints) },
                            label = { Text((if (selected) "✓ " else "") + "${jointName(c.joints)} · moves ${c.rangeDeg.roundToInt()}° · counts ${c.previewReps}") },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("joint_${c.joints[1].name}")
                        )
                    }
                }
            }
            AngleChart(
                series = proposal.angleSeries,
                model = model,
                onDrag = onAdjust,
                modifier = Modifier.fillMaxWidth().height(220.dp).testTag("angleChart")
            )
            Text("Drag the solid line (start) or the dashed line (peak), or use the sliders.", style = MaterialTheme.typography.bodySmall)
            LabeledSlider("Start angle", model.startAngleDeg.roundToInt(), "°", 0f..180f) { v -> onAdjust { copy(startAngleDeg = v.toDouble()) } }
            LabeledSlider("Peak angle", model.peakAngleDeg.roundToInt(), "°", 0f..180f) { v -> onAdjust { copy(peakAngleDeg = v.toDouble()) } }
            LabeledSlider("Tolerance", model.toleranceDeg.roundToInt(), "°", 1f..45f) { v -> onAdjust { copy(toleranceDeg = v.toDouble()) } }
            LabeledSlider("Hold at the peak", (model.holdMs / 100.0).roundToInt() / 10.0, " s", 0f..10f, decimals = true) { v ->
                onAdjust { copy(holdMs = (v * 1000).roundToLong()) }
            }
            LabeledSlider("Shortest repetition", (model.minRepDurationMs / 100.0).roundToInt() / 10.0, " s", 0f..5f, decimals = true) { v ->
                onAdjust { copy(minRepDurationMs = (v * 1000).roundToLong()) }
            }

            // T154: proposed form checks can be edited or removed before approval.
            Text("Form checks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            if (state.rules.isEmpty()) {
                Text("No form checks. Live feedback will count repetitions only.", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("noRules"))
            }
            state.rules.forEach { rule ->
                Card(Modifier.fillMaxWidth().testTag("rule_${rule.id}")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Watches the ${jointName(rule.joints).lowercase()} angle: " +
                            "${rule.minDeg.roundToInt()}° to ${rule.maxDeg.roundToInt()}° during each repetition",
                            style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            value = rule.cue,
                            onValueChange = { onRuleCue(rule.id, it) },
                            label = { Text("Cue the patient hears") },
                            supportingText = { Text("${rule.cue.length}/60") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("ruleCue_${rule.id}")
                        )
                        RangeSlider(
                            value = rule.minDeg.toFloat()..rule.maxDeg.toFloat(),
                            onValueChange = { r -> onRuleRange(rule.id, r.start.toDouble(), r.endInclusive.toDouble()) },
                            valueRange = 0f..180f,
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = "Allowed range ${rule.minDeg.roundToInt()} to ${rule.maxDeg.roundToInt()} degrees"
                            }
                        )
                        TextButton(onClick = { onRemoveRule(rule.id) }, modifier = Modifier.heightIn(min = 48.dp).testTag("removeRule_${rule.id}")) {
                            Text("Remove this check")
                        }
                    }
                }
            }
            state.ruleProblems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Rep preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("With these settings the app counts ${state.previewReps} repetitions in your demo.",
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("previewReps"))
                    OutlinedTextField(
                        value = state.humanCount,
                        onValueChange = onHumanCount,
                        label = { Text("How many repetitions did you do?") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("humanCount")
                    )
                    val human = state.humanCountValue
                    val verdict = when {
                        human == null -> "Count the repetitions in your demo yourself and enter the number."
                        human < RepCountCheck.MIN_HUMAN_REPS -> "Enter how many repetitions you did (at least ${RepCountCheck.MIN_HUMAN_REPS})."
                        state.canApprove -> "The count is within 10% of yours. You can approve."
                        else -> "The count is more than 10% away from yours" +
                            (if (human < 10) " (with fewer than 10 repetitions the counts must match exactly)" else "") +
                            ". Adjust the lines or use a timer."
                    }
                    Text(verdict, modifier = Modifier.testTag("approvalVerdict"))
                }
            }
            OutlinedTextField(
                value = state.cameraHint,
                onValueChange = onCameraHint,
                label = { Text("Camera tip for patients (optional)") },
                placeholder = { Text("Phone at hip height, about two metres away, side on") },
                modifier = Modifier.fillMaxWidth()
            )
            state.approveBlocker?.let {
                Text(
                    "Can't approve yet: $it",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("approveBlocked")
                )
            }
            Button(onClick = onApprove, enabled = state.canApprove,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("approveReference")) {
                Text(if (state.saving) "Saving…" else "Approve live feedback")
            }
        }

        OutlinedButton(onClick = onTimerOnly, enabled = !state.saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("timerOnly")) { Text("Use timer only") }
        state.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (state.done) Text("Saved.", modifier = Modifier.testTag("reviewSaved"))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Number,
    unit: String,
    range: ClosedFloatingPointRange<Float>,
    decimals: Boolean = false,
    onChange: (Float) -> Unit
) {
    val shown = if (decimals) "%.1f".format(value.toDouble()) else value.toInt().toString()
    Column {
        Text("$label: $shown$unit", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value.toFloat().coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label, $shown$unit" }
        )
    }
}

/** The primary angle over the demo with the start and peak thresholds and their tolerance bands. */
@Composable
private fun AngleChart(
    series: List<AnglePoint>,
    model: RepModel,
    onDrag: (RepModel.() -> RepModel) -> Unit,
    modifier: Modifier
) {
    val signal = MaterialTheme.colorScheme.onSurface
    val startColor = MaterialTheme.colorScheme.primary
    val peakColor = MaterialTheme.colorScheme.tertiary
    val band = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val currentModel by rememberUpdatedState(model)
    var dragging by remember { mutableStateOf<Boolean?>(null) } // true = start line, false = peak line

    val t0 = series.firstOrNull()?.tMs ?: 0L
    val t1 = (series.lastOrNull()?.tMs ?: 1L).coerceAtLeast(t0 + 1)
    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = "Angle chart. Start ${model.startAngleDeg.roundToInt()} degrees, peak ${model.peakAngleDeg.roundToInt()} degrees."
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        val angle = 180.0 * (1 - offset.y / size.height)
                        dragging = abs(angle - currentModel.startAngleDeg) <= abs(angle - currentModel.peakAngleDeg)
                    },
                    onDragEnd = { dragging = null },
                    onDragCancel = { dragging = null },
                    onVerticalDrag = { change, _ ->
                        val angle = (180.0 * (1 - change.position.y / size.height)).coerceIn(0.0, 180.0)
                        when (dragging) {
                            true -> onDrag { copy(startAngleDeg = angle) }
                            false -> onDrag { copy(peakAngleDeg = angle) }
                            null -> Unit
                        }
                    }
                )
            }
    ) {
        fun y(angle: Double) = (size.height * (1 - angle / 180.0)).toFloat()
        fun x(t: Long) = size.width * (t - t0).toFloat() / (t1 - t0).toFloat()
        for ((center, color) in listOf(model.startAngleDeg to startColor, model.peakAngleDeg to peakColor)) {
            val top = y(center + model.toleranceDeg)
            val bottom = y(center - model.toleranceDeg)
            drawRect(band, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(size.width, bottom - top))
        }
        if (series.size > 1) {
            val path = Path().apply {
                moveTo(x(series[0].tMs), y(series[0].angleDeg))
                series.drop(1).forEach { lineTo(x(it.tMs), y(it.angleDeg)) }
            }
            drawPath(path, signal, style = Stroke(width = 2.dp.toPx()))
        }
        drawLine(startColor, Offset(0f, y(model.startAngleDeg)), Offset(size.width, y(model.startAngleDeg)), strokeWidth = 3.dp.toPx())
        drawLine(peakColor, Offset(0f, y(model.peakAngleDeg)), Offset(size.width, y(model.peakAngleDeg)), strokeWidth = 3.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
        drawRect(Color.Gray.copy(alpha = 0.4f), style = Stroke(width = 1.dp.toPx()))
    }
}

/** More than one person was found in the demo: the therapist picks the patient; anyone else (a helper) is ignored. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PatientPicker(people: List<DemoPerson>, chosenId: String?, onChoose: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("demoPeople")) {
        Text("Who is the patient?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(
            "More than one person was found in the demo. Pick the person doing the exercise. " +
                "The others, for example someone helping, are ignored. The counting and form rules below come from the person you pick.",
            style = MaterialTheme.typography.bodySmall
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            people.forEach { person ->
                val selected = person.trackId == chosenId
                Column(
                    modifier = Modifier
                        .width(112.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(
                            if (selected) 3.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                        )
                        .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = { onChoose(person.trackId) })
                        .padding(8.dp)
                        .testTag("personCard_${person.trackId}"),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(96.dp).background(Color(0xFF2B2F3A), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))) {
                        if (person.figure.isNotEmpty()) {
                            com.example.physiolens.exercise.PoseSkeletonOverlay(
                                overlay = com.example.physiolens.exercise.PoseOverlay(person.figure, aspect = 1f),
                                mirror = false
                            )
                        }
                    }
                    Text(person.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text("${person.secondsInView} s in view", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (selected) "Patient" else "Tap to choose",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
