import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardIndexBuilder
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.IndexCatalog
import io.github.j0celyn22.potofgreedmanager.carddata.source.NameIndexReader
import io.github.j0celyn22.potofgreedmanager.display.BoxHitTest
import io.github.j0celyn22.potofgreedmanager.display.BoxMarks
import io.github.j0celyn22.potofgreedmanager.display.CardPrice
import io.github.j0celyn22.potofgreedmanager.display.CardSheet
import io.github.j0celyn22.potofgreedmanager.display.DisplaySettings
import io.github.j0celyn22.potofgreedmanager.display.IdentifiedCard
import io.github.j0celyn22.potofgreedmanager.display.IdentifiedCards
import io.github.j0celyn22.potofgreedmanager.pipeline.ArtworkGuess
import io.github.j0celyn22.potofgreedmanager.display.MarkKind
import io.github.j0celyn22.potofgreedmanager.display.NothingYet
import io.github.j0celyn22.potofgreedmanager.display.ResultSession
import io.github.j0celyn22.potofgreedmanager.display.ResultSheetBuilder
import io.github.j0celyn22.potofgreedmanager.display.SessionState
import io.github.j0celyn22.potofgreedmanager.display.SheetKind
import io.github.j0celyn22.potofgreedmanager.display.UnrecognisableCards
import io.github.j0celyn22.potofgreedmanager.display.UncertainCard
import io.github.j0celyn22.potofgreedmanager.display.UnsureCandidate
import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedEntry
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedOrigin
import io.github.j0celyn22.potofgreedmanager.wanted.WantedOwnedCopy
import io.github.j0celyn22.potofgreedmanager.wanted.WantedStatus
import java.io.File
import java.io.StringReader
import kotlin.system.exitProcess

private var failures = 0
private var checks = 0

private fun check(name: String, condition: Boolean) {
    checks++
    if (!condition) {
        failures++
        println("FAIL: $name")
    }
}

private fun card(trackId: Int, passcode: String, centerX: Float, centerY: Float): IdentifiedCard {
    val corners = floatArrayOf(centerX - 50, centerY - 70, centerX + 50, centerY - 70, centerX + 50, centerY + 70, centerX - 50, centerY + 70)
    return IdentifiedCard(trackId, passcode, "Label $passcode", 0.9f, corners)
}

/** A catalog built the way the phone builds its card database, from a few cards of cardinfo.json and name indexes. */
private fun catalogOf(cardInfo: String, languages: List<String>, nameIndexes: Map<String, String>): CardCatalog {
    val source = CardInfoReader.read(StringReader(cardInfo))
    val indexes = nameIndexes.mapValues { NameIndexReader.read(StringReader(it.value)) }
    return IndexCatalog(CardIndexBuilder.build(source, indexes, languages).index)
}

private fun entry(
    index: Int,
    passcode: String,
    count: Int,
    artwork: Int? = null,
    condition: String? = null,
    rarity: String? = null,
    printCode: String? = null,
    status: WantedStatus = WantedStatus.MISSING,
    origins: List<WantedOrigin> = emptyList(),
    owned: List<WantedOwnedCopy> = emptyList(),
): WantedEntry {
    return WantedEntry(index, passcode, artwork, count, condition, rarity, printCode, status, origins, owned)
}

private fun listOfEntries(vararg entries: WantedEntry): WantedList {
    return WantedList("2026-12-05T10:00:00Z", entries.toList(), 0)
}

