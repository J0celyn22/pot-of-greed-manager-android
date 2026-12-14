package io.github.j0celyn22.potofgreedmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.j0celyn22.potofgreedmanager.scan.CardLabel
import io.github.j0celyn22.potofgreedmanager.scan.FrameOutcome
import io.github.j0celyn22.potofgreedmanager.wanted.ResultBlock
import io.github.j0celyn22.potofgreedmanager.wanted.ResultDescriber
import io.github.j0celyn22.potofgreedmanager.wanted.ResultKind
import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList

private const val MAXIMUM_BLOCKS = 3

/**
 * Placeholder result panel (the real layout is still to be designed): one block per identified card in view.
 * Green = copies still wanted, grey = all validated, red = not in the OuicheList. Each wanted line has a Validate button.
 */
@Composable
fun ResultPanel(
    outcome: FrameOutcome?,
    labels: List<String>,
    wantedList: WantedList?,
    validation: ValidationState,
    onValidate: (Int) -> Unit,
) {
    val blocks = describeIdentifiedCards(outcome, labels, wantedList, validation)
    if (blocks.isEmpty()) {
        return
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
        for (block in blocks) {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 4.dp)
                    .background(blockColor(block.kind))
                    .padding(8.dp),
            ) {
                Text(block.title, color = Color.White)
                for (line in block.lines) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(line.text, color = Color.White, modifier = Modifier.weight(1f))
                        val entryIndex = line.entryIndex
                        if (entryIndex != null) {
                            Button(onClick = { onValidate(entryIndex) }, enabled = line.canValidate) { Text("Validate") }
                        }
                    }
                }
            }
        }
    }
}

private fun blockColor(kind: ResultKind): Color {
    return when (kind) {
        ResultKind.WANTED -> Color(0xFF1B5E20)
        ResultKind.DONE -> Color(0xFF455A64)
        ResultKind.NOT_WANTED -> Color(0xFF7F1D1D)
        ResultKind.NO_LIST -> Color(0xFF7F1D1D)
    }
}

private fun describeIdentifiedCards(
    outcome: FrameOutcome?,
    labels: List<String>,
    wantedList: WantedList?,
    validation: ValidationState,
): List<ResultBlock> {
    if (outcome == null) {
        return emptyList()
    }
    val blocks = ArrayList<ResultBlock>()
    for (track in outcome.tracks) {
        val identification = track.identification
        if (identification == null || !identification.accepted) {
            continue
        }
        val label = labels.getOrNull(identification.top[0].labelIndex) ?: continue
        blocks.add(ResultDescriber.describe(CardLabel.parse(label), wantedList, validation))
        if (blocks.size >= MAXIMUM_BLOCKS) {
            break
        }
    }
    return blocks
}
