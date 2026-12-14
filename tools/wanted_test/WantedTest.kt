package io.github.j0celyn22.potofgreedmanager.wanted

import io.github.j0celyn22.potofgreedmanager.scan.CardLabel
import java.io.File

/**
 * Tests of the mobile export reader and of the result texts. Arguments: sample file, labels.json.
 * Compile together with the sources of scan/ (CardLabel only) and wanted/.
 */
private var failures = 0

private fun check(condition: Boolean, message: String) {
    println((if (condition) "PASS " else "FAIL ") + message)
    if (!condition) {
        failures++
    }
}

private fun rejects(text: String): String? {
    return try {
        WantedListParser.parse(text)
        null
    } catch (error: WantedListException) {
        error.message
    }
}

private fun file(entriesJson: String, header: String = "\"format\":\"pot-of-greed-ouichelist-mobile\",\"format_version\":1,\"exported_at\":\"2026-12-03T00:00:00Z\""): String {
    return "{$header,\"entries\":[$entriesJson]}"
}

private const val VALID_ENTRY = "{\"passcode\":\"123\",\"count\":1,\"status\":\"missing\"}"

fun main(arguments: Array<String>) {
    val sampleText = File(arguments[0]).readText(Charsets.UTF_8)
    val labels = MiniJson.parse(File(arguments[1]).readText(Charsets.UTF_8)) as List<*>
    // MiniJson
    check(MiniJson.parse("{\"a\":[1,-2,3.5,1e2,true,false,null,\"x\\n\\u00e9\\\"\"]}") == mapOf("a" to listOf(1L, -2L, 3.5, 100.0, true, false, null, "x\n\u00e9\"")), "J1 values and escapes")
    check(MiniJson.parse("\uFEFF [] ") == emptyList<Any?>(), "J2 BOM and whitespace")
    for (bad in listOf("", "{", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "[1] x", "\"abc", "[01x]", "{'a':1}", "[\"\\q\"]", "\"a\u0001\"")) {
        check(try { MiniJson.parse(bad); false } catch (error: WantedListException) { true }, "J3 rejects ${bad.replace("\u0001", "<ctrl>")}")
    }
    check(try { MiniJson.parse("[".repeat(100)); false } catch (error: WantedListException) { true }, "J4 deep nesting rejected, no stack overflow")
    // Sample file
    val sample = WantedListParser.parse(sampleText)
    check(sample.entries.size == 6 && sample.skippedEntries == 0 && sample.exportedAt == "2026-12-03T18:30:00Z", "S1 sample: 6 entries, none skipped")
    check(sample.totalCopies() == 9, "S2 total copies ${sample.totalCopies()} (expected 9)")
    val darkMagician = sample.entriesForPasscode("46986414")
    check(darkMagician.size == 2 && darkMagician[0].rarity == "SR" && darkMagician[0].artwork == null && darkMagician[1].artwork == 2 && darkMagician[1].condition == "EX", "S3 two rows for the same passcode, file order kept")
    check(darkMagician[1].printCode == "LOB-EN005" && darkMagician[0].printCode == null, "S3b print_code read when present, null otherwise")
    check(sample.entriesForPasscode("046986414").size == 2 && sample.entriesForPasscode("0").isEmpty(), "S4 lookup ignores leading zeros; unknown passcode = empty")
    val cell = sample.entriesForPasscode("34541863").single()
    check(cell.status == WantedStatus.SUBSTANDARD && cell.count == 3 && cell.condition == "NM", "S5 substandard status")
    val king = sample.entriesForPasscode("22910685").single()
    check(king.origins.size == 1 && king.origins[0].collection == null && king.origins[0].deck == "Zombie Deck", "S6 standalone deck origin")
    // Rejections of the whole file
    check(rejects("[]") != null, "R1 array instead of object")
    check(rejects(file(VALID_ENTRY, "\"format\":\"other\",\"format_version\":1,\"exported_at\":\"x\"")) != null, "R2 wrong format")
    check(rejects(file(VALID_ENTRY, "\"format\":\"pot-of-greed-ouichelist-mobile\",\"format_version\":2,\"exported_at\":\"x\""))?.contains("newer") == true, "R3 newer version asks for an update")
    check(rejects(file(VALID_ENTRY, "\"format\":\"pot-of-greed-ouichelist-mobile\",\"exported_at\":\"x\"")) != null, "R4 version missing")
    check(rejects("{\"format\":\"pot-of-greed-ouichelist-mobile\",\"format_version\":1,\"exported_at\":\"x\"}") != null, "R5 entries missing")
    check(rejects(file(VALID_ENTRY)) == null, "R6 minimal valid file")
    // Invalid entries are skipped and counted, valid ones kept
    val mixed = WantedListParser.parse(file(listOf(
        VALID_ENTRY,
        "{\"passcode\":\"abc\",\"count\":1,\"status\":\"missing\"}",
        "{\"passcode\":\"5\",\"count\":0,\"status\":\"missing\"}",
        "{\"passcode\":\"5\",\"count\":1,\"status\":\"owned\"}",
        "{\"passcode\":\"5\",\"count\":1,\"status\":\"missing\",\"artwork\":\"2\"}",
        "{\"count\":1,\"status\":\"missing\"}",
        "42",
        "{\"passcode\":\"007\",\"count\":2,\"status\":\"missing\",\"artwork\":3,\"condition\":\"\",\"origins\":[{},5,{\"deck\":\"D\"}],\"names\":{\"en\":\"ignored\"}}",
    ).joinToString(",")))
    check(mixed.entries.size == 2 && mixed.skippedEntries == 6, "E1 6 invalid entries skipped, 2 kept (kept ${mixed.entries.size}, skipped ${mixed.skippedEntries})")
    val kept = mixed.entriesForPasscode("7").single()
    check(kept.passcode == "7" && kept.artwork == 3 && kept.condition == null && kept.origins.size == 1 && kept.origins[0].deck == "D", "E2 leading zeros stripped, empty strings = absent, bad origin items ignored, unknown field names ignored")
    check(mixed.entries[1].index == 7, "E3 index = position in the file")
    // Result texts
    val wantedBlock = ResultDescriber.describe(CardLabel.parse("Dark-Magician-46986414"), sample, ValidationState.EMPTY)
    check(wantedBlock.kind == ResultKind.WANTED && wantedBlock.title == "Dark Magician", "T1 title is the label name (${wantedBlock.title})")
    check(wantedBlock.lines.map { it.text } == listOf(
        "x2 left | Spellcasters > Main; Spellcasters > Side | rarity SR",
        "x1 left | Spellcasters (collection cards) | condition EX or better | edition LOB-EN005 | artwork #2 required",
    ), "T2 entry lines: ${wantedBlock.lines}")
    val notWanted = ResultDescriber.describe(CardLabel.parse("Dark-Magician-Girl-38033121"), sample, ValidationState.EMPTY)
    check(notWanted.kind == ResultKind.NOT_WANTED && notWanted.lines.map { it.text } == listOf("NOT in the OuicheList") && !notWanted.lines[0].canValidate && notWanted.title == "Dark Magician Girl", "T3 not wanted")
    check(ResultDescriber.describe(CardLabel.parse("Dark-Magician-46986414"), null, ValidationState.EMPTY).lines.map { it.text } == listOf("no OuicheList imported"), "T4 no list imported")
    check(ResultDescriber.describeEntry(cell, ValidationState.EMPTY) == "x3 left | Cell Tribe > Cell Deck | you own: condition PL, rarity C; condition EX, rarity ? | condition NM or better", "T5 substandard line with owned copies: ${ResultDescriber.describeEntry(cell, ValidationState.EMPTY)}")
    check(ResultDescriber.describeEntry(sample.entriesForPasscode("89631139").single(), ValidationState.EMPTY) == "x1 left | no origin", "T6 no origin")
    // Owned copies of a substandard entry
    check(cell.ownedCopies.size == 2 && cell.ownedCopies[0].condition == "PL" && cell.ownedCopies[1].rarity == null, "T7 owned copies read")
    val noOwnedInfo = WantedListParser.parse(file("{\"passcode\":\"5\",\"count\":1,\"status\":\"substandard\"}")).entries.single()
    check(ResultDescriber.describeEntry(noOwnedInfo, ValidationState.EMPTY) == "x1 left | no origin | you own a lower quality copy", "T8 substandard without owned info: ${ResultDescriber.describeEntry(noOwnedInfo, ValidationState.EMPTY)}")
    // Validation
    val darkMagicianFirst = darkMagician[0]
    val darkMagicianSecond = darkMagician[1]
    val afterOne = ValidationState.EMPTY.withValidated(darkMagicianFirst)!!
    check(afterOne.remaining(darkMagicianFirst) == 1 && afterOne.remaining(darkMagicianSecond) == 1 && ValidationState.EMPTY.remaining(darkMagicianFirst) == 2, "V1 validating one copy: remaining 2 to 1, other line and old state untouched")
    val afterTwo = afterOne.withValidated(darkMagicianFirst)!!
    check(afterTwo.remaining(darkMagicianFirst) == 0 && afterTwo.withValidated(darkMagicianFirst) == null, "V2 at 0 remaining nothing more can be validated")
    check(ResultDescriber.describeEntry(darkMagicianFirst, afterTwo) == "done (2 of 2) | Spellcasters > Main; Spellcasters > Side | rarity SR", "V3 done line: ${ResultDescriber.describeEntry(darkMagicianFirst, afterTwo)}")
    val blockPartlyDone = ResultDescriber.describe(CardLabel.parse("Dark-Magician-46986414"), sample, afterTwo)
    check(blockPartlyDone.kind == ResultKind.WANTED && !blockPartlyDone.lines[0].canValidate && blockPartlyDone.lines[1].canValidate && blockPartlyDone.lines[1].entryIndex == darkMagicianSecond.index, "V4 one line done, the other still validatable")
    val allDone = afterTwo.withValidated(darkMagicianSecond)!!
    check(ResultDescriber.describe(CardLabel.parse("Dark-Magician-46986414"), sample, allDone).kind == ResultKind.DONE, "V5 every line validated: DONE")
    val fingerprint = ValidationState.fingerprintOf(sampleText)
    val stored = afterTwo.toJson(fingerprint)
    val restored = ValidationState.fromJson(stored, fingerprint, sample)
    check(restored.remaining(darkMagicianFirst) == 0 && restored.remaining(darkMagicianSecond) == 1, "V6 save then reload gives the same counts ($stored)")
    check(ValidationState.fromJson(stored, ValidationState.fingerprintOf(sampleText + " "), sample).remaining(darkMagicianFirst) == 2, "V7 state of another file is ignored")
    check(ValidationState.fromJson("not json", fingerprint, sample).remaining(darkMagicianFirst) == 2, "V8 damaged state file gives an empty state")
    val tampered = "{\"fingerprint\":\"$fingerprint\",\"validated\":{\"${darkMagicianFirst.index}\":99,\"77\":3,\"x\":1,\"${darkMagicianSecond.index}\":-2}}"
    val clamped = ValidationState.fromJson(tampered, fingerprint, sample)
    check(clamped.remaining(darkMagicianFirst) == 0 && clamped.remaining(darkMagicianSecond) == 1, "V9 counts clamped, unknown or invalid keys and negative values dropped")
    check(ValidationState.fingerprintOf("a") != ValidationState.fingerprintOf("b") && ValidationState.fingerprintOf(sampleText) == fingerprint, "V10 fingerprint stable and sensitive")
    // labels.json: every label gives a numeric passcode that the parser's normalisation leaves unchanged
    var badLabels = 0
    for (label in labels) {
        val passcode = CardLabel.parse(label as String).passcode
        if (passcode.isEmpty() || !passcode.all { it in '0'..'9' } || WantedListParser.normalizePasscode(passcode) != passcode) {
            badLabels++
        }
    }
    check(badLabels == 0, "L1 all ${labels.size} labels end in a plain numeric passcode ($badLabels bad)")
    // Speed: 5000 entries
    val big = file((1..5000).joinToString(",") { "{\"passcode\":\"${100000 + it}\",\"count\":1,\"status\":\"missing\",\"origins\":[{\"collection\":\"C\",\"deck\":\"D\"}]}" })
    val start = System.nanoTime()
    val bigList = WantedListParser.parse(big)
    val millis = (System.nanoTime() - start) / 1_000_000
    check(bigList.entries.size == 5000 && bigList.entriesForPasscode("100042").size == 1, "P1 5000 entries parsed in $millis ms (JVM)")
    println(if (failures == 0) "\nALL PASS" else "\n$failures FAILURE(S)")
    if (failures != 0) {
        kotlin.system.exitProcess(1)
    }
}