/** Usage: DisplayTest (no argument). The lists are built in code and the card data from a fixture, like the phone builds it: no file is read. */
fun main(arguments: Array<String>) {
    val list = listOfEntries(
        entry(0, "46986414", 2, rarity = "SR", origins = listOf(WantedOrigin("Spellcasters", "Main"), WantedOrigin("Spellcasters", "Side"))),
        entry(1, "46986414", 1, artwork = 2, condition = "EX", printCode = "LOB-EN005", origins = listOf(WantedOrigin("Spellcasters", null))),
        entry(2, "89631139", 1),
        entry(3, "11901678", 1),
        entry(4, "22910685", 1),
        entry(5, "34541863", 3, condition = "NM", status = WantedStatus.SUBSTANDARD, owned = listOf(WantedOwnedCopy("PL", "C"))),
    )
    val database = catalogOf(
        "{\"data\":[{\"id\":46986414,\"name\":\"Dark Magician\",\"card_images\":[{\"id\":46986414},{\"id\":46986415},{\"id\":46986416}]}," +
            "{\"id\":34541863,\"name\":\"\\\"A\\\" Cell Breeding Device\",\"card_images\":[{\"id\":34541863}]}," +
            "{\"id\":89631139,\"name\":\"Blue-Eyes White Dragon\",\"card_images\":[{\"id\":89631139}]}]}",
        listOf("en"),
        mapOf("en" to "{}"),
    )
    val settings = DisplaySettings("fr", "en")

    // --- catalog (built like the phone's card database) ---
    check("catalog card count", database.cardCount == 3)
    check("catalog languages", database.languages == listOf("en"))
    check("english name", database.name("46986414", "en") == "Dark Magician")
    check("name of an unknown language is null", database.name("46986414", "fr") == null)
    check("passcode normalised", database.name("0046986414", "EN") == "Dark Magician")
    check("three artworks in order", database.artworkImageIds("46986414") == listOf("46986414", "46986415", "46986416"))
    check("unknown card has no artworks", database.artworkImageIds("1").isEmpty())

    // --- a classifier label may carry the image id of an alternate artwork ---
    check("alternate image id gives the main pass code", database.mainPasscode("46986415") == "46986414" && database.mainPasscode("0046986416") == "46986414")
    check("main pass code is its own image id", database.mainPasscode("46986414") == "46986414")
    check("unknown code has no main pass code", database.mainPasscode("1") == null)
    check("scanned alternate id is resolved", IdentifiedCards.mainPasscode("46986416", database) == "46986414")
    check("unknown scanned code is kept", IdentifiedCards.mainPasscode("1", database) == "1" && IdentifiedCards.mainPasscode("46986416", null) == "46986416")
    val alternateSession = ResultSession.onFrame(SessionState(), listOf(card(1, IdentifiedCards.mainPasscode("46986416", database), 300f, 200f)), null, 600, 400)
    val alternateSheet = ResultSheetBuilder.build(alternateSession, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("alternate id: name found and artworks listed", alternateSheet.names.primary == "Dark Magician" && alternateSheet.artworkImageIds.size == 3)

    // --- the Cardmarket price (`[S4-M134]`) ---
    val priceInfo = """{"data":[
 {"id":1001,"name":"Priced Card","card_images":[{"id":1001}],"card_prices":[{"cardmarket_price":"0.35"}]},
 {"id":1002,"name":"Unsold Card","card_images":[{"id":1002}],"card_prices":[{"cardmarket_price":"0.00"}]},
 {"id":1003,"name":"Unpriced Card","card_images":[{"id":1003}]}]}"""
    val priceDatabase = catalogOf(priceInfo, listOf("en"), emptyMap())
    fun priceSheet(passcode: String, catalog: CardCatalog?): CardSheet {
        val priceSession = ResultSession.onFrame(SessionState(), listOf(card(1, passcode, 300f, 200f)), null, 600, 400)
        return ResultSheetBuilder.build(priceSession, null, ValidationState.EMPTY, catalog, settings) as CardSheet
    }
    val pricedSheet = priceSheet("1001", priceDatabase)
    check("price: shown as written and not greyed", pricedSheet.price?.amount == "0.35" && pricedSheet.price?.isZero == false && pricedSheet.price?.text == "0.35€")
    val unsoldSheet = priceSheet("1002", priceDatabase)
    check("price: 0.00 (not sold on Cardmarket) is shown as 0 and greyed, not hidden", unsoldSheet.price?.amount == "0" && unsoldSheet.price?.isZero == true && unsoldSheet.price?.text == "0€")
    check("price: a card without the fact, an unknown card and no catalog have no price", priceSheet("1003", priceDatabase).price == null && priceSheet("999", priceDatabase).price == null && priceSheet("1001", null).price == null)
    check("price: 0.0 and 0 are zero, junk and negative values are no price", CardPrice.from("0.0")?.isZero == true && CardPrice.from("0")?.isZero == true && CardPrice.from("") == null && CardPrice.from(null) == null && CardPrice.from("n/a") == null && CardPrice.from("-1") == null && CardPrice.from(" 12.50 ")?.amount == "12.50")
    check("price: the sheet of every kind carries it", priceSheet("1001", priceDatabase).kind == SheetKind.NO_LIST)

    // --- names ---
    val nothing = ResultSheetBuilder.build(SessionState(), list, ValidationState.EMPTY, database, settings)
    check("nothing yet", nothing === NothingYet)
    val uncertain = ResultSheetBuilder.build(SessionState(unsure = UnsureCandidate("Maybe Card", 3)), list, ValidationState.EMPTY, database, settings)
    check("uncertain", uncertain is UncertainCard && uncertain.scorePercent == 3)

    // --- two lines of one card, 3 artworks ---
    var session = ResultSession.onFrame(SessionState(), listOf(card(1, "46986414", 300f, 200f)), null, 600, 400)
    var sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("card is needed", sheet.kind == SheetKind.NEEDED && !sheet.stale)
    check("primary name falls back to English", sheet.names.primary == "Dark Magician" && sheet.names.secondary == null)
    check("two open lines", sheet.lines.size == 2 && sheet.selectedLine == 0)
    check("first line: any artwork, rarity SR, shows artwork 1", sheet.selected!!.neededArtwork == null && sheet.largeImageId == "46986414")
    check("any artwork: every artwork needed", (1..3).all { sheet.isArtworkNeeded(it) })
    check("first line has no arrow back, has arrow forward", !sheet.canGoPrevious && sheet.canGoNext)
    check("first line summary", sheet.selected!!.summary == "1/2 | SR")
    check("origins info", sheet.selected!!.origins.all == listOf("Spellcasters > Main", "Spellcasters > Side") && sheet.selected!!.origins.hiddenCount == 0)
    session = ResultSession.selectEntry(session, sheet.lines[1].entryIndex)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("second line: artwork 2 needed, shows its image", sheet.selected!!.neededArtwork == 2 && sheet.largeImageId == "46986415")
    check("only artwork 2 is needed", !sheet.isArtworkNeeded(1) && sheet.isArtworkNeeded(2) && !sheet.isArtworkNeeded(3))
    check("edition is emphasized", sheet.selected!!.details.any { it.value == "LOB-EN005" && it.emphasized })
    check("second line summary shows every field", sheet.selected!!.summary == "2/2 | art #2 | EX | LOB-EN005")
    check("last line: arrow back only", sheet.canGoPrevious && !sheet.canGoNext)

    // --- validation moves to the next open line, then done ---
    val secondEntry = list.entries.first { it.artwork == 2 }
    var validation = ValidationState.EMPTY.withValidated(secondEntry)!!
    sheet = ResultSheetBuilder.build(session, list, validation, database, settings) as CardSheet
    check("a completed line leaves the arrows", sheet.lines.size == 1 && sheet.selected!!.neededArtwork == null)
    val firstEntries = list.entries.filter { it.passcode == "46986414" && it.artwork == null }
    validation = validation.withValidated(firstEntries[0])!!.withValidated(firstEntries[0])!!
    sheet = ResultSheetBuilder.build(session, list, validation, database, settings) as CardSheet
    check("every line validated is done", sheet.kind == SheetKind.DONE && sheet.lines.size == 2 && sheet.selected == null)
    check("done card shows artwork 1", sheet.largeImageId == "46986414")

    // --- the artwork on the table (`[S4-M132]`): the matcher's guess, the user's tap, the lines that accept it ---
    val artworkBase = ResultSession.onFrame(SessionState(), listOf(card(7, "46986414", 300f, 200f)), null, 600, 400)
    fun artworkSheet(state: SessionState, validationState: ValidationState = ValidationState.EMPTY): CardSheet {
        return ResultSheetBuilder.build(state, list, validationState, database, settings) as CardSheet
    }
    var artworkSheet = artworkSheet(artworkBase)
    check("no guess: nothing preselected, both lines, as before", artworkSheet.selectedArtwork == null && artworkSheet.lines.size == 2 && !artworkSheet.artworkGuessed)
    val unsureGuess = ResultSession.withGuess(artworkBase, 7, ArtworkGuess(1, 0.5f, 0.02f, false))
    artworkSheet = artworkSheet(unsureGuess)
    check("an unconfident guess preselects nothing and shows the first artwork", artworkSheet.selectedArtwork == null && artworkSheet.largeImageId == "46986414" && artworkSheet.lines.size == 2)
    val guessTwo = ResultSession.withGuess(artworkBase, 7, ArtworkGuess(1, 0.8f, 0.3f, true))
    artworkSheet = artworkSheet(guessTwo)
    check("guess artwork 2: preselected and shown", artworkSheet.selectedArtwork == 2 && artworkSheet.artworkGuessed && artworkSheet.largeImageId == "46986415")
    check("guess artwork 2: the line asking for it comes first and is selected", artworkSheet.lines.size == 2 && artworkSheet.selected!!.neededArtwork == 2 && artworkSheet.lines[1].neededArtwork == null)
    val guessThree = ResultSession.withGuess(artworkBase, 7, ArtworkGuess(2, 0.8f, 0.3f, true))
    artworkSheet = artworkSheet(guessThree)
    check("guess artwork 3: only the any-artwork line accepts it", artworkSheet.lines.size == 1 && artworkSheet.selected!!.neededArtwork == null && artworkSheet.largeImageId == "46986416")
    val tappedOne = ResultSession.selectArtwork(guessTwo, 1)
    artworkSheet = artworkSheet(tappedOne)
    check("a tap replaces the guess", artworkSheet.selectedArtwork == 1 && !artworkSheet.artworkGuessed && artworkSheet.lines.size == 1 && artworkSheet.largeImageId == "46986414")
    val laterGuess = ResultSession.withGuess(tappedOne, 7, ArtworkGuess(2, 0.9f, 0.4f, true))
    check("a guess arriving after a tap does not undo it", artworkSheet(laterGuess).selectedArtwork == 1)
    val onlyArtworkTwoLeft = ValidationState.EMPTY.withValidated(list.entries.first { it.artwork == null && it.passcode == "46986414" })!!.withValidated(list.entries.first { it.artwork == null && it.passcode == "46986414" })!!
    artworkSheet = artworkSheet(guessThree, onlyArtworkTwoLeft)
    check("no line asks for artwork 3: no match, no line to validate", artworkSheet.kind == SheetKind.NO_MATCH && artworkSheet.selected == null && artworkSheet.lines.isEmpty() && artworkSheet.selectedArtwork == 3)
    artworkSheet = artworkSheet(ResultSession.selectArtwork(guessThree, 2), onlyArtworkTwoLeft)
    check("tapping an artwork a line asks for brings the line back", artworkSheet.kind == SheetKind.NEEDED && artworkSheet.selected!!.neededArtwork == 2)
    val pickedByHand = ResultSession.selectEntry(guessTwo, list.entries.first { it.passcode == "46986414" && it.artwork == null }.let { artworkSheet(guessTwo).lines[1].entryIndex })
    val confirmed = ResultSession.withGuess(pickedByHand, 7, ArtworkGuess(1, 0.7f, 0.25f, true))
    check("a later guess for the same artwork keeps the line picked by hand", artworkSheet(confirmed).selected!!.neededArtwork == null)
    val corrected = ResultSession.withGuess(pickedByHand, 7, ArtworkGuess(0, 0.7f, 0.25f, true))
    check("a later guess for another artwork corrects the artwork on the table", artworkSheet(corrected).selectedArtwork == 1 && artworkSheet(corrected).largeImageId == "46986414")
    val becameUnsure = ResultSession.withGuess(guessTwo, 7, ArtworkGuess(1, 0.4f, 0.03f, false))
    check("a guess that stops being confident removes the preselection", artworkSheet(becameUnsure).selectedArtwork == null && artworkSheet(becameUnsure).lines.size == 2)
    val afterChange = ResultSession.resetArtwork(ResultSession.selectArtwork(guessTwo, 3), 7)
    check("a card read again after a change loses its guess and its tap", ResultSession.artworkNumber(afterChange) == null && afterChange.artworkChoice == null && afterChange.guesses.isEmpty())
    val otherTrackReset = ResultSession.resetArtwork(guessTwo, 99)
    check("resetting another track changes nothing here", ResultSession.artworkNumber(otherTrackReset) == 2)
    val otherTrack = ResultSession.onFrame(tappedOne, listOf(card(8, "46986414", 300f, 200f)), null, 600, 400)
    check("the same card put down again is identified again: no memory of the tap or the guess", ResultSession.artworkNumber(otherTrack) == null && artworkSheet(otherTrack).lines.size == 2)
    val leftView = ResultSession.onFrame(guessTwo, emptyList(), null, 600, 400)
    check("the card left the view: the sheet keeps its artwork", artworkSheet(leftView).stale && artworkSheet(leftView).selectedArtwork == 2)
    var manyGuesses = SessionState(shownTrackId = 100)
    for (track in 1..30) {
        manyGuesses = ResultSession.withGuess(manyGuesses, track, ArtworkGuess(0, 0.5f, 0.2f, true))
    }
    check("old guesses are dropped", manyGuesses.guesses.size == 16 && manyGuesses.guesses.containsKey(30) && !manyGuesses.guesses.containsKey(1))

    // --- a card with three lines: completing a line moves to the next open line after it ---
    val threeLines = listOfEntries(entry(0, "777", 1, rarity = "C"), entry(1, "777", 1, rarity = "R"), entry(2, "777", 1, rarity = "SR"))
    var threeSession = ResultSession.onFrame(SessionState(), listOf(card(1, "777", 300f, 200f)), null, 600, 400)
    threeSession = ResultSession.selectEntry(threeSession, 1)
    var threeValidation = ValidationState.EMPTY.withValidated(threeLines.entries[1])!!
    var threeSheet = ResultSheetBuilder.build(threeSession, threeLines, threeValidation, null, settings) as CardSheet
    check("middle line completed: the line after it is shown", threeSheet.lines.size == 2 && threeSheet.selected!!.entryIndex == 2)
    threeSession = ResultSession.selectEntry(threeSession, 2)
    threeValidation = threeValidation.withValidated(threeLines.entries[2])!!
    threeSheet = ResultSheetBuilder.build(threeSession, threeLines, threeValidation, null, settings) as CardSheet
    check("last line completed: back to the first open line", threeSheet.lines.size == 1 && threeSheet.selected!!.entryIndex == 0)

    // --- substandard ---
    session = ResultSession.onFrame(session, listOf(card(2, "34541863", 100f, 100f)), null, 600, 400)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("substandard line", sheet.selected!!.substandard && sheet.selected!!.remaining == 3)
    check("substandard shows the owned copies", sheet.selected!!.details.any { it.label == "You own" && it.value.contains("condition PL, rarity C") })
    check("new card resets the chosen line", session.selectedEntryIndex == null)

    // --- not needed, no list, no card data ---
    session = ResultSession.onFrame(session, listOf(card(3, "89631139", 100f, 100f)), null, 600, 400)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("any-artwork card with one image", sheet.kind == SheetKind.NEEDED && sheet.largeImageId == "89631139")
    session = ResultSession.onFrame(session, listOf(card(4, "55555555", 100f, 100f)), null, 600, 400)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("not in the list", sheet.kind == SheetKind.NOT_NEEDED && sheet.largeImageId == null && sheet.names.primary == "Label 55555555")
    sheet = ResultSheetBuilder.build(session, null, ValidationState.EMPTY, null, settings) as CardSheet
    check("no list, no card data", sheet.kind == SheetKind.NO_LIST && sheet.artworkImageIds.isEmpty())
    val frenchCatalog = catalogOf(
        "{\"data\":[{\"id\":46986414,\"name\":\"Dark Magician\",\"card_images\":[{\"id\":1}],\"misc_info\":[{\"konami_id\":4000}]}]}",
        listOf("en", "fr"),
        mapOf("en" to "{\"Dark Magician\":[4000]}", "fr" to "{\"Magicien Sombre\":[4000]}"),
    )
    session = ResultSession.onFrame(session, listOf(card(5, "46986414", 100f, 100f)), null, 600, 400)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, frenchCatalog, settings) as CardSheet
    check("two languages", sheet.names.primary == "Magicien Sombre" && sheet.names.secondary == "Dark Magician")
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, frenchCatalog, DisplaySettings("fr", null)) as CardSheet
    check("one language", sheet.names.secondary == null)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, frenchCatalog, DisplaySettings("fr", "fr")) as CardSheet
    check("same language twice shows one name", sheet.names.secondary == null)

    // --- persistence and selection ---
    session = ResultSession.onFrame(SessionState(), listOf(card(1, "46986414", 300f, 200f), card(2, "34541863", 100f, 100f)), null, 600, 400)
    check("nearest to the centre wins", session.currentTrackId == 1 && session.lastCard!!.passcode == "46986414")
    session = ResultSession.selectTrack(session, 2, listOf(card(1, "46986414", 300f, 200f), card(2, "34541863", 100f, 100f)))
    check("tapped card is shown", session.currentTrackId == 2 && session.selectedTrackId == 2)
    session = ResultSession.onFrame(session, listOf(card(1, "46986414", 300f, 200f), card(2, "34541863", 101f, 100f)), null, 600, 400)
    check("tapped card stays while in view", session.currentTrackId == 2)
    session = ResultSession.onFrame(session, listOf(card(1, "46986414", 300f, 200f)), null, 600, 400)
    check("tapped card left: back to the nearest", session.currentTrackId == 1 && session.selectedTrackId == null)
    session = ResultSession.onFrame(session, emptyList(), UnsureCandidate("x", 2), 600, 400)
    sheet = ResultSheetBuilder.build(session, list, ValidationState.EMPTY, database, settings) as CardSheet
    check("empty view keeps the last card as last seen", sheet.stale && sheet.passcode == "46986414")
    check("tap on an unidentified track changes nothing", ResultSession.selectTrack(session, 99, emptyList()) === session)

    // --- marks and summary ---
    val identified = listOf(
        card(1, "46986414", 0f, 0f), card(2, "34541863", 0f, 0f), card(3, "55555555", 0f, 0f), card(4, "89631139", 0f, 0f),
    )
    val marks = BoxMarks.marksFor(identified, list, ValidationState.EMPTY)
    check("needed mark counts all lines", marks[1]!!.kind == MarkKind.NEEDED && marks[1]!!.text == "x3")
    check("substandard mark", marks[2]!!.kind == MarkKind.SUBSTANDARD && marks[2]!!.text == "sub")
    check("not needed mark", marks[3]!!.kind == MarkKind.NOT_NEEDED && marks[3]!!.text == "no")
    check("done mark", BoxMarks.markFor("46986414", list, validation).kind == MarkKind.DONE)
    check("no list mark has no text", BoxMarks.markFor("1", null, ValidationState.EMPTY).text == "")
    check("summary text", BoxMarks.summarize(marks.values).text() == "4 cards: 2 needed, 1 substandard, 1 not needed")

    // --- wanted cards without classifier label ---
    val labelsForTest = listOf("Dark-Magician-46986414", "Blue-Eyes-White-Dragon-89631139", "Two-Words-Name-0034541863")
    check("cards without label are found", UnrecognisableCards.find(list, labelsForTest) == listOf("11901678", "22910685"))
    check("a label with an alternate artwork code is not unrecognisable with the catalog, but is without it",
        "46986414" !in UnrecognisableCards.find(list, listOf("Dark Magician-46986415"), database) && "46986414" in UnrecognisableCards.find(list, listOf("Dark Magician-46986415")))
    check("labels not loaded: nothing reported", UnrecognisableCards.find(list, emptyList()).isEmpty() && UnrecognisableCards.find(null, labelsForTest).isEmpty())

    // --- hit test ---
    val box = card(7, "1", 100f, 100f)
    check("point inside", BoxHitTest.contains(box.corners, 110f, 90f))
    check("point outside", !BoxHitTest.contains(box.corners, 200f, 100f))
    val overlapping = listOf(card(1, "1", 100f, 100f), card(2, "2", 140f, 100f))
    check("overlap: nearest centre", BoxHitTest.trackAt(overlapping, 130f, 100f) == 2 && BoxHitTest.trackAt(overlapping, 500f, 5f) == null)

    println("$checks checks, $failures failures")
    if (failures > 0) {
        exitProcess(1)
    }
}
