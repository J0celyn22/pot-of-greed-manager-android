package io.github.j0celyn22.potofgreedmanager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.j0celyn22.potofgreedmanager.carddata.ImageSize
import io.github.j0celyn22.potofgreedmanager.display.CardPrice
import io.github.j0celyn22.potofgreedmanager.display.CardSheet
import io.github.j0celyn22.potofgreedmanager.display.LineView
import io.github.j0celyn22.potofgreedmanager.display.NothingYet
import io.github.j0celyn22.potofgreedmanager.display.OriginsSummary
import io.github.j0celyn22.potofgreedmanager.display.SheetKind
import io.github.j0celyn22.potofgreedmanager.display.SheetState
import io.github.j0celyn22.potofgreedmanager.display.UncertainCard

private val SHEET_COLOR = Color(0xEE1B1B1F)
private val NEEDED_COLOR = Color(0xFF2E7D32)
private val DONE_COLOR = Color(0xFF607D8B)
private val NOT_NEEDED_COLOR = Color(0xFFB71C1C)
private val ACCENT_COLOR = Color(0xFF64B5F6)
private val DIMMED_TEXT = Color(0xFFB0B0B0)
private const val SWIPE_THRESHOLD_DP = 48
private const val LARGE_IMAGE_WIDTH_DP = 80
private const val THUMBNAIL_WIDTH_DP = 40
private const val VIEWER_IMAGE_WIDTH_DP = 300

/**
 * The result sheet (docs/spec/mobile-display.md). Collapsed: one strip. Expanded: names, the needed artwork large with arrows (or a swipe)
 * between the wanted lines, the details of the line, a row of all artworks of the card, Validate. Tapping the large image or double-tapping an artwork opens
 * a viewer; a single tap on an artwork says that it is the one on the table (`[S4-M132]`). A card that left the view stays, dimmed ("last seen").
 */
