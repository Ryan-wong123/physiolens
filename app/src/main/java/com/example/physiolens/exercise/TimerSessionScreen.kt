package com.example.physiolens.exercise

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.safety.ImInPainButton
import com.example.physiolens.safety.PainOutcome
import com.example.physiolens.safety.PainStopFlow
import com.example.physiolens.safety.PainStopHost
import kotlinx.coroutines.delay

/**
 * Timer-only mode and manual log (FR-026, T044): used for "timer only" exercises, when the camera
 * is refused, or when live feedback cannot run. The user counts reps with large buttons (or types
 * them in afterwards). Nothing here claims good form: there was no camera to check it.
 */
@Composable
fun TimerSessionScreen(
    vm: TimerSessionViewModel,
    uid: String,
    exercise: Exercise,
    /** Why the timer is shown instead of the camera, if it is not a timer-only exercise. */
    reason: String?,
    onSaved: (SavedSession) -> Unit,
    onClose: () -> Unit,
    /** The program enrollment this session belongs to, when it was started from today's plan. */
    enrollmentId: String? = null
) {
    val saved by vm.saved.collectAsStateWithLifecycle()
    LaunchedEffect(saved) { saved?.let(onSaved) }

    var manual by rememberSaveable { mutableStateOf(false) }
    val session = remember { TimerSession() }
    val wallStart = remember { System.currentTimeMillis() }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var reps by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    val painFlow = remember { PainStopFlow() }

    LaunchedEffect(running) {
        while (running) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
        now = SystemClock.elapsedRealtime()
    }
    BackHandler(enabled = session.started && !manual) {
        session.pause(SystemClock.elapsedRealtime())
        running = false
        onClose()
    }

    Surface(modifier = Modifier.fillMaxSize().testTag("timerSession")) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(exercise.title, style = MaterialTheme.typography.headlineSmall)
            reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("timerReason")) }
            TabRow(selectedTabIndex = if (manual) 1 else 0) {
                Tab(selected = !manual, onClick = { manual = false }, text = { Text("Timer") }, modifier = Modifier.testTag("tabTimer"))
                Tab(selected = manual, onClick = {
                    session.pause(SystemClock.elapsedRealtime()); running = false; manual = true
                }, text = { Text("Log afterwards") }, modifier = Modifier.testTag("tabManual"))
            }
            if (!manual) {
                Text(
                    TimerSession.format(session.elapsedMs(now)),
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).testTag("timerClock")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    FilledTonalIconButton(
                        onClick = { session.removeRep(); reps = session.reps },
                        modifier = Modifier.size(64.dp).testTag("repMinus").semantics { contentDescription = "One rep fewer" }
                    ) { Icon(Icons.Filled.Remove, contentDescription = null) }
                    Text(
                        "$reps",
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("timerReps").semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = "$reps reps"
                        }
                    )
                    FilledTonalIconButton(
                        onClick = { session.addRep(); reps = session.reps },
                        modifier = Modifier.size(64.dp).testTag("repPlus").semantics { contentDescription = "One rep more" }
                    ) { Icon(Icons.Filled.Add, contentDescription = null) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (running) {
                        OutlinedButton(
                            onClick = { session.pause(SystemClock.elapsedRealtime()); running = false },
                            modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("timerPause")
                        ) { Text("Pause") }
                    } else {
                        Button(
                            onClick = { session.start(SystemClock.elapsedRealtime()); running = true },
                            modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("timerStart")
                        ) { Text(if (session.started) "Resume" else "Start") }
                    }
                    Button(
                        onClick = {
                            running = false
                            vm.save(session.toRecord(uid, exercise, wallStart, SystemClock.elapsedRealtime(), enrollmentId))
                        },
                        enabled = session.started,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("timerFinish")
                    ) { Text("Finish") }
                }
                ImInPainButton(
                    onClick = {
                        session.pause(SystemClock.elapsedRealtime()); running = false
                        painFlow.report()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                ManualLogForm(onSave = { r, minutes, pain ->
                    vm.save(TimerSession.manualRecord(uid, exercise, r, minutes, System.currentTimeMillis(), pain, enrollmentId))
                })
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Back") }
        }
    }

    PainStopHost(flow = painFlow) { finished ->
        session.recordPain(finished.level)
        painFlow.clear()
        when (finished.outcome) {
            PainOutcome.STOP -> vm.save(
                session.toRecord(uid, exercise, wallStart, SystemClock.elapsedRealtime(), enrollmentId),
                endedByPain = true
            )
            PainOutcome.CONTINUE -> { session.start(SystemClock.elapsedRealtime()); running = true }
            PainOutcome.REST -> Unit // stays paused; "Resume" continues
        }
    }
}

@Composable
private fun ManualLogForm(onSave: (reps: Int, minutes: Int, pain: Int?) -> Unit) {
    var repsText by rememberSaveable { mutableStateOf("") }
    var minutesText by rememberSaveable { mutableStateOf("") }
    var painText by rememberSaveable { mutableStateOf("") }
    val reps = repsText.toIntOrNull()
    val minutes = minutesText.toIntOrNull()
    val pain = painText.toIntOrNull()
    val valid = reps != null && reps in 0..ExerciseSessionRecord.MAX_REPS &&
        minutes != null && minutes in 1..360 && (painText.isBlank() || (pain != null && pain in 0..10))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Log a session you did without the camera.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = repsText, onValueChange = { repsText = it.filter(Char::isDigit).take(3) },
            label = { Text("Reps done") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("manualReps")
        )
        OutlinedTextField(
            value = minutesText, onValueChange = { minutesText = it.filter(Char::isDigit).take(3) },
            label = { Text("Minutes") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("manualMinutes")
        )
        OutlinedTextField(
            value = painText, onValueChange = { painText = it.filter(Char::isDigit).take(2) },
            label = { Text("Pain 0-10 (optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("manualPain")
        )
        Button(
            onClick = { if (valid) onSave(reps!!, minutes!!, pain) },
            enabled = valid,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("manualSave")
        ) { Text("Save") }
    }
}
