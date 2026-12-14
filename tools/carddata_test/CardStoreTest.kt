import io.github.j0celyn22.potofgreedmanager.carddata.source.BuildResult
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardIndexBuilder
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoOverlay
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.InMemoryCardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.JoinKind
import io.github.j0celyn22.potofgreedmanager.carddata.source.NameIndexReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.SourceCard
import io.github.j0celyn22.potofgreedmanager.carddata.source.SqlCardStore
import java.io.File
import java.io.StringReader
import java.sql.DriverManager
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

private const val BASE = """{"data":[
 {"id":46986414,"name":"Dark Magician","type":"Normal Monster","atk":2500,"card_images":[{"id":46986414},{"id":46986415},{"id":46986416}],"card_sets":[{"set_code":"LOB-EN005","set_rarity_code":"(UR)"}],"misc_info":[{"konami_id":4000,"tcg_date":"2002-03-08","formats":["TCG","OCG","Master Duel"]}]},
 {"id":5000,"name":"Blue-Eyes White Dragon","type":"Normal Monster","card_images":[{"id":89631139}],"misc_info":[{"tcg_date":"2002-03-08"}]},
 {"id":7000,"name":"Lonely Card","card_images":[{"id":7000},{"id":7001}]}
]}"""
private const val GENESYS = """{"data":[{"id":46986414,"name":"Dark Magician","type":"Normal Monster","atk":2500,"misc_info":[{"genesys_points":7,"tcg_date":"2002-03-09"}],"card_images":[{"id":46986414}]},{"id":99999,"name":"Not in base","card_images":[{"id":99999}]}]}"""
private const val ENGLISH = """{"Dark Magician":[4000,4001],"Blue-Eyes White Dragon":[89]}"""
private const val FRENCH = """{"Magicien Sombre":[4000,4001]}"""

private fun build(): Pair<BuildResult, List<SourceCard>> {
    val base = CardInfoReader.read(StringReader(BASE))
    val overlay = CardInfoReader.read(StringReader(GENESYS))
    val merged = CardInfoOverlay.merge(base, overlay, "genesys")
    check("overlay: one card matched, one unknown", merged.matched == 1 && merged.unknown == 1)
    val facts = merged.result.cards[0].facts
    check("overlay: new fact keeps its own key, marker added, same value not repeated", facts["misc_info.genesys_points"] == "7" && facts["overlay.genesys"] == "true" && !facts.containsKey("genesys.atk"))
    check("overlay: a fact with another value is kept under the format name, the base value stays", facts["misc_info.tcg_date"] == "2002-03-08" && facts["genesys.misc_info.tcg_date"] == "2002-03-09")
    check("overlay: formats array read", facts["misc_info.formats"] == "TCG|OCG|Master Duel")
    check("overlay: cards outside the format untouched", merged.result.cards[1].facts.none { it.key.startsWith("overlay.") })
    val result = CardIndexBuilder.build(merged.result, mapOf("en" to NameIndexReader.read(StringReader(ENGLISH)), "fr" to NameIndexReader.read(StringReader(FRENCH))), listOf("en", "fr"))
    return Pair(result, merged.result.cards)
}