@Composable
fun ResultSheet(
    state: SheetState,
    pack: CardPack?,
    hasList: Boolean,
    expanded: Boolean,
    binderSummary: String?,
    onToggleExpanded: () -> Unit,
    onSelectEntry: (Int) -> Unit,
    onValidate: (Int) -> Unit,
    onSelectArtwork: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth()
            .background(SHEET_COLOR, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        SheetHandle(expanded, onToggleExpanded)
        when (state) {
            is NothingYet -> {
                Text(
                    if (hasList) "No card identified yet" else "No OuicheList imported (use Import at the top)",
                    color = DIMMED_TEXT,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            is UncertainCard -> {
                Text(
                    "Not sure: ${state.candidateName} (${state.scorePercent}%)",
                    color = DIMMED_TEXT,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            is CardSheet -> {
                CardSheetContent(state, pack, expanded, binderSummary, onSelectEntry, onValidate, onSelectArtwork)
            }
        }
    }
}

@Composable
private fun SheetHandle(expanded: Boolean, onToggleExpanded: () -> Unit) {
    val thresholdPixels = with(LocalDensity.current) { SWIPE_THRESHOLD_DP.dp.toPx() }
    Box(
        Modifier.fillMaxWidth().height(24.dp)
            .clickable(onClick = onToggleExpanded)
            .pointerInput(expanded) {
                var accumulated = 0f
                detectVerticalDragGestures(
                    onDragStart = { accumulated = 0f },
                    onDragEnd = {
                        if ((expanded && accumulated > thresholdPixels) || (!expanded && accumulated < -thresholdPixels)) {
                            onToggleExpanded()
                        }
                    },
                    onDragCancel = { accumulated = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        accumulated += dragAmount
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(36.dp).height(4.dp).background(DIMMED_TEXT, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun CardSheetContent(
    sheet: CardSheet,
    pack: CardPack?,
    expanded: Boolean,
    binderSummary: String?,
    onSelectEntry: (Int) -> Unit,
    onValidate: (Int) -> Unit,
    onSelectArtwork: (Int) -> Unit,
) {
    var viewerStart by remember(sheet.passcode) { mutableStateOf<Int?>(null) }
    val openViewer: (Int) -> Unit = { index ->
        if (sheet.artworkImageIds.isNotEmpty()) {
            viewerStart = index
        }
    }
    SheetHeader(sheet)
    if (!expanded) {
        CollapsedStrip(sheet, binderSummary, onValidate)
    } else {
        when (sheet.kind) {
            SheetKind.NEEDED -> NeededZone(sheet, pack, openViewer, onSelectEntry, onValidate)
            SheetKind.DONE -> DoneLines(sheet)
            SheetKind.NO_MATCH -> NoMatchZone(sheet, pack, openViewer)
            SheetKind.NOT_NEEDED, SheetKind.NO_LIST -> PlainZone(sheet, pack, openViewer)
        }
        ArtworkRow(sheet, pack, openViewer, onSelectArtwork)
    }
    val start = viewerStart
    if (start != null) {
        ArtworkViewer(sheet, pack, start, onDismiss = { viewerStart = null })
    }
}

@Composable
private fun SheetHeader(sheet: CardSheet) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(sheet.names.primary, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            val secondary = sheet.names.secondary
            if (secondary != null) {
                Text(secondary, color = DIMMED_TEXT, fontSize = 12.sp, maxLines = 1)
            }
            val price = sheet.price
            if (price != null) {
                // `[S4-M134]`: a price of 0 (not sold on Cardmarket now) is shown, the 0 and the € both greyed.
                Row {
                    Text("Cardmarket ", color = DIMMED_TEXT, fontSize = 12.sp)
                    Text(price.amount, color = if (price.isZero) DIMMED_TEXT else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(CardPrice.CURRENCY, color = if (price.isZero) DIMMED_TEXT else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (sheet.stale) {
                Text("last seen", color = DIMMED_TEXT, fontSize = 12.sp)
            }
        }
        val selected = sheet.selected
        when (sheet.kind) {
            SheetKind.NEEDED -> Badge("x${selected?.remaining ?: 0} left", NEEDED_COLOR)
            SheetKind.DONE -> Badge("done", DONE_COLOR)
            SheetKind.NOT_NEEDED -> Badge("not in the list", NOT_NEEDED_COLOR)
            SheetKind.NO_MATCH -> Badge("no match", NOT_NEEDED_COLOR)
            SheetKind.NO_LIST -> Badge("no list imported", DONE_COLOR)
        }
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Box(Modifier.background(color, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

/** Collapsed: every non-empty field of the line on one line (plus the binder summary) and Validate. */
@Composable
private fun CollapsedStrip(sheet: CardSheet, binderSummary: String?, onValidate: (Int) -> Unit) {
    val line = sheet.selected
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val text = when {
                line != null -> line.summary.ifEmpty { "any quality, any artwork" }
                sheet.kind == SheetKind.DONE -> "all copies validated"
                sheet.kind == SheetKind.NOT_NEEDED -> "Not in the OuicheList"
                sheet.kind == SheetKind.NO_MATCH -> "No line asks for artwork #${sheet.selectedArtwork}"
                else -> "No OuicheList imported"
            }
            Text(text, color = Color.White, fontSize = 13.sp, maxLines = 2)
            if (binderSummary != null) {
                Text(binderSummary, color = DIMMED_TEXT, fontSize = 12.sp)
            }
        }
        if (line != null) {
            Button(onClick = { onValidate(line.entryIndex) }, modifier = Modifier.padding(start = 8.dp)) { Text("Validate") }
        }
    }
}

@Composable
private fun NeededZone(
    sheet: CardSheet,
    pack: CardPack?,
    openViewer: (Int) -> Unit,
    onSelectEntry: (Int) -> Unit,
    onValidate: (Int) -> Unit,
) {
    val line = sheet.selected ?: return
    val thresholdPixels = with(LocalDensity.current) { SWIPE_THRESHOLD_DP.dp.toPx() }
    val goPrevious: () -> Unit = {
        if (sheet.canGoPrevious) {
            onSelectEntry(sheet.lines[sheet.selectedLine - 1].entryIndex)
        }
    }
    val goNext: () -> Unit = {
        if (sheet.canGoNext) {
            onSelectEntry(sheet.lines[sheet.selectedLine + 1].entryIndex)
        }
    }
    Row(
        Modifier.fillMaxWidth()
            .pointerInput(sheet) {
                var accumulated = 0f
                detectHorizontalDragGestures(
                    onDragStart = { accumulated = 0f },
                    onDragEnd = {
                        if (accumulated < -thresholdPixels) {
                            goNext()
                        } else if (accumulated > thresholdPixels) {
                            goPrevious()
                        }
                    },
                    onDragCancel = { accumulated = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumulated += dragAmount
                    },
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sheet.lines.size > 1) {
            TextButton(onClick = goPrevious, enabled = sheet.canGoPrevious) { Text("‹", fontSize = 28.sp) }
        }
        CardImage(
            imageId = sheet.largeImageId,
            pack = pack,
            size = ImageSize.FULL,
            width = LARGE_IMAGE_WIDTH_DP.dp,
            modifier = Modifier.clickable { openViewer(imageIndex(sheet)) },
            borderColor = ACCENT_COLOR,
            borderWidth = 2.dp,
            placeholder = (sheet.selectedArtwork ?: line.neededArtwork)?.let { "art #$it" } ?: "",
        )
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            if (line.total > 1) {
                Text("line ${line.position} of ${line.total}", color = DIMMED_TEXT, fontSize = 12.sp)
            }
            for (field in line.details) {
                Text(
                    "${field.label}: ${field.value}",
                    color = if (field.emphasized) ACCENT_COLOR else Color.White,
                    fontWeight = if (field.emphasized) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 13.sp,
                )
            }
            OriginsText(line)
        }
        if (sheet.lines.size > 1) {
            TextButton(onClick = goNext, enabled = sheet.canGoNext) { Text("›", fontSize = 28.sp) }
        }
    }
    Button(onClick = { onValidate(line.entryIndex) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text("Validate (x${line.remaining} left)")
    }
}

/** Index of the large image among the artworks of the card (0 when unknown). */
private fun imageIndex(sheet: CardSheet): Int {
    return sheet.artworkImageIds.indexOf(sheet.largeImageId).coerceAtLeast(0)
}

@Composable
private fun OriginsText(line: LineView) {
    val origins: OriginsSummary = line.origins
    if (origins.all.isEmpty()) {
        return
    }
    var showAll by remember(line.entryIndex) { mutableStateOf(false) }
    val shown = if (showAll) origins.all else origins.shown
    val more = if (!showAll && origins.hiddenCount > 0) " +${origins.hiddenCount} more" else ""
    Text(
        "Wanted in: ${shown.joinToString("; ")}$more",
        color = DIMMED_TEXT,
        fontSize = 12.sp,
        modifier = Modifier.clickable(enabled = origins.hiddenCount > 0) { showAll = !showAll },
    )
}

@Composable
private fun DoneLines(sheet: CardSheet) {
    for (line in sheet.lines) {
        Text("done (${line.count} of ${line.count}) | ${line.summary}", color = DIMMED_TEXT, fontSize = 13.sp)
    }
}

/** The card is wanted, but no line asks for the artwork on the table: no Validate. Tapping another artwork in the row below chooses the line again. */
@Composable
private fun NoMatchZone(sheet: CardSheet, pack: CardPack?, openViewer: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CardImage(
            imageId = sheet.largeImageId,
            pack = pack,
            size = ImageSize.FULL,
            width = LARGE_IMAGE_WIDTH_DP.dp,
            modifier = Modifier.clickable { openViewer(imageIndex(sheet)) },
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("No line of the OuicheList asks for artwork #${sheet.selectedArtwork}", color = Color.White)
            Text("Tap the artwork a line asks for, below.", color = DIMMED_TEXT, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PlainZone(sheet: CardSheet, pack: CardPack?, openViewer: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CardImage(
            imageId = sheet.largeImageId,
            pack = pack,
            size = ImageSize.FULL,
            width = LARGE_IMAGE_WIDTH_DP.dp,
            modifier = Modifier.clickable { openViewer(imageIndex(sheet)) },
        )
        Text(
            if (sheet.kind == SheetKind.NOT_NEEDED) "Not in the OuicheList" else "No OuicheList imported (use Import at the top)",
            color = Color.White,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/**
 * All artworks of the card, small; the ones the selected line accepts have an accent border, the one on the table (the camera's guess or the user's tap) a
 * white one. A single tap says "this is the artwork on the table"; a double tap opens the viewer. A swipe on the row scrolls the row.
 */
@Composable
private fun ArtworkRow(sheet: CardSheet, pack: CardPack?, openViewer: (Int) -> Unit, onSelectArtwork: (Int) -> Unit) {
    if (sheet.artworkImageIds.size < 2) {
        return
    }
    val title = "Artworks of this card (${sheet.artworkImageIds.size})" + if (sheet.artworkGuessed) " - looks like #${sheet.selectedArtwork}" else ""
    Text(title, color = DIMMED_TEXT, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
        itemsIndexed(sheet.artworkImageIds) { index, imageId ->
            val needed = sheet.isArtworkNeeded(index + 1)
            val onTable = sheet.selectedArtwork == index + 1
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CardImage(
                    imageId = imageId,
                    pack = pack,
                    size = ImageSize.SMALL,
                    width = THUMBNAIL_WIDTH_DP.dp,
                    modifier = Modifier.pointerInput(index) {
                        detectTapGestures(
                            onTap = { onSelectArtwork(index + 1) },
                            onDoubleTap = { openViewer(index) },
                        )
                    },
                    borderColor = if (onTable) Color.White else if (needed) ACCENT_COLOR else DIMMED_TEXT,
                    borderWidth = if (onTable) 3.dp else if (needed) 2.dp else 1.dp,
                )
                Text(
                    "#${index + 1}",
                    color = if (onTable) Color.White else if (needed) ACCENT_COLOR else DIMMED_TEXT,
                    fontSize = 11.sp,
                    fontWeight = if (onTable) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

/** Full-screen view of one artwork at a time; arrows or a swipe go through the artworks of the card, a tap outside closes. */
@Composable
private fun ArtworkViewer(sheet: CardSheet, pack: CardPack?, startIndex: Int, onDismiss: () -> Unit) {
    val count = sheet.artworkImageIds.size
    var index by remember { mutableStateOf(startIndex.coerceIn(0, count - 1)) }
    val thresholdPixels = with(LocalDensity.current) { SWIPE_THRESHOLD_DP.dp.toPx() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF0000000)).clickable(onClick = onDismiss),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(sheet.names.primary, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            val needed = sheet.kind == SheetKind.NEEDED && sheet.isArtworkNeeded(index + 1)
            Text(
                "Artwork #${index + 1} of $count" + if (needed) " (needed)" else "",
                color = if (needed) ACCENT_COLOR else DIMMED_TEXT,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text("‹", fontSize = 32.sp) }
                CardImage(
                    imageId = sheet.artworkImageIds[index],
                    pack = pack,
                    size = ImageSize.FULL,
                    width = VIEWER_IMAGE_WIDTH_DP.dp,
                    modifier = Modifier.pointerInput(count) {
                        var accumulated = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { accumulated = 0f },
                            onDragEnd = {
                                if (accumulated < -thresholdPixels && index < count - 1) {
                                    index++
                                } else if (accumulated > thresholdPixels && index > 0) {
                                    index--
                                }
                            },
                            onDragCancel = { accumulated = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                accumulated += dragAmount
                            },
                        )
                    },
                    borderColor = if (needed) ACCENT_COLOR else DIMMED_TEXT,
                    borderWidth = if (needed) 3.dp else 1.dp,
                    placeholder = "no image in the card pack",
                )
                TextButton(onClick = { if (index < count - 1) index++ }, enabled = index < count - 1) { Text("›", fontSize = 32.sp) }
            }
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    }
}
