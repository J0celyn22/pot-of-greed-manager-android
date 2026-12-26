import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataConfig
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardIndexBuilder
import io.github.j0celyn22.potofgreedmanager.carddata.source.ConnectionKind
import io.github.j0celyn22.potofgreedmanager.carddata.source.DataUpdateSettings
import io.github.j0celyn22.potofgreedmanager.carddata.source.FirstDownloadEstimates
import io.github.j0celyn22.potofgreedmanager.carddata.source.GateVerdict
import io.github.j0celyn22.potofgreedmanager.carddata.source.InMemoryCardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.UpdateGate
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.DownloadOutcome
import io.github.j0celyn22.potofgreedmanager.carddata.source.DownloadPolicy
import io.github.j0celyn22.potofgreedmanager.carddata.source.IndexCodeResolver
import io.github.j0celyn22.potofgreedmanager.carddata.source.JoinKind
import io.github.j0celyn22.potofgreedmanager.carddata.source.JsonFormatException
import io.github.j0celyn22.potofgreedmanager.carddata.source.JsonPullReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.JsonToken
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoOverlay
import io.github.j0celyn22.potofgreedmanager.carddata.source.FactKeys
import io.github.j0celyn22.potofgreedmanager.carddata.source.ManifestChanges
import io.github.j0celyn22.potofgreedmanager.carddata.source.NameIndexReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.NegativeCache
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoVersion
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardInfoVersionReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.PrintCodeTable
import io.github.j0celyn22.potofgreedmanager.carddata.source.RequestPacer
import io.github.j0celyn22.potofgreedmanager.carddata.source.SetCodeSplitter
import io.github.j0celyn22.potofgreedmanager.carddata.source.SetFileReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.ManualPrintCodes
import io.github.j0celyn22.potofgreedmanager.carddata.source.UpdatePolicy
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListConverter
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListParser
import java.io.File
import java.io.StringReader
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

private fun resolveFile(argument: String?, fileName: String): String? {
    if (argument == null) {
        return null
    }
    val file = File(argument)
    return if (file.isDirectory) File(file, fileName).path else argument
}

private fun fails(text: String): Boolean {
    return try {
        val reader = JsonPullReader(StringReader(text))
        reader.skipValue()
        reader.requireEndOfDocument()
        false
    } catch (error: JsonFormatException) {
        true
    }
}

private const val CARD_INFO = """{"extra":{"a":[1,2,{"b":null}]},"data":[
 {"id":46986414,"name":"Dark Magician","type":"Normal Monster","race":"Spellcaster","atk":2500,"typeline":["Spellcaster","Normal"],"banlist_info":{"ban_tcg":"Limited"},"misc_info":[{"views":99,"konami_id":4000,"tcg_date":"2002-03-08","genesys_points":3,"formats":["TCG","OCG"],"beta_name":"DM"}],"desc":"x \"quoted\" \u00e9","card_images":[{"id":46986414,"image_url":"u1"},{"id":46986415,"image_url":"u2"},{"id":46986416,"image_url":"u3"}],"card_sets":[{"set_name":"s","set_code":"LOB-EN005"},{"set_code":"SDY-006"},{"set_code":"LOB-EN005"}],"card_prices":[{"x":"1"}]},
 {"id":4041,"name":"Tom &amp; Jerry","card_images":[{"id":4041}]},
 {"id":5000,"name":"Blue-Eyes White Dragon","card_images":[{"id":89631139}]},
 {"id":6000,"name":"Rénamed Card!","card_images":[{"id":6000}]},
 {"id":7000,"name":"Lonely Card","card_images":[{"id":7000},{"id":7001}]},
 {"id":8000,"name":"Twin","card_images":[{"id":8000}]},
 {"id":8001,"name":"TWIN","card_images":[{"id":8001}]},
 {"id":9100,"name":"Only By Print Code","card_images":[{"id":9100}],"card_sets":[{"set_code":"NEW-EN001"}]},
 {"id":9200,"name":"Asked Online","card_images":[{"id":9200}]},
 {"id":9300,"name":"Brand New Card","card_images":[{"id":9300}],"misc_info":[{"konami_id":12345}]},
 {"id":9400,"name":"Twin Tail","card_images":[{"id":9400}],"misc_info":[{"konami_id":-5}]},
 {"name":"No id","card_images":[{"id":1}]},
 {"id":9999,"name":"No image","card_images":[]}
]}"""

private const val ENGLISH = """{"Dark Magician":[4000,4001],"Tom & Jerry":[4041],"Blue-Eyes White Dragon":[89,90],"Renamed card":[6100],"Twin":[8100],"Unreached":[7777]}"""
private const val FRENCH = """{"Magicien Sombre":[4000,4001],"Tom et Jerry":[4041],"Dragon Blanc aux Yeux Bleus":[89]}"""

