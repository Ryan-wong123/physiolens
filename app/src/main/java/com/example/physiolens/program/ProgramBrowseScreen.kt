package com.example.physiolens.program

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.physiolens.core.AnimatedEmptyState
import com.example.physiolens.safety.BodyArea

/** "Knee" for the code the program stores ("KNEE"); unknown codes show nothing rather than the raw code. */
internal fun bodyAreaLabel(code: String): String = BodyArea.entries.firstOrNull { it.name == code }?.label.orEmpty()

/** "Knee · 6 weeks · 14 exercises". */
internal fun programFacts(p: Program): String = listOf(
    bodyAreaLabel(p.bodyArea),
    if (p.durationWeeks == 1) "1 week" else "${p.durationWeeks} weeks",
    p.items.map { it.exerciseId }.distinct().size.let { if (it == 1) "1 exercise" else "$it exercises" }
).filter { it.isNotBlank() }.joinToString(" · ")

/**
 * The choose-a-program list (FR-031, spec US2 scenario 1): each program says who it is for, how long
 * it runs and who wrote it. Programs are written by verified physiotherapists (FR-030).
 */
@Composable
fun ProgramBrowseScreen(
    state: ProgramHomeState,
    onOpen: (Program) -> Unit,
    onRetry: () -> Unit,
    /** Shown only when the person already has a program and may go back to it. */
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().testTag("programBrowse")) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Choose a program", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("programBrowseTitle"))
            Text(
                "Pick the one that fits your situation. If you are unsure, ask your doctor or physiotherapist first.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (onClose != null) {
                TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp).testTag("programBrowseClose")) {
                    Text("Back to my plan")
                }
            }
        }
        when {
            state.programsLoading -> Box(Modifier.fillMaxSize().testTag("programsLoading"), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.programsFailed -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).testTag("programsError"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Programs could not be loaded. Check your connection and try again.", style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp).testTag("programsRetry")) {
                    Text("Try again")
                }
            }
            state.programs.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp).testTag("programsEmpty"), contentAlignment = Alignment.Center) {
                AnimatedEmptyState(
                    icon = Icons.Outlined.FitnessCenter,
                    title = "No programs yet",
                    message = "No physiotherapist has published a program yet. You can still do single exercises from the Exercises tab."
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.programs, key = { it.id }) { p ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clickable(role = Role.Button, onClickLabel = "Open ${p.title}") { onOpen(p) }
                            .testTag("program_${p.id}")
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (p.targetAudience.isNotBlank()) Text(p.targetAudience, style = MaterialTheme.typography.bodyMedium)
                            Text(programFacts(p), style = MaterialTheme.typography.bodySmall)
                            // Constitution I: content carries its author.
                            if (p.authorUsername.isNotBlank()) {
                                Text("By ${p.authorUsername}, physiotherapist", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