private fun contract(label: String, open: () -> CardStore, reopen: (() -> CardStore)?) {
    val (result, cards) = build()
    val store = open()
    check("$label: empty store has no index and no meta", store.loadIndex() == null && store.meta("x") == null)
    store.saveIndex(result, cards)
    store.setMeta("cardinfo_version", "148.34")
    fun verify(opened: CardStore, where: String) {
        val loaded = opened.loadIndex()
        check("$label $where: index loaded", loaded != null && loaded.cardCount == 3 && loaded.languages == listOf("en", "fr"))
        if (loaded == null) {
            return
        }
        val magician = loaded.card("46986414")!!
        check("$label $where: artworks in order", magician.imageIds == listOf("46986414", "46986415", "46986416") && loaded.imageId("46986414", 2) == "46986415")
        check("$label $where: Konami IDs in claim order", magician.konamiIds == listOf(4000, 4001) && loaded.passcodeForKonamiId(4001) == "46986414")
        check("$label $where: names and fallback", loaded.displayName("46986414", "fr") == "Magicien Sombre" && loaded.displayName("5000", "fr") == "Blue-Eyes White Dragon")
        check("$label $where: join kinds", magician.joinKind == JoinKind.KONAMI_FIELD && loaded.card("5000")!!.joinKind == JoinKind.EXACT_NAME && loaded.card("7000")!!.joinKind == JoinKind.NONE)
        check("$label $where: image id lookup", loaded.passcodeForImageId("46986416") == "46986414" && loaded.passcodeForImageId("89631139") == "5000")
        check("$label $where: set codes", magician.setCodes == listOf("LOB-EN005"))
        check("$label $where: facts", opened.facts("46986414")["atk"] == "2500" && opened.facts("46986414")["misc_info.genesys_points"] == "7" && opened.facts("5000")["misc_info.tcg_date"] == "2002-03-08")
        check("$label $where: meta", opened.meta("cardinfo_version") == "148.34")
    }
    verify(store, "same store")

    store.putPrintCodes("LOB-EN", mapOf("005" to 4000, "006" to 6100))
    store.putPrintCodes("LOB-FR", mapOf("005" to 4001))
    check("$label: held sets", store.heldSetCodes() == setOf("LOB-EN", "LOB-FR"))
    check("$label: print code table", store.loadPrintCodeTable().konamiIdFor("LOB-EN006") == 6100 && store.loadPrintCodeTable().printCodeCount == 3)
    store.putPrintCodes("LOB-EN", mapOf("005" to 4000))
    check("$label: a changed set file replaces its rows", store.loadPrintCodeTable().konamiIdFor("LOB-EN006") == null && store.loadPrintCodeTable().printCodeCount == 2)
    store.removePrintCodes("LOB-FR")
    check("$label: removed set", store.heldSetCodes() == setOf("LOB-EN"))

    store.putKonamiAnswer(7777, "7000")
    store.putKonamiAnswer(8888, "5000")
    store.removeKonamiAnswer(8888)
    check("$label: Konami answers", store.konamiAnswers() == mapOf(7777 to "7000"))
    store.saveNegatives(mapOf("9248" to "148.34", "image/5" to "148.34"))
    store.saveNegatives(mapOf("9248" to "148.34"))
    check("$label: negatives replaced", store.loadNegatives() == mapOf("9248" to "148.34"))

    try {
        store.inTransaction {
            store.setMeta("cardinfo_version", "999")
            store.putKonamiAnswer(1, "1")
            throw IllegalStateException("simulated failure")
        }
    } catch (error: IllegalStateException) {
        // expected
    }
    check("$label: a failed transaction changes nothing", store.meta("cardinfo_version") == "148.34" && !store.konamiAnswers().containsKey(1))

    val smaller = CardIndexBuilder.build(CardInfoReader.read(StringReader("{\"data\":[{\"id\":5000,\"name\":\"Blue-Eyes White Dragon\",\"card_images\":[{\"id\":89631139}]}]}")), mapOf("en" to NameIndexReader.read(StringReader(ENGLISH))), listOf("en", "fr"))
    store.saveIndex(smaller, CardInfoReader.read(StringReader("{\"data\":[{\"id\":5000,\"name\":\"Blue-Eyes White Dragon\",\"card_images\":[{\"id\":89631139}]}]}")).cards)
    val reloaded = store.loadIndex()
    check("$label: saving again replaces everything", reloaded != null && reloaded.cardCount == 1 && reloaded.card("46986414") == null && store.facts("46986414").isEmpty())
    store.saveIndex(result, cards)

    if (reopen != null) {
        val again = reopen()
        verify(again, "after reopening the file")
        check("$label: other tables survive a reopen", again.heldSetCodes() == setOf("LOB-EN") && again.konamiAnswers() == mapOf(7777 to "7000") && again.loadNegatives() == mapOf("9248" to "148.34"))
    }
}

fun main(arguments: Array<String>) {
    contract("memory", { InMemoryCardStore() }, null)
    try {
        Class.forName("org.sqlite.JDBC")
    } catch (error: Throwable) {
        println("(the SQLite driver could not be loaded: ${error.javaClass.simpleName} ${error.message}. The SQL store was not tested. Newer sqlite-jdbc versions need slf4j-api on the class path; run_carddata_test.ps1 looks for both in Android Studio.)")
        println("$checkCount checks, $failureCount failed")
        exitProcess(if (failureCount > 0) 1 else 0)
    }
    val file = File.createTempFile("carddata", ".db")
    file.delete()
    val url = "jdbc:sqlite:" + file.absolutePath
    val openedConnections = ArrayList<java.sql.Connection>()
    fun open(): CardStore {
        val connection = DriverManager.getConnection(url)
        openedConnections.add(connection)
        return SqlCardStore(JdbcSqlExecutor(connection))
    }
    contract("sqlite", { open() }, { open() })

    // Schema newer than the app: refused
    val newer = DriverManager.getConnection("jdbc:sqlite::memory:")
    newer.createStatement().use { it.execute("PRAGMA user_version = 99") }
    check("sqlite: a newer schema is refused", try { SqlCardStore(JdbcSqlExecutor(newer)); false } catch (error: IllegalStateException) { error.message!!.contains("update the app") })

    // Size and time of a real-sized save: 15,000 cards, 4 artworks on 1 in 100, 25 facts each
    val bigCards = ArrayList<SourceCard>()
    val english = LinkedHashMap<String, List<Int>>()
    for (position in 1..15000) {
        val facts = LinkedHashMap<String, String>()
        for (factNumber in 1..25) {
            facts["fact$factNumber"] = "value of the fact $factNumber of card $position"
        }
        bigCards.add(SourceCard(position.toString(), "Card $position", listOf(position.toString()), listOf("SET-EN${position % 100}"), position, emptyList(), facts))
        english["Card $position"] = listOf(position)
    }
    val big = CardIndexBuilder.build(io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoResult(bigCards, emptyList()), mapOf("en" to english), listOf("en", "fr"))
    val bigStore = open()
    val started = System.currentTimeMillis()
    bigStore.saveIndex(big, bigCards)
    val saved = System.currentTimeMillis()
    val loaded = bigStore.loadIndex()
    val finished = System.currentTimeMillis()
    println("SIZE: 15,000 cards with 25 facts each: saved in ${saved - started} ms, index loaded in ${finished - saved} ms, file ${file.length() / 1024} KB")
    check("sqlite: big save and load", loaded != null && loaded.cardCount == 15000 && bigStore.facts("777").size == 25)

    for (connection in openedConnections) {
        connection.close()
    }
    newer.close()
    file.delete()
    println("$checkCount checks, $failureCount failed")
    if (failureCount > 0) {
        exitProcess(1)
    }
}
