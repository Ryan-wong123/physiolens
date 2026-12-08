package com.example.physiolens.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.physiolens.progress.PainLogRecord.Companion.MAX_NOTE_LENGTH

/**
 * Logs a 0-10 pain level with an optional note (T095, FR-040). Used both as the skippable
 * post-session prompt (right after [com.example.physiolens.exercise.SessionSummaryScreen]) and
 * as manual logging from the Progress screen; [sessionId] is set only in the first case.
 * No diagnostic wording anywhere here (constitution I): this just records a number the person chose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PainLogSheet(
    sessionId: String?,
    onSave: (level: Int, note: String?) -> Unit,
    onSkip: () -> Unit
) {
    var level by rememberSaveable { mutableFloatStateOf(0f) }
    var note by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onSkip, modifier = Modifier.testTag("painLogSheet")) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                if (sessionId != null) "How is your pain after that session?" else "Log your pain",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                "${level.toInt()} / 10",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.testTag("painLevelValue")
            )
            Slider(
                value = level,
                onValueChange = { level = it },
                valueRange = 0f..10f,
                steps = 9,
                modifier = Modifier.fillMaxWidth().testTag("painLevelSlider")
            )
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= MAX_NOTE_LENGTH) note = it },
                label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth().testTag("painNoteField")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextButton(
                    onClick = onSkip,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("painLogSkip")
                ) { Text("Skip") }
                Button(
                    onClick = { onSave(level.toInt(), note.takeIf { it.isNotBlank() }) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("painLogSave")
                ) { Text("Save") }
            }
        }
    }
}
