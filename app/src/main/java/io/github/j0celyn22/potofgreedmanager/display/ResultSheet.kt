package io.github.j0celyn22.potofgreedmanager.display

import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog
import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedEntry
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedOrigin
import io.github.j0celyn22.potofgreedmanager.wanted.WantedOwnedCopy
import io.github.j0celyn22.potofgreedmanager.wanted.WantedStatus

/** What the sheet shows for a card. NO_LIST: no OuicheList imported. NOT_NEEDED: the card is not in the list. NEEDED: copies remain. DONE: every line validated. */
enum class SheetKind { NO_LIST, NOT_NEEDED, NEEDED, DONE }

/** One non-empty piece of information of a line. emphasized: the edition (a printed edition means this one and no other). */
class DetailField(val label: String, val value: String, val emphasized: Boolean)

/** Where the card is wanted, information only (a line is never split by origin). shown = the first origins, hiddenCount = how many more. */
class OriginsSummary(val shown: List<String>, val hiddenCount: Int, val all: List<String>)

/**
 * One wanted line (one entry of the file). position/total: place among the lines of the sheet. neededArtwork == null: any artwork.
 * neededImageId: the image to show large (the needed artwork, or artwork 1 when any artwork is fine), null when the pack has none.
 * summary: every non-empty field on one line, for the collapsed strip.
 */
class LineView(
    val entryIndex: Int,
    val remaining: Int,
    val count: Int,
    val position: Int,
    val total: Int,
    val neededArtwork: Int?,
    val neededImageId: String?,
    val substandard: Boolean,
    val details: List<DetailField>,
    val summary: String,
    val origins: OriginsSummary,
)

sealed interface SheetState

/** Nothing identified since the app started. */
object NothingYet : SheetState

/** No card identified yet, but a card in view has a best guess below the acceptance threshold. */
class UncertainCard(val candidateName: String, val scorePercent: Int) : SheetState

/**
 * lines: NEEDED = the lines with copies left (the arrows and the swipe move among them); DONE = all lines; otherwise empty.
 * selectedLine = index in lines. artworkImageIds = every artwork of the card in the pack (empty without pack).
 * stale: the card is no longer in view (last seen).
 */
class CardSheet(
    val passcode: String,
    val names: CardNames,
    val stale: Boolean,
    val kind: SheetKind,
    val lines: List<LineView>,
    val selectedLine: Int,
    val artworkImageIds: List<String>,
) : SheetState {
    val selected: LineView?
        get() = if (kind == SheetKind.NEEDED) lines.getOrNull(selectedLine) else null

    /** The image to show large: the needed artwork of the selected line, else artwork 1. */
    val largeImageId: String?
        get() = selected?.neededImageId ?: artworkImageIds.firstOrNull()

    /** Whether artwork number `number` (1-based) is acceptable for the selected line. */
    fun isArtworkNeeded(number: Int): Boolean {
        val line = selected ?: return false
        return line.neededArtwork == null || line.neededArtwork == number
    }

    val canGoPrevious: Boolean
        get() = kind == SheetKind.NEEDED && selectedLine > 0

    val canGoNext: Boolean
        get() = kind == SheetKind.NEEDED && selectedLine < lines.size - 1
}

object ResultSheetBuilder {
    private const val ORIGINS_SHOWN = 2

