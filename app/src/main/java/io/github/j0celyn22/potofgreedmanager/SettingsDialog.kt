package io.github.j0celyn22.potofgreedmanager

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

/** Settings: the (up to) two card name languages, the card pack, the messages and the developer information that used to fill the screen. */
@Composable
fun SettingsDialog(
    uiState: ScannerUiState,
    cameraPermissionMissing: Boolean,
    compatibilityWarning: String?,
    unrecognisableCards: List<String>,
    onClose: () -> Unit,
    onUpdateCardData: () -> Unit,
    onCancelCardDataUpdate: () -> Unit,
    onSetAllowMeteredData: (Boolean) -> Unit,
    onSetSaveCrops: (Boolean) -> Unit,
    onSetLanguages: (String, String?) -> Unit,
    onToggleBenchmark: () -> Unit,
) {
    val settings = uiState.displaySettings
    val languages = uiState.cardPack?.database?.languages ?: emptyList()
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Card names")
                if (languages.isEmpty()) {
                    Text("The card database is not built yet: the languages can be chosen once it is.")
                } else {
                    LanguagePicker("Language 1", settings.primaryLanguage, languages, false) { chosen ->
                        onSetLanguages(chosen ?: settings.primaryLanguage, settings.secondaryLanguage)
                    }
                    LanguagePicker("Language 2", settings.secondaryLanguage, languages, true) { chosen ->
                        onSetLanguages(settings.primaryLanguage, chosen)
                    }
                }
                Text("Card data", modifier = Modifier.padding(top = 12.dp))
                Text(uiState.packMessage)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Button(onClick = onUpdateCardData, enabled = !uiState.cardDataBusy && !uiState.benchmarkRunning) { Text(if (uiState.cardDataBusy) "Updating..." else "Update now") }
                    if (uiState.cardDataBusy) {
                        TextButton(onClick = onCancelCardDataUpdate) { Text("Cancel") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Switch(checked = uiState.allowMeteredData, onCheckedChange = onSetAllowMeteredData)
                    Text("Also use mobile data for card data", modifier = Modifier.padding(start = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Switch(checked = uiState.saveCrops, onCheckedChange = onSetSaveCrops)
                    Text("Save card crops (diagnostics for the artwork matching)", modifier = Modifier.padding(start = 8.dp))
                }
                Text(uiState.wantedMessage, modifier = Modifier.padding(top = 4.dp))
                if (compatibilityWarning != null) {
                    Text(compatibilityWarning, modifier = Modifier.padding(top = 4.dp))
                }
                val unusedLines = uiState.wantedList?.unresolved ?: emptyList()
                val unreadableLines = uiState.wantedList?.problems ?: emptyList()
                if (unusedLines.isNotEmpty() || unreadableLines.isNotEmpty()) {
                    Text("Lines of the list that could not be used (${unusedLines.size + unreadableLines.size})", modifier = Modifier.padding(top = 12.dp))
                    for (unused in unusedLines.take(UNRECOGNISABLE_SHOWN)) {
                        Text("line ${unused.line.lineNumber}: ${unused.line.code} (${unused.line.count} copies): no card found for this code")
                    }
                    for (unreadable in unreadableLines.take(UNRECOGNISABLE_SHOWN)) {
                        Text("line ${unreadable.lineNumber}: ${unreadable.text}: ${unreadable.reason}")
                    }
                }
                if (unrecognisableCards.isNotEmpty()) {
                    Text("Wanted cards the scanner cannot recognise (${unrecognisableCards.size})", modifier = Modifier.padding(top = 12.dp))
                    for (passcode in unrecognisableCards.take(UNRECOGNISABLE_SHOWN)) {
                        val name = uiState.cardPack?.database?.name(passcode, settings.primaryLanguage)
                            ?: uiState.cardPack?.database?.name(passcode, "en")
                        Text(if (name == null) passcode else "$name ($passcode)")
                    }
                    if (unrecognisableCards.size > UNRECOGNISABLE_SHOWN) {
                        Text("and ${unrecognisableCards.size - UNRECOGNISABLE_SHOWN} more")
                    }
                }
                Text("Developer information", modifier = Modifier.padding(top = 12.dp))
                DeveloperInfo(uiState, cameraPermissionMissing)
                Button(
                    onClick = onToggleBenchmark,
                    enabled = uiState.modelsReady,
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(if (uiState.benchmarkRunning) "Stop benchmark" else "Battery benchmark (18 min, unplugged)") }
            }
        },
    )
}

private const val UNRECOGNISABLE_SHOWN = 15

@Composable
private fun LanguagePicker(label: String, selected: String?, options: List<String>, allowNone: Boolean, onSelected: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.padding(end = 12.dp))
        Column {
            Button(onClick = { open = true }) { Text(if (selected == null) "none" else languageName(selected)) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (allowNone) {
                    DropdownMenuItem(text = { Text("none") }, onClick = {
                        onSelected(null)
                        open = false
                    })
                }
                for (option in options) {
                    DropdownMenuItem(text = { Text(languageName(option)) }, onClick = {
                        onSelected(option)
                        open = false
                    })
                }
            }
        }
    }
}

private fun languageName(code: String): String {
    val name = Locale(code).getDisplayLanguage(Locale.ENGLISH)
    return if (name.isEmpty() || name == code) code else "$name ($code)"
}

@Composable
private fun DeveloperInfo(uiState: ScannerUiState, cameraPermissionMissing: Boolean) {
    val outcome = uiState.outcome
    Column {
        Text(uiState.status)
        Text("phase ${outcome?.phase ?: "-"} | detector runs ${uiState.detectorRuns} | classifier calls ${uiState.classifierCalls}")
        Text("frame ${uiState.frameMillis} ms = detector model ${uiState.modelMillis} + other ${uiState.frameMillis - uiState.modelMillis} | frame conversion ${uiState.conversionMillis} ms")
        Text(
            "detector " + (if (outcome?.dark == true) "OFF (dark)" else if (outcome?.calm == true) "SLOWED (calm)" else "full rate") +
                " | brightness ${"%.0f".format(outcome?.meanLuma ?: 0f)}/255" +
                " | scene change: ${outcome?.changedBlocks ?: 0} blocks, max ${"%.1f".format(outcome?.maxBlockChange ?: 0f)}",
        )
        Text("screen kept on: ${outcome?.keepScreenAwake ?: false} | ${uiState.batteryText}")
        if (cameraPermissionMissing) {
            Text("camera permission missing")
        }
        if (uiState.benchmarkText.isNotEmpty()) {
            Text(uiState.benchmarkText)
        }
    }
}