fun main(arguments: Array<String>) {
    // JsonPullReader
    val reader = JsonPullReader(StringReader("\uFEFF {\"a\": [1, -2, 3.5, 1e2, true, false, null, \"x\\n\\u00e9\\\"\\ud83d\\ude00\"], \"b\": {}, \"c\": []} "))
    reader.beginObject()
    check("json: name", reader.nextName() == "a")
    reader.beginArray()
    check("json: long", reader.nextLong() == 1L && reader.nextLong() == -2L)
    check("json: number text", reader.nextString() == "3.5")
    check("json: exponent as integer", reader.nextLong() == 100L)
    check("json: booleans", reader.nextBoolean() && !reader.nextBoolean())
    check("json: null token", reader.peek() == JsonToken.NULL)
    reader.nextNull()
    check("json: escapes and surrogate pair", reader.nextString() == "x\n\u00e9\"\uD83D\uDE00")
    reader.endArray()
    check("json: empty containers", reader.nextName() == "b" && reader.peek() == JsonToken.BEGIN_OBJECT)
    reader.beginObject()
    reader.endObject()
    check("json: empty array", reader.nextName() == "c")
    reader.beginArray()
    check("json: end of array", !reader.hasNext())
    reader.endArray()
    reader.endObject()
    reader.requireEndOfDocument()
    check("json: skipValue", JsonPullReader(StringReader("[1,[2,{\"a\":[3]}],4]")).let { it.beginArray(); it.skipValue(); it.skipValue(); it.nextLong() == 4L })
    for (bad in listOf("", "{", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "[1] x", "\"abc", "[tru]", "{'a':1}", "[\"\\q\"]", "[1 2]", "{\"a\":}", "[1,2")) {
        check("json: refuses <$bad>", fails(bad))
    }
    val hugeText = StringBuilder("{\"data\":[")
    for (position in 0 until 30000) {
        if (position > 0) {
            hugeText.append(',')
        }
        hugeText.append("{\"id\":").append(position + 1).append(",\"name\":\"Card ").append(position).append("\",\"card_images\":[{\"id\":").append(position + 1).append("}]}")
    }
    hugeText.append("]}")
    check("source: 30000 cards streamed", CardInfoReader.read(StringReader(hugeText.toString())).cards.size == 30000)
    check("source: truncated file refused", try { CardInfoReader.read(StringReader(hugeText.substring(0, hugeText.length - 5))); false } catch (error: JsonFormatException) { true })

    // Source readers
    val source = CardInfoReader.read(StringReader(CARD_INFO))
    check("source: 11 cards, 2 skipped", source.cards.size == 11 && source.skipped.size == 2)
    check("source: image ids in file order", source.cards[0].imageIds == listOf("46986414", "46986415", "46986416"))
    check("source: distinct set codes", source.cards[0].setCodes == listOf("LOB-EN005", "SDY-006"))
    val firstFacts = source.cards[0].facts
    check("source: facts of the card", firstFacts["type"] == "Normal Monster" && firstFacts["race"] == "Spellcaster" && firstFacts["atk"] == "2500" && firstFacts["typeline"] == "Spellcaster|Normal")
    check("source: banlist and misc facts, noise dropped", firstFacts["banlist_info.ban_tcg"] == "Limited" && firstFacts["misc_info.tcg_date"] == "2002-03-08" && firstFacts["misc_info.genesys_points"] == "3" && !firstFacts.containsKey("misc_info.views") && firstFacts["misc_info.formats"] == "TCG|OCG" && firstFacts["misc_info.beta_name"] == "DM")
    check("source: konami_id from misc_info", source.cards[0].konamiId == 4000 && source.cards[9].konamiId == 12345 && source.cards[1].konamiId == null)
    check("source: facts can be switched off but konami_id stays", CardInfoReader.read(StringReader(CARD_INFO), keepFacts = false).let { it.cards[0].facts.size == 1 && it.cards[0].konamiId == 4000 })
    check("source: rarity codes", CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"A\",\"card_images\":[{\"id\":1}],\"card_sets\":[{\"set_code\":\"X-EN001\",\"set_rarity_code\":\"(UR)\"},{\"set_code\":\"X-EN002\",\"set_rarity_code\":\"(UR)\"}]}]}")).cards[0].rarityCodes == listOf("(UR)"))
    val priced = CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"A\",\"card_images\":[{\"id\":1}],\"card_sets\":[{\"set_code\":\"X-EN001\",\"set_rarity_code\":\"(UR)\"},{\"set_code\":\"X-EN002\",\"set_rarity_code\":\"(C)\"},{\"set_code\":\"X-EN003\",\"set_rarity_code\":\"(UR)\"},{\"set_code\":\"X-EN004\",\"set_rarity_code\":\"\"}],\"card_prices\":[{\"cardmarket_price\":\"0.35\",\"tcgplayer_price\":\"1\"},{\"cardmarket_price\":\"9.99\"}]},{\"id\":2,\"name\":\"B\",\"card_images\":[{\"id\":2}],\"card_prices\":[{\"tcgplayer_price\":\"1\"}]},{\"id\":3,\"name\":\"C\",\"card_images\":[{\"id\":3}],\"card_prices\":[{\"cardmarket_price\":\"0.00\"}]},{\"id\":4,\"name\":\"D\",\"card_images\":[{\"id\":4}]}]}"))
    check("source: Cardmarket price of the first entry only, the other prices dropped", priced.cards[0].facts[FactKeys.CARDMARKET_PRICE] == "0.35" && priced.cards[0].facts.keys.none { it.contains("tcgplayer") })
    check("source: price 0.0 when the entry has none, 0.00 kept as written, no key without card_prices", priced.cards[1].facts[FactKeys.CARDMARKET_PRICE] == "0.0" && priced.cards[2].facts[FactKeys.CARDMARKET_PRICE] == "0.00" && !priced.cards[3].facts.containsKey(FactKeys.CARDMARKET_PRICE))
    check("source: rarity_codes distinct, in file order, joined by |, an empty code ignored ([S4-144])", priced.cards[0].facts[FactKeys.RARITY_CODES] == "(UR)|(C)" && !priced.cards[1].facts.containsKey(FactKeys.RARITY_CODES))
    check("source: key names are the Desktop's", FactKeys.RARITY_CODES == "rarity_codes" && FactKeys.CARDMARKET_PRICE == "cardmarket_price")
    check("source: facts off -> no price and no rarity facts", CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"A\",\"card_images\":[{\"id\":1}],\"card_sets\":[{\"set_rarity_code\":\"(UR)\"}],\"card_prices\":[{\"cardmarket_price\":\"1\"}]}]}"), keepFacts = false).cards[0].let { it.facts.isEmpty() && it.rarityCodes == listOf("(UR)") })
    val baseCard = CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"A\",\"card_images\":[{\"id\":1}],\"card_sets\":[{\"set_rarity_code\":\"(C)\"}],\"card_prices\":[{\"cardmarket_price\":\"1.0\"}]}]}"))
    val overlayCard = CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"A\",\"card_images\":[{\"id\":1}],\"card_sets\":[{\"set_rarity_code\":\"(R)\"}],\"card_prices\":[{\"cardmarket_price\":\"2.0\"}],\"misc_info\":[{\"genesys_points\":3}]}]}"))
    val mergedFacts = CardInfoOverlay.merge(baseCard, overlayCard, "genesys").result.cards[0].facts
    check("overlay: the base's price and rarity codes stay, the overlay adds no second ones", mergedFacts[FactKeys.CARDMARKET_PRICE] == "1.0" && mergedFacts[FactKeys.RARITY_CODES] == "(C)" && !mergedFacts.containsKey("genesys.cardmarket_price") && !mergedFacts.containsKey("genesys.rarity_codes") && mergedFacts["misc_info.genesys_points"] == "3")
    val placeholderSource = CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"Placeholder Card\",\"card_images\":[{\"id\":1}]}]}"))
    val placeholderIndex = CardIndexBuilder.build(placeholderSource, mapOf("en" to mapOf("Placeholder Card" to listOf(0, -1, 777))), listOf("en"))
    check("builder: Konami IDs <= 0 of a name are never claimed (the Desktop's rule), the others are", placeholderIndex.index.card("1")!!.konamiIds == listOf(777) && placeholderIndex.index.passcodeForKonamiId(0) == null && placeholderIndex.index.passcodeForKonamiId(-1) == null && placeholderIndex.report.placeholderKonamiIds == 2)
    check("source: unknown fields skipped", source.cards[0].name == "Dark Magician")
    check("source: image id different from pass code", source.cards[2].imageIds == listOf("89631139"))
    check("source: no data array refused", try { CardInfoReader.read(StringReader("{\"x\":1}")); false } catch (error: JsonFormatException) { true })
    val english = NameIndexReader.read(StringReader(ENGLISH))
    check("names: index read", english["Dark Magician"] == listOf(4000, 4001) && english.size == 6)

    // Builder
    val printTable = PrintCodeTable()
    printTable.addSet("LOB-EN", mapOf("005" to 4000, "006" to 6100))
    printTable.addSet("LOB-FR", mapOf("005" to 4001))
    printTable.addSet("15AX-JP", mapOf("Y01" to 7777))
    printTable.addSet("NEW-EN", mapOf("001" to 5555))
    val result = CardIndexBuilder.build(source, mapOf("en" to english, "fr" to NameIndexReader.read(StringReader(FRENCH))), listOf("en", "fr", "de"), printTable, mapOf(7777 to "9200"))
    val index = result.index
    val report = result.report
    check("builder: exact join, every Konami ID claimed", index.card("46986414")!!.konamiIds == listOf(4000, 4001) && index.passcodeForKonamiId(4001) == "46986414")
    check("builder: names per language", index.displayName("46986414", "fr") == "Magicien Sombre" && index.displayName("46986414", "en") == "Dark Magician")
    check("builder: missing language falls back to English", index.displayName("46986414", "de") == "Dark Magician")
    check("builder: HTML entity joined by normalisation", index.card("4041")!!.joinKind == JoinKind.NORMALIZED_NAME)
    check("builder: entity card got its French name", index.displayName("4041", "fr") == "Tom et Jerry")
    check("builder: normalised join (accent, case, punctuation)", index.card("6000")!!.joinKind == JoinKind.NORMALIZED_NAME && index.passcodeForKonamiId(6100) == "6000")
    check("builder: unjoined card keeps its English name", index.card("7000")!!.joinKind == JoinKind.NONE && index.displayName("7000", "en") == "Lonely Card")
    check("builder: ambiguous normalised name is not guessed", index.card("8001")!!.joinKind == JoinKind.NONE && index.card("8000")!!.joinKind == JoinKind.EXACT_NAME)
    check("builder: card joined by its print code", index.card("9100")!!.joinKind == JoinKind.PRINT_CODE && index.passcodeForKonamiId(5555) == "9100")
    check("builder: card joined by an earlier network answer", index.card("9200")!!.joinKind == JoinKind.KONAMI_REQUEST && index.passcodeForKonamiId(7777) == "9200")
    check("builder: konami_id of cardinfo is an ID join", index.card("9300")!!.joinKind == JoinKind.KONAMI_FIELD && index.passcodeForKonamiId(12345) == "9300" && index.card("46986414")!!.joinKind == JoinKind.KONAMI_FIELD)
    check("builder: negative konami_id ignored", index.card("9400")!!.joinKind == JoinKind.NONE)
    check("builder: report counts", report.cardCount == 11 && report.unjoinedPasscodes == listOf("7000", "8001", "9400") && report.fieldJoins == 2 && report.exactJoins == 2 && report.normalizedJoins == 2 && report.printCodeJoins == 1 && report.konamiRequestJoins == 1)
    check("builder: the field wins and the other IDs of the name are still claimed", index.card("46986414")!!.konamiIds.toSet() == setOf(4000, 4001))
    check("builder: no disagreement here", report.fieldNameDisagreements.isEmpty() && report.placeholderKonamiIds == 0)
    check("builder: nothing left unreached here", report.unreachedKonamiIds.isEmpty())
    val withoutHelp = CardIndexBuilder.build(source, mapOf("en" to english), listOf("en"))
    check("builder: without table and answers, Konami IDs are listed for the network", withoutHelp.report.unreachedKonamiIds == listOf(7777) && withoutHelp.report.unjoinedPasscodes.size == 5)
    check("builder: source problems carried", report.skippedSourceCards.size == 2)
    check("builder: artwork N is the N-th image", index.imageId("46986414", 1) == "46986414" && index.imageId("46986414", 3) == "46986416" && index.imageId("46986414", 4) == null)
    check("builder: image id to main pass code", index.passcodeForImageId("46986416") == "46986414" && index.passcodeForImageId("89631139") == "5000")
    check("builder: leading zeros tolerated", index.card("0046986414") != null)

    val odd = CardIndexBuilder.build(
        CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"Foo\",\"card_images\":[{\"id\":1}],\"misc_info\":[{\"konami_id\":10}]},{\"id\":2,\"name\":\"Bar\",\"card_images\":[{\"id\":2}]}]}")),
        mapOf("en" to mapOf("Foo" to listOf(11), "Bar" to listOf(11, -3))),
        listOf("en"),
    )
    check("builder: field and name disagree -> reported, the field wins", odd.report.fieldNameDisagreements.size == 1 && odd.index.passcodeForKonamiId(10) == "1" && odd.index.passcodeForKonamiId(11) == "1")
    check("builder: conflict recorded with its detail", odd.report.konamiIdConflicts == 1 && odd.report.conflictDetails[0].contains("11") && odd.report.placeholderKonamiIds == 1)

    // Print code resolution (no network: the table holds every set)
    val resolver = IndexCodeResolver(index, printTable, { konamiId -> if (konamiId == 9999) "123456" else null })
    check("resolve: print code", resolver.passcodeFor("LOB-EN005") == "46986414")
    check("resolve: other language print code of the same card", resolver.passcodeFor("LOB-FR005") == "46986414")
    check("resolve: Konami ID known only through an earlier answer", resolver.passcodeFor("15AX-JPY01") == "9200")
    check("resolve: unknown suffix, set, raw text", resolver.passcodeFor("LOB-EN999") == null && resolver.passcodeFor("ZZZ-EN001") == null && resolver.passcodeFor("null") == null)
    check("resolve: image id of another artwork", resolver.passcodeFor("46986415") == "46986414")
    check("table: sizes", printTable.setCount == 4 && printTable.printCodeCount == 5)
    check("split: longest set code wins", SetCodeSplitter(listOf("15AX-J", "15AX-JP", "LOB-EN")).split("15AX-JPY01") == Pair("15AX-JP", "Y01"))
    check("split: nothing left is not a print code", SetCodeSplitter(listOf("LOB-EN")).split("LOB-EN") == null)
    val converted = CompactListConverter.toWantedList(
        CompactListParser.parse("#OuicheList compact format 2\n#missing\n2x46986415,*2\nLOB-EN006|NM|R\nXXX-EN001\n20xnull\n"),
        "",
        resolver,
    )
    check("resolve: converter with the real resolver", converted.entries.map { it.passcode } == listOf("46986414", "6000") && converted.unresolved.size == 2)
    val namedSource = CardInfoReader.read(StringReader("{\"data\":[{\"id\":1,\"name\":\"Case of K9\",\"card_images\":[{\"id\":1}],\"misc_info\":[{\"konami_id\":11}]}]}"))
    val namedIndex = CardIndexBuilder.build(namedSource, mapOf("en" to mapOf("Other Name" to listOf(11)), "fr" to mapOf("Nom" to listOf(11))), listOf("en", "fr")).index
    check("builder: the English name is the card file's, not the index's", namedIndex.displayName("1", "en") == "Case of K9")
    check("builder: other languages still come from their index", namedIndex.displayName("1", "fr") == "Nom")

    val manualFolder = java.nio.file.Files.createTempDirectory("printcode_manual").toFile()
    File(manualFolder, "DL1.json").writeText("{\"DL1-001\":[5,4],\"DL1-002\":null,\"LOB-EN001\":9}")
    File(manualFolder, "BAD.json").writeText("{")
    val manualTable = PrintCodeTable()
    manualTable.addSet("LOB-EN", mapOf("001" to 1, "002" to 2))
    val problems = ArrayList<String>()
    ManualPrintCodes.addTo(manualTable, manualFolder) { problems.add(it) }
    check("manual: a list names several cards", manualTable.konamiIdsFor("dl1-001") == listOf(5, 4) && manualTable.konamiIdFor("DL1-001") == 5)
    check("manual: null is ignored", manualTable.konamiIdsFor("DL1-002").isEmpty())
    check("manual: wins over the set file, the rest of the set stays", manualTable.konamiIdFor("LOB-EN001") == 9 && manualTable.konamiIdFor("LOB-EN002") == 2)
    check("manual: an unreadable file is reported and skipped", problems.size == 1)
    manualFolder.deleteRecursively()

    check("set file reader", SetFileReader.read(StringReader("{\"001\":12,\"002\":13}")) == mapOf("001" to 12, "002" to 13))
    check("set list reader", SetFileReader.readSetList(StringReader("[\"LOB-EN\", \"LOB-FR\",\"LOB-EN\"]")) == listOf("LOB-EN", "LOB-FR"))

    // Update policy
    val languages = listOf("en", "fr", "ja")
    val stored = CardInfoVersion("148.34", "2026-12-13 00:05:44")
    val remoteVersion = CardInfoVersionReader.read(StringReader("[{\"database_version\":\"148.35\",\"last_update\":\"2026-12-13 00:05:44\"}]"))
    check("version: reader", remoteVersion.databaseVersion == "148.35" && remoteVersion.lastUpdate == "2026-12-13 00:05:44")
    check("version: refuses another answer", try { CardInfoVersionReader.read(StringReader("[{\"x\":1}]")); false } catch (error: JsonFormatException) { true })
    check("version: not held -> download", UpdatePolicy.cardInfoStale(null, remoteVersion) && UpdatePolicy.cardInfoStale(null, null))
    check("version: same version and date -> nothing", !UpdatePolicy.cardInfoStale(stored, CardInfoVersion("148.34", "2026-12-13 00:05:44")))
    check("version: other version or newer date -> download", UpdatePolicy.cardInfoStale(stored, remoteVersion) && UpdatePolicy.cardInfoStale(stored, CardInfoVersion("148.34", "2026-12-14 01:00:00")))
    check("version: check failed, file held -> keep it", !UpdatePolicy.cardInfoStale(stored, null))
    val plan = UpdatePolicy.plan(true, 10, 12, ManifestChanges(setOf("fr", "de"), true, setOf("LOB-EN", "OLD-EN"), setOf(999)), languages, setOf("en", "fr", "ja"), listOf("LOB-EN", "LOB-FR", "NEW-EN"), setOf("LOB-EN", "LOB-FR"), true)
    check("plan: revision behind -> what the manifest names (a language that is not wanted and a set file that is not held are ignored)", plan.languagesToDownload == setOf("fr") && plan.downloadSetList && plan.setFilesToDownload == setOf("LOB-EN", "NEW-EN") && plan.newRevision == 12 && plan.downloadCardInfo)
    check("plan: remote revision unreadable does not cancel cardinfo", UpdatePolicy.plan(true, 10, null, null, languages, setOf("en", "fr", "ja"), null, emptySet(), true).let { it.downloadCardInfo && it.newRevision == null })
    check("plan: manifests unreadable keeps the old revision", UpdatePolicy.plan(false, 10, 12, null, languages, setOf("en", "fr", "ja"), null, emptySet(), true).newRevision == null)
    check("plan: first run downloads what is absent", UpdatePolicy.plan(true, 0, 12, null, languages, emptySet(), listOf("A-EN", "B-EN"), emptySet(), false).let { it.languagesToDownload == languages.toSet() && it.downloadSetList && it.setFilesToDownload == setOf("A-EN", "B-EN") && it.newRevision == 12 })
    check("plan: up to date does nothing", UpdatePolicy.plan(false, 12, 12, null, languages, languages.toSet(), listOf("A-EN"), setOf("A-EN"), true).let { !it.downloadCardInfo && it.languagesToDownload.isEmpty() && !it.downloadSetList && it.setFilesToDownload.isEmpty() })
    val queue = NegativeCache()
    queue.markNotFound("2", "e1")
    check("konami queue: not answered, not known missing", UpdatePolicy.konamiIdsToAsk(listOf(1, 2, 3, 4), setOf(3), queue, "e1") == listOf(1, 4))

    // Pacing, outcomes, negative cache
    var now = 1000L
    val sleeps = ArrayList<Long>()
    val pacer = RequestPacer(10.0, { now }, { wait -> sleeps.add(wait); now += wait })
    for (request in 0 until 5) {
        pacer.acquire()
    }
    check("pacer: 5 requests at 10 per second take 400 ms in all", now == 1400L && sleeps.sum() == 400L)
    now += 5000
    sleeps.clear()
    pacer.acquire()
    check("pacer: no wait after a pause", sleeps.isEmpty())
    check("outcomes", DownloadPolicy.classify(200) == DownloadOutcome.SUCCESS && DownloadPolicy.classify(304) == DownloadOutcome.NOT_MODIFIED && DownloadPolicy.classify(404) == DownloadOutcome.NOT_FOUND &&
        DownloadPolicy.classify(429) == DownloadOutcome.RETRY_LATER && DownloadPolicy.classify(503) == DownloadOutcome.RETRY_LATER && DownloadPolicy.classify(null) == DownloadOutcome.RETRY_LATER)
    val negative = NegativeCache()
    negative.markNotFound("9248", "148.34")
    check("negative cache: kept for as long as the source is the same, no timer", negative.isKnownNotFound("9248", "148.34") && !negative.isKnownNotFound("1", "148.34"))
    check("negative cache: a new epoch allows one more try", !negative.isKnownNotFound("9248", "148.35"))
    negative.forget("9248")
    check("negative cache: forget", !negative.isKnownNotFound("9248", "148.34"))
    val saved = NegativeCache()
    saved.markNotFound("5", "e1")
    val restored = NegativeCache()
    restored.restore(saved.export())
    check("negative cache: persisted and restored", restored.isKnownNotFound("5", "e1"))

    // Network gate: unmetered by default, same rule for the first download and the updates, first-download warning
    val wifiOnly = DataUpdateSettings()
    val mobileOk = DataUpdateSettings(allowMeteredData = true)
    fun verdict(connection: ConnectionKind, settings: DataUpdateSettings, first: Boolean, confirmed: Boolean = false, deferred: Boolean = false, now: Boolean = false, once: Boolean = false): GateVerdict {
        return UpdateGate.decide(connection, settings, first, confirmed, deferred, now, once)
    }
    check("gate: no connection", verdict(ConnectionKind.NONE, mobileOk, false) == GateVerdict.NO_CONNECTION)
    check("gate: update on Wi-Fi proceeds", verdict(ConnectionKind.UNMETERED, wifiOnly, false) == GateVerdict.PROCEED)
    check("gate: update on mobile data waits by default", verdict(ConnectionKind.METERED, wifiOnly, false) == GateVerdict.WAIT_FOR_UNMETERED)
    check("gate: the switch allows mobile data for updates", verdict(ConnectionKind.METERED, mobileOk, false) == GateVerdict.PROCEED)
    check("gate: the first download follows the same connection rule", verdict(ConnectionKind.METERED, wifiOnly, true) == GateVerdict.WAIT_FOR_UNMETERED)
    check("gate: first download on Wi-Fi asks first", verdict(ConnectionKind.UNMETERED, wifiOnly, true) == GateVerdict.ASK_FIRST_DOWNLOAD)
    check("gate: first download confirmed proceeds", verdict(ConnectionKind.UNMETERED, wifiOnly, true, confirmed = true) == GateVerdict.PROCEED)
    check("gate: 'Later' does not start nor ask again by itself", verdict(ConnectionKind.UNMETERED, wifiOnly, true, deferred = true) == GateVerdict.DEFERRED)
    check("gate: 'Update now' after 'Later' asks again", verdict(ConnectionKind.UNMETERED, wifiOnly, true, deferred = true, now = true) == GateVerdict.ASK_FIRST_DOWNLOAD)
    check("gate: mobile data allowed for one run only", verdict(ConnectionKind.METERED, wifiOnly, false, once = true) == GateVerdict.PROCEED && !UpdateGate.allows(ConnectionKind.METERED, wifiOnly))
    check("gate: polled between requests", UpdateGate.allows(ConnectionKind.UNMETERED, wifiOnly) && !UpdateGate.allows(ConnectionKind.METERED, wifiOnly) && !UpdateGate.allows(ConnectionKind.NONE, mobileOk))
    val gateStore = InMemoryCardStore()
    check("gate: an empty store is a first build", UpdateGate.decide(gateStore, ConnectionKind.UNMETERED, wifiOnly, false) == GateVerdict.ASK_FIRST_DOWNLOAD)
    UpdateGate.deferFirstDownload(gateStore)
    check("gate: deferral is remembered", UpdateGate.decide(gateStore, ConnectionKind.UNMETERED, wifiOnly, false) == GateVerdict.DEFERRED)
    UpdateGate.confirmFirstDownload(gateStore)
    check("gate: confirmation is remembered", UpdateGate.decide(gateStore, ConnectionKind.UNMETERED, wifiOnly, false) == GateVerdict.PROCEED)
    val estimate = FirstDownloadEstimates.estimate(CardDataConfig(), 10.0)
    check("estimate: about 4,450 requests, at least 7 minutes at 10 per second", estimate.requests in 4400..4500 && estimate.minimumSeconds in 430..460)

    // Real cardinfo.json alone (optional): the price and the rarity codes of every card
    val cardInfoOnly = resolveFile(arguments.getOrNull(0), "cardinfo.json")
    if (cardInfoOnly != null && File(cardInfoOnly).exists()) {
        val everyCard = File(cardInfoOnly).bufferedReader(Charsets.UTF_8).use { CardInfoReader.read(it) }
        val withPrice = everyCard.cards.count { it.facts.containsKey(FactKeys.CARDMARKET_PRICE) }
        val withoutPrice = everyCard.cards.count { it.facts[FactKeys.CARDMARKET_PRICE]?.toDoubleOrNull() == 0.0 }
        val setsButNoRarity = everyCard.cards.count { it.setCodes.isNotEmpty() && !it.facts.containsKey(FactKeys.RARITY_CODES) }
        val rarityButNoSets = everyCard.cards.count { it.setCodes.isEmpty() && it.facts.containsKey(FactKeys.RARITY_CODES) }
        println("REAL FACTS: ${everyCard.cards.size} cards, $withPrice with a Cardmarket price fact (of which $withoutPrice at 0), ${everyCard.cards.count { it.facts.containsKey(FactKeys.RARITY_CODES) }} with rarity codes")
        check("real facts: every card has the Cardmarket price fact, numeric", withPrice == everyCard.cards.size && everyCard.cards.all { it.facts[FactKeys.CARDMARKET_PRICE]?.toDoubleOrNull() != null })
        check("real facts: rarity_codes exactly for the cards that have sets", setsButNoRarity == 0 && rarityButNoSets == 0)
        check("real facts: no other price key leaks in", everyCard.cards.none { card -> card.facts.keys.any { it.contains("tcgplayer") || it.contains("ebay") || it.contains("amazon") || it.contains("coolstuff") } })
    }

    // Real files (optional): cardinfo.json, en.json [, fr.json, ja.json] [, ArtworkOrder.csv]
    val cardInfoPath = resolveFile(arguments.getOrNull(0), "cardinfo.json")
    val englishPath = resolveFile(arguments.getOrNull(1), "en.json")
    if (cardInfoPath != null && englishPath != null && File(cardInfoPath).exists() && File(englishPath).exists()) {
        val started = System.currentTimeMillis()
        val realSource = File(cardInfoPath).bufferedReader(Charsets.UTF_8).use { CardInfoReader.read(it) }
        val readMillis = System.currentTimeMillis() - started
        val indexes = HashMap<String, Map<String, List<Int>>>()
        indexes["en"] = File(englishPath).bufferedReader(Charsets.UTF_8).use { NameIndexReader.read(it) }
        for (language in listOf("fr", "ja")) {
            val file = File(File(englishPath).parentFile, "$language.json")
            if (file.exists()) {
                indexes[language] = file.bufferedReader(Charsets.UTF_8).use { NameIndexReader.read(it) }
            }
        }
        val withoutTable = CardIndexBuilder.build(realSource, indexes, listOf("en", "fr", "ja"))
        println("REAL: without print codes: exact ${withoutTable.report.exactJoins}, normalised ${withoutTable.report.normalizedJoins}, unjoined ${withoutTable.report.unjoinedPasscodes.size}, unreached Konami IDs ${withoutTable.report.unreachedKonamiIds.size}")
        val printCodeDirectory = File(File(englishPath).parentFile.parentFile, "printcode")
        val table = PrintCodeTable()
        if (printCodeDirectory.isDirectory) {
            val tableStarted = System.currentTimeMillis()
            for (file in printCodeDirectory.listFiles { candidate -> candidate.name.endsWith(".json") } ?: emptyArray()) {
                try {
                    table.addSet(file.name.removeSuffix(".json"), file.bufferedReader(Charsets.UTF_8).use { SetFileReader.read(it) })
                } catch (error: JsonFormatException) {
                    println("REAL: set file refused ${file.name}: ${error.message}")
                }
            }
            println("REAL: print code table: ${table.setCount} sets, ${table.printCodeCount} print codes, read in ${System.currentTimeMillis() - tableStarted} ms")
        } else {
            println("REAL: no printcode folder next to the name folder (${printCodeDirectory.path})")
        }
        val built = CardIndexBuilder.build(realSource, indexes, listOf("en", "fr", "ja"), table)
        val buildReport = built.report
        println("REAL: with print codes: exact ${buildReport.exactJoins}, normalised ${buildReport.normalizedJoins}, print code ${buildReport.printCodeJoins}, field ${buildReport.fieldJoins}, unjoined ${buildReport.unjoinedPasscodes.size}, unreached Konami IDs ${buildReport.unreachedKonamiIds.size}, Konami ID conflicts ${buildReport.konamiIdConflicts}")
        println("REAL: first unjoined: " + buildReport.unjoinedPasscodes.take(15).joinToString { id -> "$id ${built.index.card(id)?.names?.get(0)}" })
        println("REAL: first unreached Konami IDs: " + buildReport.unreachedKonamiIds.take(15) + ", placeholders (<= 0) ignored: ${buildReport.placeholderKonamiIds}")
        println("REAL: Konami ID conflicts: " + buildReport.conflictDetails.take(10))
        println("REAL: cards with a konami_id field: ${realSource.cards.count { it.konamiId != null }}, field joins ${buildReport.fieldJoins}, field/name disagreements ${buildReport.fieldNameDisagreements.size}: " + buildReport.fieldNameDisagreements.take(10))
        val factKeys = HashMap<String, Int>()
        for (card in realSource.cards) {
            for (key in card.facts.keys) {
                factKeys[key] = (factKeys[key] ?: 0) + 1
            }
        }
        println("REAL: fact keys found (count of cards): " + factKeys.entries.sortedBy { it.key }.joinToString { "${it.key}=${it.value}" })
        println("REAL: cards with several Konami IDs: " + built.index.cards.count { it.konamiIds.size > 1 })
        val severalArtworks = realSource.cards.filter { it.imageIds.size > 1 }
        val extraImages = severalArtworks.sumOf { it.imageIds.size - 1 }
        val artworksDifferent = realSource.cards.filter { built.index.card(it.passcode)?.imageIds != it.imageIds }
        val imagesNotResolving = realSource.cards.sumOf { source -> source.imageIds.count { built.index.passcodeForImageId(it) != source.passcode } }
        println("REAL: cards with several artworks ${severalArtworks.size} (extra images $extraImages), cards whose artworks differ from the source ${artworksDifferent.size}, image ids not resolving to their card $imagesNotResolving")
        check("real: every card keeps its artworks in source order", artworksDifferent.isEmpty())
        check("real: every image id resolves to its main pass code", imagesNotResolving == 0)
        println("REAL: build total ${System.currentTimeMillis() - started} ms")
        val orderPath = arguments.getOrNull(2)
        if (orderPath != null && File(orderPath).exists()) {
            var lines = 0
            var orderMismatch = 0
            var konamiMismatch = 0
            var unknownCard = 0
            for (line in File(orderPath).readLines(Charsets.UTF_8)) {
                val parts = line.split(",")
                if (parts.size < 3) {
                    continue
                }
                lines++
                val card = built.index.card(parts[0])
                if (card == null) {
                    unknownCard++
                    continue
                }
                if (built.index.imageId(parts[0], parts[1].toInt()) != parts[2]) {
                    orderMismatch++
                }
                val desktopKonami = parts.getOrNull(3)?.toIntOrNull()
                if (desktopKonami != null && card.konamiIds.firstOrNull() != desktopKonami) {
                    konamiMismatch++
                }
            }
            println("PARITY: $lines Desktop artworks, $orderMismatch with another image id, $konamiMismatch with another first Konami ID, $unknownCard cards unknown to the phone")
            check("parity: artwork order identical to the Desktop's", orderMismatch == 0 && unknownCard == 0)
        }
    } else {
        println("(no real files: pass cardinfo.json en.json [ArtworkOrder.csv] as arguments)")
    }

    println("$checkCount checks, $failureCount failed")
    if (failureCount > 0) {
        exitProcess(1)
    }
}
