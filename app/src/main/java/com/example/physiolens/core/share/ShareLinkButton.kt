package com.example.physiolens.core.share

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Opens the system share sheet with [title] and [link] (FR-117, T163). Only the public title and
 * the link are shared; nothing about the person or their sessions (FR-115).
 */
@Composable
fun ShareLinkButton(title: String, link: String, tag: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, ShareLinks.shareText(title, link))
            }
            val chooser = Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(chooser) }
        },
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
    ) { Text("Share") }
}
