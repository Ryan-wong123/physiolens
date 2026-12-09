package com.example.physiolens.core.routes

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.physiolens.core.database.LegacyDanceNotice
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Holds [LegacyDanceNotice] for the screen (T153). */
@HiltViewModel
class LegacyDanceNoticeViewModel @Inject constructor(
    private val notice: LegacyDanceNotice
) : ViewModel() {
    /** Unsynced dance sessions discarded by the v8 database update and not yet told about. */
    val discarded: StateFlow<Int> = notice.discarded

    /** The person pressed OK: never show the notice again. */
    fun dismiss() = notice.markShown()
}

/**
 * Shows the one-time notice when the v8 database update discarded unsynced dance
 * sessions (T153, research R15). The migration runs when the database is first
 * opened, which can be after this is on screen, so the count is observed.
 */
@Composable
fun LegacyDanceNoticeHost(vm: LegacyDanceNoticeViewModel = hiltViewModel()) {
    val discarded by vm.discarded.collectAsStateWithLifecycle()
    if (discarded > 0) LegacyDanceNoticeDialog(discarded = discarded, onOk = vm::dismiss)
}

/** The notice itself. Only OK closes it, so it is not lost to a stray tap. */
@Composable
fun LegacyDanceNoticeDialog(discarded: Int, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.testTag("legacyDanceNotice"),
        title = { Text(LegacyDanceNoticeCopy.TITLE) },
        text = { Text(LegacyDanceNoticeCopy.body(discarded)) },
        confirmButton = {
            TextButton(onClick = onOk, modifier = Modifier.testTag("legacyDanceNoticeOk")) { Text("OK") }
        }
    )
}

/** Wording of the notice, shared with its tests. */
object LegacyDanceNoticeCopy {
    const val TITLE = "Old dance sessions removed"

    fun body(discarded: Int): String {
        val what = if (discarded == 1) {
            "1 dance practice session saved on this phone hadn't been uploaded yet, so it was"
        } else {
            "$discarded dance practice sessions saved on this phone hadn't been uploaded yet, so they were"
        }
        return "PhysioLens no longer includes dance practice. $what removed when the app updated. " +
            "Your account, groups and exercise progress are not affected."
    }
}
