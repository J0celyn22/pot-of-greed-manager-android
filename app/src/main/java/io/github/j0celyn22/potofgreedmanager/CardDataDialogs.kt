package io.github.j0celyn22.potofgreedmanager

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** The questions put before card data is downloaded (first build, or only mobile data available). */
@Composable
fun CardDataDialogs(
    prompt: CardDataPrompt?,
    onDownloadNow: () -> Unit,
    onLater: () -> Unit,
    onUseMobileDataOnce: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (prompt) {
        null -> Unit
        is CardDataPrompt.FirstDownload -> AlertDialog(
            onDismissRequest = onLater,
            title = { Text("Download the card database?") },
            text = { Text(prompt.text) },
            confirmButton = { TextButton(onClick = onDownloadNow) { Text("Download now") } },
            dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
        )
        is CardDataPrompt.MobileDataBlocked -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Wi-Fi needed") },
            text = { Text(prompt.text) },
            confirmButton = { TextButton(onClick = onUseMobileDataOnce) { Text("Use mobile data this time") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }
}
