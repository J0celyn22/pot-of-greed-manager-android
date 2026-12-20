import io.github.j0celyn22.potofgreedmanager.wanted.CodeResolver
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListConverter
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListParser
import io.github.j0celyn22.potofgreedmanager.wanted.CompactSection
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListException
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListReader
import io.github.j0celyn22.potofgreedmanager.wanted.WantedStatus
import java.io.File
import kotlin.system.exitProcess

private var checkCount = 0
private var failureCount = 0

private fun check(name: String, condition: Boolean) {
    checkCount++
    if (!condition) {
        failureCount++
        println("FAIL: $name")
    }
}

private fun refused(text: String): String? {
    return try {
        CompactListParser.parse(text)
        null
    } catch (error: WantedListException) {
        error.message
    }
}

private const val HEADER = "#OuicheList compact format 2\n"

fun main(arguments: Array<String>) {
    // Grammar: multiplier, artwork, condition, rarity
    val grammar = CompactListParser.parse(
        HEADER + "#missing\n12345678\n3x23456789\n3x34567890,*2|NM|R\n45678901,*3\n56789012|EX|\n67890123||SR\n78901234|||\n#upgrade\n2x89012345|PL|C\n",
    )
    check("grammar: 7 lines in missing + 1 upgrade", grammar.lines.size == 8)
    check("grammar: no problem", grammar.problems.isEmpty())
    check("grammar: plain code, count 1", grammar.lines[0].code == "12345678" && grammar.lines[0].count == 1 && grammar.lines[0].artwork == null)
    check("grammar: multiplier", grammar.lines[1].count == 3 && grammar.lines[1].code == "23456789")
    check("grammar: all fields", grammar.lines[2].count == 3 && grammar.lines[2].artwork == 2 && grammar.lines[2].condition == "NM" && grammar.lines[2].rarity == "R")
    check("grammar: artwork only", grammar.lines[3].artwork == 3 && grammar.lines[3].condition == null)
    check("grammar: condition only", grammar.lines[4].condition == "EX" && grammar.lines[4].rarity == null)
    check("grammar: rarity only", grammar.lines[5].condition == null && grammar.lines[5].rarity == "SR")
    check("grammar: empty fields", grammar.lines[6].condition == null && grammar.lines[6].rarity == null)
    check("grammar: upgrade section", grammar.lines[7].section == CompactSection.UPGRADE && grammar.lines[7].count == 2 && grammar.lines[7].condition == "PL")
    check("grammar: missing section", grammar.lines[0].section == CompactSection.MISSING)
    check("grammar: line numbers", grammar.lines[0].lineNumber == 3 && grammar.lines[7].lineNumber == 11)

    // The edition (print code) is the optional fourth field
    val edition = CompactListParser.parse(HEADER + "#missing\n2x34567890,*2|NM|R|LOB-EN005\n45678901|||LOB-EN006\n56789012|EX|\n67890123|EX|R|\n")
    check("edition: fourth field read", edition.lines[0].printCode == "LOB-EN005" && edition.lines[0].condition == "NM" && edition.lines[0].rarity == "R" && edition.lines[0].artwork == 2)
    check("edition: alone", edition.lines[1].printCode == "LOB-EN006" && edition.lines[1].condition == null && edition.lines[1].rarity == null)
    check("edition: absent or empty means any edition", edition.lines[2].printCode == null && edition.lines[3].printCode == null && edition.problems.isEmpty())
    check("edition: reaches the entry", CompactListConverter.toWantedList(edition, "", null).entries[0].printCode == "LOB-EN005")

    // Print codes, raw codes, the multiplier cannot be confused with a code
    val codes = CompactListParser.parse(HEADER + "#missing\n15AX-JPY01\n2x15AX-JPY01,*2|NM|R\nLOB-EN005\n20xnull\nx123\n")
    check("codes: print code with digits first", codes.lines[0].code == "15AX-JPY01" && codes.lines[0].count == 1)
    check("codes: multiplier then print code", codes.lines[1].code == "15AX-JPY01" && codes.lines[1].count == 2 && codes.lines[1].artwork == 2)
    check("codes: print code", codes.lines[2].code == "LOB-EN005")
    check("codes: raw text null is read as a code", codes.lines[3].code == "null" && codes.lines[3].count == 20)
    check("codes: x without digits is a code", codes.lines[4].code == "x123" && codes.lines[4].count == 1)
    check("codes: no problem", codes.problems.isEmpty())

    // Layout: BOM, CRLF, CR, blank lines, spaces, unknown directives, section case
    val layout = CompactListParser.parse("\uFEFF\r\n" + "#OuicheList compact format 2\r\n\r\n#Missing\r\n  11111111  \r\n\r\n#comment: something\r\n#Upgrade\r\n22222222|NM|R\r\n")
    check("layout: BOM and blank first line", layout.lines.size == 2)
    check("layout: spaces trimmed", layout.lines[0].code == "11111111")
    check("layout: unknown # line ignored and kept", layout.ignoredDirectives == listOf("#comment: something"))
    check("layout: sections case-insensitive", layout.lines[1].section == CompactSection.UPGRADE)
    check("layout: old Mac line ends", CompactListParser.parse(HEADER.trim() + "\r#missing\r12345678\r").lines.size == 1)
    check("layout: empty sections", CompactListParser.parse(HEADER + "#missing\n#upgrade\n").lines.isEmpty())
    check("layout: no section header at all", CompactListParser.parse(HEADER).lines.isEmpty())
    check("layout: duplicates kept", CompactListParser.parse(HEADER + "#missing\n12345678\n12345678\n").lines.size == 2)

    // Lines that cannot be read are reported, not dropped, and do not stop the reading
    val bad = CompactListParser.parse(
        HEADER + "12345678\n#missing\n0x12345678\n3x\nDark Magician\n12345678,*0\n12345678,*x\n12345678,*100\n12345678,O\n12345678,*2,+\n999999999999x1234\n34567890|NM|R\n",
    )
    check("bad: a good line after the bad ones is read", bad.lines.size == 1 && bad.lines[0].code == "34567890")
    check("bad: 10 problems", bad.problems.size == 10)
    check("bad: line before section kept with its text", bad.problems[0].text == "12345678" && bad.problems[0].lineNumber == 2)
    check("bad: count 0", bad.problems.any { it.text.startsWith("0x") })
    check("bad: empty code", bad.problems.any { it.text == "3x" })
    check("bad: code with a space", bad.problems.any { it.text == "Dark Magician" })
    check("bad: artwork 0, not a number, 100", bad.problems.count { it.reason.startsWith("artwork") } == 3)
    check("bad: unknown flags", bad.problems.count { it.reason.startsWith("unknown flag") } == 2)
    check("bad: count beyond Int", bad.problems.any { it.text.startsWith("9999") })
    check("count: 100000 copies are accepted", CompactListParser.parse(HEADER + "#missing\n100000x12345678\n2147483647x1\n").lines.map { it.count } == listOf(100000, Int.MAX_VALUE))

    // File refused as a whole
    check("refused: empty file", refused("") != null && refused("\n \n") != null)
    check("refused: JSON file", refused("{\"format\":\"pot-of-greed-ouichelist-mobile\"}") != null)
    check("refused: detailed file", refused("#OuicheList format 2\n===Collection====\n") != null)
    val newer = CompactListParser.parse("#OuicheList compact format 4\n#missing\n2x12345678|NM|R|LOB-EN005\n")
    check("newer format: read as the known one, with a warning", refused("#OuicheList compact format 4\n") == null && newer.warnings.size == 1 && newer.warnings[0].contains("format 4") && newer.lines.size == 1 && newer.lines[0].printCode == "LOB-EN005")
    val desktopThree = CompactListParser.parse("#OuicheList compact format 3\n#Missing\n12345678\n3x23456789,*2|NM|R\n#Upgrade\n2x34567890|PL|C\n")
    check("format 3 (Desktop, S4-90): capitalised sections, no warning", desktopThree.warnings.isEmpty() && desktopThree.lines.map { it.section } == listOf(CompactSection.MISSING, CompactSection.MISSING, CompactSection.UPGRADE) && desktopThree.lines[1].count == 3 && desktopThree.lines[1].artwork == 2 && desktopThree.problems.isEmpty() && desktopThree.ignoredDirectives.isEmpty())
    check("newer format: the warning reaches the list", CompactListConverter.toWantedList(newer, "", null).notes == newer.warnings)
    check("known format: no warning", CompactListParser.parse(HEADER + "#missing\n1\n").warnings.isEmpty())
    check("refused: version 1", refused("#OuicheList compact format 1\n") != null)
    check("refused: version not a number", refused("#OuicheList compact format two\n") != null)

    // Converter
    val resolver = CodeResolver { code -> if (code == "LOB-EN005") "46986414" else if (code == "46986415") "46986414" else null }
    val converted = CompactListConverter.toWantedList(
        CompactListParser.parse(HEADER + "#missing\n0046986414\n2x46986415,*2\nLOB-EN005|NM|R\nXXX-EN001\n20xnull\n000\n3x12345678\n#upgrade\n99999999|GD|C\nbad line\n"),
        "2026-12-12",
        resolver,
    )
    check("converter: entries", converted.entries.size == 5)
    check("converter: leading zeros removed", converted.entries[0].passcode == "46986414")
    check("converter: image id mapped to the main pass code", converted.entries[1].passcode == "46986414" && converted.entries[1].artwork == 2 && converted.entries[1].count == 2)
    check("converter: print code resolved", converted.entries[2].passcode == "46986414" && converted.entries[2].condition == "NM" && converted.entries[2].rarity == "R")
    check("converter: unknown pass code kept", converted.entries[3].passcode == "12345678" && converted.entries[3].count == 3)
    check("converter: upgrade is substandard", converted.entries[4].status == WantedStatus.SUBSTANDARD && converted.entries[4].condition == "GD")
    check("converter: unresolved lines", converted.unresolved.map { it.line.code } == listOf("XXX-EN001", "null", "000"))
    check("converter: unresolved copies", converted.unresolvedCopies() == 22)
    check("converter: problem counted", converted.problems.size == 1 && converted.skippedEntries == 1)
    check("converter: no origin, no owned copies", converted.entries.all { it.origins.isEmpty() && it.ownedCopies.isEmpty() && it.printCode == null })
    check("converter: all copies of one card found by passcode", converted.entriesForPasscode("46986414").size == 3)
    check("converter: total copies", converted.totalCopies() == 1 + 2 + 1 + 3 + 1)
    check("converter: no resolver, print code is unresolved", CompactListConverter.toWantedList(CompactListParser.parse(HEADER + "#missing\nLOB-EN005\n123\n"), "", null).unresolved.size == 1)

    // Entry indexes are the line positions, so resolving a line later changes no other index (validated counts depend on it)
    val textForIndex = CompactListParser.parse(HEADER + "#missing\nLOB-EN005\n111\n222|NM|R\n")
    val before = CompactListConverter.toWantedList(textForIndex, "", null)
    val after = CompactListConverter.toWantedList(textForIndex, "", CodeResolver { code -> if (code == "LOB-EN005") "46986414" else null })
    check("index: an unresolved line leaves a gap", before.entries.map { it.index } == listOf(1, 2))
    check("index: resolving it later keeps the others where they were", after.entries.map { it.index } == listOf(0, 1, 2) && after.entries.filter { it.index != 0 }.map { it.passcode } == before.entries.map { it.passcode })

    // Format detection
    val json = "{\"format\":\"pot-of-greed-ouichelist-mobile\",\"format_version\":1,\"exported_at\":\"2026-12-12T00:00:00Z\",\"entries\":[{\"passcode\":\"123\",\"count\":2,\"status\":\"missing\"}]}"
    check("reader: compact file recognised, with and without BOM", WantedListReader.isCompact(HEADER + "#missing\n1\n") && WantedListReader.isCompact("\uFEFF\n" + HEADER) && !WantedListReader.isCompact(json))
    check("reader: compact file read, date given by the caller", WantedListReader.parse(HEADER + "#missing\n2x123\n", null, "2026-12-12").let { it.entries.size == 1 && it.exportedAt == "2026-12-12" && it.totalCopies() == 2 })
    check("reader: the old JSON export is no longer read", try { WantedListReader.parse(json, null, ""); false } catch (error: WantedListException) { true })
    check("reader: neither format is refused", try { WantedListReader.parse("hello", null, ""); false } catch (error: WantedListException) { true })

    // The real file written by the Desktop (optional argument)
    val path = arguments.firstOrNull()
    if (path != null && File(path).exists()) {
        val real = CompactListParser.parse(File(path).readText(Charsets.UTF_8))
        println("real file: ${real.lines.size} lines, ${real.lines.sumOf { it.count }} copies, ${real.lines.count { it.artwork != null }} artwork lines (these figures change with the list; only the invariants below are checked)")
        check("real file: every line is read", real.lines.isNotEmpty() && real.lines.all { it.count >= 1 })
        check("real file: no problem", real.problems.isEmpty())
        check("real file: upgrade empty", real.lines.none { it.section == CompactSection.UPGRADE })
        val list = CompactListConverter.toWantedList(real, "", null)
        check("real file: one unresolved line, 20 copies (the text null)", list.unresolved.size == 1 && list.unresolvedCopies() == 20 && list.unresolved[0].line.code == "null")
        check("real file: every other line is an entry", list.entries.size + list.unresolved.size == real.lines.size)
    } else {
        println("(no real file given: pass the path of OuicheListCompact.txt as argument)")
    }

    println("$checkCount checks, $failureCount failed")
    if (failureCount > 0) {
        exitProcess(1)
    }
}