    fun build(
        session: SessionState,
        wantedList: WantedList?,
        validation: ValidationState,
        database: CardCatalog?,
        settings: DisplaySettings,
    ): SheetState {
        val card = session.lastCard
        if (card == null) {
            val unsure = session.unsure ?: return NothingYet
            return UncertainCard(unsure.name, unsure.scorePercent)
        }
        val stale = session.currentTrackId == null
        val names = CardNaming.resolve(card.passcode, card.labelName, database, settings)
        val artworkImageIds = database?.artworkImageIds(card.passcode) ?: emptyList()
        if (wantedList == null) {
            return CardSheet(card.passcode, names, stale, SheetKind.NO_LIST, emptyList(), 0, artworkImageIds)
        }
        val entries = wantedList.entriesForPasscode(card.passcode)
        if (entries.isEmpty()) {
            return CardSheet(card.passcode, names, stale, SheetKind.NOT_NEEDED, emptyList(), 0, artworkImageIds)
        }
        val open = entries.filter { validation.remaining(it) > 0 }
        if (open.isEmpty()) {
            val lines = entries.mapIndexed { position, entry -> lineView(entry, validation, position, entries.size, artworkImageIds) }
            return CardSheet(card.passcode, names, stale, SheetKind.DONE, lines, 0, artworkImageIds)
        }
        val lines = open.mapIndexed { position, entry -> lineView(entry, validation, position, open.size, artworkImageIds) }
        return CardSheet(card.passcode, names, stale, SheetKind.NEEDED, lines, selectedLineIndex(lines, session.selectedEntryIndex), artworkImageIds)
    }

    /** The chosen line; when it was completed meanwhile, the next open line after it (file order), else the first one. */
    private fun selectedLineIndex(lines: List<LineView>, chosenEntryIndex: Int?): Int {
        if (chosenEntryIndex == null) {
            return 0
        }
        val exact = lines.indexOfFirst { it.entryIndex == chosenEntryIndex }
        if (exact >= 0) {
            return exact
        }
        val next = lines.indexOfFirst { it.entryIndex > chosenEntryIndex }
        return if (next >= 0) next else 0
    }

    private fun lineView(entry: WantedEntry, validation: ValidationState, position: Int, total: Int, artworkImageIds: List<String>): LineView {
        val artwork = entry.artwork
        val neededImageId = if (artwork == null) artworkImageIds.firstOrNull() else artworkImageIds.getOrNull(artwork - 1)
        val details = ArrayList<DetailField>()
        if (entry.condition != null) {
            details.add(DetailField("Condition", "${entry.condition} or better", false))
        }
        if (entry.rarity != null) {
            details.add(DetailField("Rarity", entry.rarity, false))
        }
        if (entry.printCode != null) {
            details.add(DetailField("Edition (only this one)", entry.printCode, true))
        }
        if (artwork != null) {
            details.add(DetailField("Artwork", "#$artwork", false))
        }
        val substandard = entry.status == WantedStatus.SUBSTANDARD
        if (substandard) {
            details.add(DetailField("You own", describeOwnedCopies(entry.ownedCopies), false))
        }
        val summary = ArrayList<String>()
        if (total > 1) {
            summary.add("${position + 1}/$total")
        }
        if (artwork != null) {
            summary.add("art #$artwork")
        }
        entry.condition?.let { summary.add(it) }
        entry.rarity?.let { summary.add(it) }
        entry.printCode?.let { summary.add(it) }
        if (substandard) {
            summary.add("substandard")
        }
        return LineView(
            entryIndex = entry.index,
            remaining = validation.remaining(entry),
            count = entry.count,
            position = position + 1,
            total = total,
            neededArtwork = artwork,
            neededImageId = neededImageId,
            substandard = substandard,
            details = details,
            summary = summary.joinToString(" | "),
            origins = summarizeOrigins(entry.origins),
        )
    }

    private fun describeOwnedCopies(ownedCopies: List<WantedOwnedCopy>): String {
        if (ownedCopies.isEmpty()) {
            return "a lower quality copy"
        }
        return ownedCopies.joinToString("; ") { copy ->
            "condition ${copy.condition ?: "?"}, rarity ${copy.rarity ?: "?"}"
        }
    }

    private fun summarizeOrigins(origins: List<WantedOrigin>): OriginsSummary {
        val described = origins.map { origin ->
            val collection = origin.collection
            val deck = origin.deck
            when {
                collection != null && deck != null -> "$collection > $deck"
                collection != null -> "$collection (collection cards)"
                else -> deck ?: ""
            }
        }
        return OriginsSummary(described.take(ORIGINS_SHOWN), maxOf(0, described.size - ORIGINS_SHOWN), described)
    }
}
