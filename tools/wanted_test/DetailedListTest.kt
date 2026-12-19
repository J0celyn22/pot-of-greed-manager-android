import io.github.j0celyn22.potofgreedmanager.wanted.CodeResolver
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListConverter
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListParser
import io.github.j0celyn22.potofgreedmanager.wanted.DetailedAttacher
import io.github.j0celyn22.potofgreedmanager.wanted.DetailedListParser
import io.github.j0celyn22.potofgreedmanager.wanted.ImportSelection
import io.github.j0celyn22.potofgreedmanager.wanted.SlotStatus
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListException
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

private fun refused(action: () -> Unit): Boolean {
    return try {
        action()
        false
    } catch (error: WantedListException) {
        true
    }
}

private val DETAILED = """
#OuicheList format 3
===Dragons========
---Blue Eyes------------
#main
111,D|NM|R
111,OD|NM|R
#extra
222,*2SD|NM||tag one;tag two|PL|C
!side
333
##
---Red Eyes------------
#main
111|NM|R
---Collection----------
111|NM|R
444,+
===Staples========
#Global
---Collection----------
111|NM|R
===Decks===============
---Solo-------
#main
LOB-EN005,*1
222,S*2|NM|||GD
#Available
999,O
""".trimIndent()

private val COMPACT = """
#OuicheList compact format 3
#Missing
2x111|NM|R
333
444
555|||LOB-EN005
#Upgrade
2x222,*2|NM
""".trimIndent()

private val RESOLVER = CodeResolver { code -> if (code == "LOB-EN005") "555" else null }

private fun originsOf(list: WantedList, passcode: String): List<String> {
    return list.entriesForPasscode(passcode).single().origins.map { "${it.collection}/${it.deck}" }
}

fun main(arguments: Array<String>) {
    val detailed = DetailedListParser.parse("\uFEFF" + DETAILED)
    check("parse: slots, Available not read", detailed.slots.size == 10 && detailed.problems.isEmpty())
    check("parse: names", detailed.slots[0].collection == "Dragons" && detailed.slots[0].deck == "Blue Eyes")
    check("parse: own cards", detailed.slots[5].collection == "Dragons" && detailed.slots[5].deck == null)
    check("parse: standalone deck", detailed.slots[8].collection == null && detailed.slots[8].deck == "Solo")
    check("parse: owned flag", detailed.slots[1].status == SlotStatus.OWNED)
    val substandard = detailed.slots[2]
    check("parse: substandard", substandard.status == SlotStatus.SUBSTANDARD && substandard.artwork == 2 && substandard.condition == "NM" && substandard.rarity == null)
    check("parse: owned copy", substandard.ownedCondition == "PL" && substandard.ownedRarity == "C")
    check("parse: flags in any order", detailed.slots[9].artwork == 2 && detailed.slots[9].status == SlotStatus.SUBSTANDARD)
    check("parse: old Global marker", DetailedListParser.parse(DETAILED.replace("#Global", "#Loose")).slots.size == 10)
    check("parse: Windows line ends", DetailedListParser.parse(DETAILED.replace("\n", "\r\n")).slots.size == 10)
    val damaged = DetailedListParser.parse(DETAILED.replace("333", "333,Z"))
    check("parse: unreadable line reported", damaged.slots.size == 9 && damaged.problems.single().text == "333,Z")
    check("refused: no Available section", refused { DetailedListParser.parse(DETAILED.substringBefore("#Available")) })
    check("refused: older format", refused { DetailedListParser.parse(DETAILED.replace("format 3", "format 2")) })
    check("refused: compact file", refused { DetailedListParser.parse(COMPACT) })
    check("parse: newer format warns", DetailedListParser.parse(DETAILED.replace("format 3", "format 4")).warnings.size == 1)

    val compact = CompactListConverter.toWantedList(CompactListParser.parse(COMPACT), "", RESOLVER)
    val attached = DetailedAttacher.attach(compact, detailed, null, RESOLVER)
    check("attach: counts and indexes unchanged", attached.entries.map { it.count to it.index } == compact.entries.map { it.count to it.index })
    check("attach: every origin once, Global included", originsOf(attached, "111") == listOf("Dragons/Blue Eyes", "Dragons/Red Eyes", "Dragons/null", "Staples/null"))
    check("attach: print code slot, artwork 1 = any", originsOf(attached, "555") == listOf("null/Solo"))
    check("attach: upgrade origins", originsOf(attached, "222") == listOf("Dragons/Blue Eyes", "null/Solo"))
    val owned = attached.entriesForPasscode("222").single().ownedCopies.map { it.condition to it.rarity }
    check("attach: owned copies", owned == listOf("PL" to "C", "GD" to null))
    check("attach: same save", DetailedAttacher.DIFFERENT_SAVES_NOTE !in attached.notes && attached.hasDetails)
    val other = DetailedAttacher.attach(compact, DetailedListParser.parse(DETAILED.replace("444,+\n", "")), null, RESOLVER)
    check("attach: a line without slot is noticed", DetailedAttacher.DIFFERENT_SAVES_NOTE in other.notes)
    val stamped = DetailedListParser.parse(DETAILED.replace("format 3", "format 3\n#saved 2026-12-17 10:00"))
    check("attach: different stamps noticed", DetailedAttacher.DIFFERENT_SAVES_NOTE in DetailedAttacher.attach(compact, stamped, "2026-12-16 09:00", RESOLVER).notes)
    check("attach: equal stamps", DetailedAttacher.DIFFERENT_SAVES_NOTE !in DetailedAttacher.attach(compact, stamped, "2026-12-17 10:00", RESOLVER).notes)

    val both = ImportSelection.plan(listOf(DETAILED, COMPACT), false)
    check("import: both, any order", both.compactText == COMPACT && both.detailedText == DETAILED)
    check("import: compact alone", ImportSelection.plan(listOf(COMPACT), true).detailedText == null)
    check("import: detailed alone with a list", ImportSelection.plan(listOf(DETAILED), true).compactText == null)
    check("import: detailed alone without list", refused { ImportSelection.plan(listOf(DETAILED), false) })
    check("import: two compact", refused { ImportSelection.plan(listOf(COMPACT, COMPACT), false) })
    check("import: unknown file", refused { ImportSelection.plan(listOf("hello"), true) })
    check("import: three files", refused { ImportSelection.plan(listOf(COMPACT, DETAILED, DETAILED), true) })

    // Real files of one save (optional arguments: detailed, then compact)
    if (arguments.size >= 2 && File(arguments[0]).exists() && File(arguments[1]).exists()) {
        val realDetailed = DetailedListParser.parse(File(arguments[0]).readText(Charsets.UTF_8))
        val realCompact = CompactListConverter.toWantedList(CompactListParser.parse(File(arguments[1]).readText(Charsets.UTF_8)), "", null)
        val realAttached = DetailedAttacher.attach(realCompact, realDetailed, null, null)
        println("real files: ${realDetailed.slots.size} slots, ${realDetailed.problems.size} unreadable, ${realCompact.entries.size} entries, ${realAttached.entries.count { it.origins.isEmpty() }} without origin")
        realDetailed.problems.take(10).forEach { println("  line ${it.lineNumber}: ${it.text}") }
    } else {
        println("(no real files given: pass the paths of the detailed and the compact file)")
    }

    println("$checkCount checks, $failureCount failed")
    if (failureCount > 0) {
        exitProcess(1)
    }
}
