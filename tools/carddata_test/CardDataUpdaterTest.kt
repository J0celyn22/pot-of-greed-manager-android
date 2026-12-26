import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataConfig
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataFiles
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataUpdater
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardIndex
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.HttpResponse
import io.github.j0celyn22.potofgreedmanager.carddata.source.HttpSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.HttpUrlConnectionSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.InMemoryCardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.JoinKind
import io.github.j0celyn22.potofgreedmanager.carddata.source.ManifestChanges
import io.github.j0celyn22.potofgreedmanager.carddata.source.ManifestReader
import io.github.j0celyn22.potofgreedmanager.carddata.source.RequestPacer
import io.github.j0celyn22.potofgreedmanager.carddata.source.SqlCardStore
import java.io.File
import java.io.StringReader
import java.nio.file.Files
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

private class Answer(val status: Int, val body: String = "", val headers: Map<String, String> = emptyMap(), val bytes: ByteArray? = null)

private const val PRINT_CODES_URL = "https://codeload.github.com/J0celyn22/pot-of-greed-manager-printcodes/zip/HEAD"

private fun printCodesZip(): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(output).use { zip ->
        for ((name, text) in listOf("repo-HEAD/NEW-EN.json" to "{\"NEW-EN095\":4000}", "repo-HEAD/README.md" to "x")) {
            zip.putNextEntry(java.util.zip.ZipEntry(name))
            zip.write(text.toByteArray())
        }
    }
    return output.toByteArray()
}

/** A fake network: url -> answer. Everything asked is recorded. */
private class FakeServer : HttpSource {
    val answers = HashMap<String, Answer>()
    val requests = ArrayList<String>()

    override fun fetch(url: String, destination: File): HttpResponse {
        requests.add(url)
        val answer = answers[url] ?: Answer(404)
        if (answer.status in 200..299) {
            destination.parentFile.mkdirs()
            destination.writeBytes(answer.bytes ?: answer.body.toByteArray(Charsets.UTF_8))
        } else {
            destination.delete()
        }
        return HttpResponse(answer.status, answer.headers)
    }

    fun count(part: String): Int {
        return requests.count { it.contains(part) }
    }
}

private const val API = "https://db.ygoprodeck.com/api/v7"
private const val RES = "https://db.ygoresources.com"

private fun cardInfo(extraCard: String = ""): String {
    return """{"data":[
 {"id":46986414,"name":"Dark Magician","card_images":[{"id":46986414}],"card_sets":[{"set_code":"LOB-EN005","set_rarity_code":"(UR)"}],"card_prices":[{"cardmarket_price":"0.35"}],"misc_info":[{"konami_id":4000}]},
 {"id":5000,"name":"Blue-Eyes White Dragon","card_images":[{"id":5000}],"misc_info":[{"konami_id":89}]},
 {"id":9100,"name":"Only By Print Code","card_images":[{"id":9100}],"card_sets":[{"set_code":"NEW-EN001"}]},
 {"id":9200,"name":"Online Only (TCG)","card_images":[{"id":9200}]}$extraCard
]}"""
}

private fun server(version: String, revision: Int, cardInfoBody: String = cardInfo()): FakeServer {
    val fake = FakeServer()
    fake.answers[PRINT_CODES_URL] = Answer(200, bytes = printCodesZip())
    fake.answers["$API/checkDBVer.php"] = Answer(200, "[{\"database_version\":\"$version\",\"last_update\":\"2026-12-13 00:05:44\"}]")
    fake.answers["$API/cardinfo.php?misc=yes"] = Answer(200, cardInfoBody)
    fake.answers["$API/cardinfo.php?misc=yes&format=genesys"] = Answer(200, """{"data":[{"id":46986414,"name":"Dark Magician","card_images":[{"id":46986414}],"misc_info":[{"genesys_points":7}]}]}""")
    fake.answers["$API/cardinfo.php?misc=yes&format=genesys%20ocg"] = Answer(200, """{"data":[]}""")
    fake.answers["$API/cardinfo.php?konami_id=7777"] = Answer(200, """{"data":[{"id":9200,"name":"Online Only (TCG)","card_images":[{"id":9200}]}]}""")
    fake.answers["$API/cardinfo.php?konami_id=8888"] = Answer(400, """{"error":"no card"}""")
    fake.answers["$RES/manifest/0"] = Answer(200, "{}", mapOf("x-cache-revision" to revision.toString()))
    for (language in listOf("en", "fr", "de", "es", "it", "pt", "ja", "ko")) {
        val body = when (language) {
            "en" -> """{"Dark Magician":[4000],"Blue-Eyes White Dragon":[89],"Online Only":[7777],"Missing One":[8888]}"""
            "fr" -> """{"Magicien Sombre":[4000]}"""
            else -> "{}"
        }
        fake.answers["$RES/data/idx/card/name/$language"] = Answer(200, body)
    }
    fake.answers["$RES/data/idx/printcode/_sets"] = Answer(200, """["LOB-EN","LOB-FR","NEW-EN"]""")
    fake.answers["$RES/data/idx/printcode/LOB-EN"] = Answer(200, """{"005":4000}""")
    fake.answers["$RES/data/idx/printcode/LOB-FR"] = Answer(200, """{"005":4000}""")
    fake.answers["$RES/data/idx/printcode/NEW-EN"] = Answer(200, """{"001":5555}""")
    return fake
}

private class Run(val fake: FakeServer, val store: CardStore, val folder: File) {
    var paced = 0
    var virtualTime = 0L
    var swaps = ArrayList<CardIndex>()
    val files = CardDataFiles(folder)

    fun update(cancelWhen: (FakeServer) -> Boolean = { false }, config: CardDataConfig = CardDataConfig(setFileBatch = 1)): io.github.j0celyn22.potofgreedmanager.carddata.source.UpdateReport {
        val pacer = RequestPacer(10.0, { virtualTime }, { wait -> virtualTime += wait })
        val counting = object : HttpSource {
            override fun fetch(url: String, destination: File): HttpResponse {
                paced++
                return fake.fetch(url, destination)
            }
        }
        val before = paced
        val updater = CardDataUpdater(counting, pacer, store, files, config, { cancelWhen(fake) }, {}, { swaps.add(it) })
        return updater.run().also { lastRequests = paced - before }
    }

    var lastRequests = 0
}

private fun scenarios(label: String, newStore: () -> CardStore) {
    val folder = Files.createTempDirectory("carddata_updater").toFile()
    val store = newStore()
    val run = Run(server("1.0", 5), store, folder)

    // A. first run
    val first = run.update()
    check("$label A: cardinfo downloaded, index built", first.cardInfoDownloaded && first.indexBuilt && run.swaps.size == 2)
    check("$label A: requests (1 version, 1 cardinfo, 2 overlays, 1 manifest, 8 names, 1 set list, 3 sets, 2 Konami, 1 manual print codes)", run.lastRequests == 20)
    check("$label A: every request went through the pacer (20 requests in at least 1.8 s of virtual time)", run.virtualTime >= 1800)
    val index = run.swaps.last()
    check("$label A: field join, print code join, network answer join", index.card("46986414")!!.joinKind == JoinKind.KONAMI_FIELD && index.card("9100")!!.joinKind == JoinKind.PRINT_CODE && index.card("9200")!!.joinKind == JoinKind.KONAMI_REQUEST)
    check("$label A: names and facts", index.displayName("46986414", "fr") == "Magicien Sombre" && store.facts("46986414")["misc_info.genesys_points"] == "7")
    check("$label A: stored state", store.meta("cardinfo_version") == "1.0" && store.meta("ygoresources_revision") == "5" && store.heldSetCodes().size == 3 && store.konamiAnswers() == mapOf(7777 to "9200") && store.loadNegatives().containsKey("8888"))
    check("$label A: the stored index loads without the network", store.loadIndex()!!.cardCount == 4)
    check("$label A: nothing left in the temporary folder", File(folder, "tmp").listFiles()?.isEmpty() != false)

    check("$label A: manual print codes installed, JSON only", run.files.manualPrintCodes.list()!!.toList() == listOf("NEW-EN.json"))
    run.files.manualPrintCodes.deleteRecursively()
    run.fake.answers[PRINT_CODES_URL] = Answer(503)
    val failed = run.update()
    check("$label A2: a failed download is noted and changes nothing", !failed.indexBuilt && failed.notes.any { it.startsWith("manual print codes") } && !run.files.manualPrintCodes.exists())
    run.fake.answers[PRINT_CODES_URL] = Answer(200, bytes = printCodesZip())
    run.swaps.clear()
    val restored = run.update()
    check("$label A3: absent files are downloaded again and the index is rebuilt", restored.indexBuilt && run.swaps.size == 1)

    // B. nothing changed
    run.swaps.clear()
    val second = run.update()
    check("$label B: only the two version checks are asked", run.lastRequests == 2 && !second.indexBuilt && run.swaps.isEmpty())

    // C. new cardinfo version
    run.fake.answers["$API/checkDBVer.php"] = Answer(200, "[{\"database_version\":\"2.0\",\"last_update\":\"2026-12-14 00:05:44\"}]")
    run.fake.answers["$API/cardinfo.php?misc=yes"] = Answer(200, cardInfo(""",{"id":9300,"name":"New Card","card_images":[{"id":9300}],"misc_info":[{"konami_id":12345}]}"""))
    run.swaps.clear()
    val third = run.update()
    check("$label C: new cardinfo used at once", third.cardInfoDownloaded && run.swaps.isNotEmpty() && run.swaps.last().cardCount == 5 && store.meta("cardinfo_version") == "2.0")
    check("$label C: version, cardinfo, 2 overlays, manifest, and the earlier 'not found' asked once more (new epoch)", run.lastRequests == 6 && run.fake.requests.last().endsWith("konami_id=8888"))

    // E. ygoresources manifest names a language and a set file
    run.fake.answers["$API/checkDBVer.php"] = Answer(200, "[{\"database_version\":\"2.0\",\"last_update\":\"2026-12-14 00:05:44\"}]")
    run.fake.answers["$RES/manifest/0"] = Answer(200, "{}", mapOf("x-cache-revision" to "6"))
    run.fake.answers["$RES/manifest/5"] = Answer(200, """{"data":{"card":{"12345":1},"idx":{"card":{"name":{"fr":1}},"printcode":{"LOB-EN":1}}}}""")
    run.fake.answers["$RES/data/idx/card/name/fr"] = Answer(200, """{"Magicien Sombre":[4000],"Dragon Blanc":[89]}""")
    run.fake.answers["$RES/data/idx/printcode/LOB-EN"] = Answer(200, """{"005":4000,"006":4001}""")
    run.swaps.clear()
    run.fake.requests.clear()
    val sixth = run.update()
    check("$label E: only the named files are downloaded again", run.fake.requests.sorted() == listOf("$API/checkDBVer.php", "$RES/manifest/0", "$RES/manifest/5", "$RES/data/idx/card/name/fr", "$RES/data/idx/printcode/LOB-EN").sorted() && run.swaps.size == 1 && store.meta("ygoresources_revision") == "6")
    check("$label E: the new name and print code are in the database", run.swaps.last().displayName("5000", "fr") == "Dragon Blanc" && store.loadPrintCodeTable().konamiIdFor("LOB-EN006") == 4001 && sixth.setFilesDownloaded == 1)

    // E2. several revisions behind: one manifest request (the held revision), not one per revision (`[S4-128]`)
    run.fake.answers["$RES/manifest/0"] = Answer(200, "{}", mapOf("x-cache-revision" to "9"))
    run.fake.answers["$RES/manifest/6"] = Answer(200, """{"data":{"card":{"1":1}}}""")
    run.fake.requests.clear()
    run.update()
    check("$label E2: three revisions behind -> one manifest request, the revision advances to 9", run.fake.requests.sorted() == listOf("$API/checkDBVer.php", "$RES/manifest/0", "$RES/manifest/6").sorted() && store.meta("ygoresources_revision") == "9")
    store.setMeta("ygoresources_revision", "6")
    run.fake.answers["$RES/manifest/0"] = Answer(200, "{}", mapOf("x-cache-revision" to "6"))

    // E3. a store built before the price and the rarity codes were kept is rebuilt once from the held cardinfo.json, nothing downloaded
    store.setMeta("facts_format", "1")
    run.swaps.clear()
    run.fake.requests.clear()
    run.update()
    check("$label E3: rebuilt from the held file without a cardinfo request", run.swaps.size == 1 && run.fake.requests.none { it.contains("cardinfo.php") } && store.meta("facts_format") == "3")
    check("$label E3: the price and the rarity codes are in the store", store.facts("46986414")["cardmarket_price"] == "0.35" && store.facts("46986414")["rarity_codes"] == "(UR)")
    check("$label E3: the index loaded from the store carries the price for the display", store.loadIndex()?.cardmarketPrice("46986414") == "0.35" && store.loadIndex()?.cardmarketPrice("1") == null)
    run.swaps.clear()
    run.fake.requests.clear()
    run.update()
    check("$label E3: not rebuilt again", run.swaps.isEmpty())

    // D. a damaged download never replaces the held file
    val held = run.files.cardInfo.readText()
    run.fake.answers["$API/checkDBVer.php"] = Answer(200, "[{\"database_version\":\"3.0\",\"last_update\":\"2026-12-15 00:05:44\"}]")
    run.fake.answers["$API/cardinfo.php?misc=yes"] = Answer(200, "<html>rate limited</html>")
    run.swaps.clear()
    val fourth = run.update()
    check("$label D: damaged cardinfo refused, held file and version untouched", !fourth.cardInfoDownloaded && run.files.cardInfo.readText() == held && store.meta("cardinfo_version") == "2.0" && fourth.notes.any { it.contains("refused") } && run.swaps.isEmpty())
    run.fake.answers["$API/cardinfo.php?misc=yes"] = Answer(503)
    val fifth = run.update()
    check("$label D: server error keeps the held file too", !fifth.cardInfoDownloaded && run.files.cardInfo.readText() == held)

    // F. the revision cannot be read: cardinfo is still checked
    run.fake.answers["$RES/manifest/0"] = Answer(500)
    run.fake.answers["$API/checkDBVer.php"] = Answer(200, "[{\"database_version\":\"4.0\",\"last_update\":\"2026-12-16 00:05:44\"}]")
    run.fake.answers["$API/cardinfo.php?misc=yes"] = Answer(200, cardInfo())
    val seventh = run.update()
    check("$label F: revision unreadable does not cancel the cardinfo update", seventh.cardInfoDownloaded && store.meta("cardinfo_version") == "4.0" && store.meta("ygoresources_revision") == "6")

    // G. interrupted set download resumes where it stopped
    val folderTwo = Files.createTempDirectory("carddata_updater2").toFile()
    val storeTwo = newStore()
    val runTwo = Run(server("1.0", 5), storeTwo, folderTwo)
    val interrupted = runTwo.update(cancelWhen = { it.count("printcode/LOB-EN") >= 1 && it.count("printcode/LOB-FR") == 0 })
    check("$label G: stopped after the first set file, nothing lost, revision not advanced", interrupted.aborted && storeTwo.heldSetCodes() == setOf("LOB-EN") && storeTwo.meta("ygoresources_revision") == null)
    runTwo.fake.requests.clear()
    runTwo.update()
    check("$label G: the next run asks only for the missing set files", runTwo.fake.count("printcode/LOB-EN") == 0 && runTwo.fake.count("printcode/LOB-FR") == 1 && runTwo.fake.count("printcode/NEW-EN") == 1 && storeTwo.heldSetCodes().size == 3 && storeTwo.meta("ygoresources_revision") == "5")
    check("$label G: cardinfo not downloaded again", runTwo.fake.count("cardinfo.php?misc=yes") == 0)

    // H. the server says "try later" for every set file: stop after 5, do not hammer
    val folderThree = Files.createTempDirectory("carddata_updater3").toFile()
    val serverThree = server("1.0", 5)
    for (setCode in listOf("LOB-EN", "LOB-FR", "NEW-EN")) {
        serverThree.answers["$RES/data/idx/printcode/$setCode"] = Answer(503)
    }
    val bigList = (1..40).joinToString(",") { "\"S$it-EN\"" }
    serverThree.answers["$RES/data/idx/printcode/_sets"] = Answer(200, "[$bigList]")
    for (position in 1..40) {
        serverThree.answers["$RES/data/idx/printcode/S$position-EN"] = Answer(503)
    }
    val runThree = Run(serverThree, newStore(), folderThree)
    val tired = runThree.update()
    check("$label H: the loop stops after 5 failures in a row", tired.aborted && serverThree.count("printcode/S") == 5 && tired.notes.any { it.contains("stopped") } && runThree.store.meta("ygoresources_revision") == null)
}

private fun realHttp() {
    val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
    val big = ByteArray(300_000) { (it % 251).toByte() }
    server.createContext("/ok") { exchange ->
        exchange.responseHeaders.add("X-Cache-Revision", "42")
        exchange.sendResponseHeaders(200, 5)
        exchange.responseBody.use { it.write("hello".toByteArray()) }
    }
    server.createContext("/big") { exchange ->
        exchange.sendResponseHeaders(200, big.size.toLong())
        exchange.responseBody.use { it.write(big) }
    }
    server.createContext("/missing") { exchange ->
        exchange.sendResponseHeaders(404, -1)
        exchange.close()
    }
    server.createContext("/busy") { exchange ->
        exchange.responseHeaders.add("Retry-After", "30")
        exchange.sendResponseHeaders(429, -1)
        exchange.close()
    }
    server.createContext("/moved") { exchange ->
        exchange.responseHeaders.add("Location", "/ok")
        exchange.sendResponseHeaders(302, -1)
        exchange.close()
    }
    server.createContext("/cut") { exchange ->
        exchange.sendResponseHeaders(200, 1000)
        exchange.responseBody.write("only a part".toByteArray())
        exchange.close()
    }
    server.start()
    val base = "http://127.0.0.1:" + server.address.port
    val folder = Files.createTempDirectory("http_test").toFile()
    val source = HttpUrlConnectionSource(connectTimeoutMillis = 2000, readTimeoutMillis = 2000)
    val ok = source.fetch("$base/ok", File(folder, "a/ok.txt"))
    check("http: 200 writes the file and gives lower-case headers", ok.status == 200 && File(folder, "a/ok.txt").readText() == "hello" && ok.headers["x-cache-revision"] == "42")
    val bigResponse = source.fetch("$base/big", File(folder, "big.bin"))
    check("http: a large body is complete", bigResponse.status == 200 && File(folder, "big.bin").readBytes().contentEquals(big))
    val missing = source.fetch("$base/missing", File(folder, "missing.txt"))
    check("http: 404 leaves no file", missing.status == 404 && !File(folder, "missing.txt").exists())
    check("http: 429 gives its headers", source.fetch("$base/busy", File(folder, "busy.txt")).let { it.status == 429 && it.headers["retry-after"] == "30" })
    check("http: redirect followed", source.fetch("$base/moved", File(folder, "moved.txt")).let { it.status == 200 && File(folder, "moved.txt").readText() == "hello" })
    val cut = source.fetch("$base/cut", File(folder, "cut.txt"))
    check("http: a body cut short is not kept", cut.status == null && !File(folder, "cut.txt").exists() && !File(folder, "cut.txt.part").exists())
    server.stop(0)
    check("http: connection refused gives null", source.fetch("$base/ok", File(folder, "late.txt")).status == null)
}

/** The five real manifests kept in fixtures/manifests (fetched 19/12 and 20/12/2026): shape and the "one request is enough" rule (`[S4-128]`). */
private fun realManifests() {
    val folder = File("tools/carddata_test/fixtures/manifests")
    if (!folder.isDirectory) {
        println("(no real manifests: run from the repository root, tools/carddata_test/fixtures/manifests)")
        return
    }
    fun load(revision: Int): ManifestChanges {
        return File(folder, "$revision.json").bufferedReader(Charsets.UTF_8).use { ManifestReader.read(it) }
    }
    val old = load(33000)
    check("real manifests: 33000 names the nine languages, the set list, 1,323 set files and 1,374 cards", old.languages == setOf("ae", "de", "en", "es", "fr", "it", "ja", "ko", "pt") && old.setListChanged && old.setCodes.size == 1323 && old.konamiIds.size == 1374)
    check("real manifests: 32999 and 33000 are the same", load(32999).let { it.languages == old.languages && it.setCodes == old.setCodes && it.konamiIds == old.konamiIds })
    val middle = load(33650)
    val recent = load(33651)
    check("real manifests: a later revision lists a subset of an earlier one (fetched the same day): 33651 in 33650 in 33000", recent.konamiIds.all { it in middle.konamiIds } && middle.konamiIds.all { it in old.konamiIds } && recent.setCodes.all { it in middle.setCodes } && middle.setCodes.all { it in old.setCodes })
    val newest = load(33652)
    check("real manifests: 33652 (fetched a day later) adds changes the earlier ones could not hold", newest.setCodes == setOf("VJMP-JP") && newest.languages == setOf("ja") && newest.konamiIds.any { it !in old.konamiIds })
}

fun main() {
    realHttp()
    // Manifest reader
    val real33652 = ManifestReader.read(StringReader("""{"data":{"card":{"20528":1,"22564":1,"24189":1},"idx":{"card":{"all":1,"atk":1,"attribute":1,"cardType":1,"def":1,"level":1,"name":{"ja":1},"properties":1},"printcode":{"VJMP-JP":1},"qa":{"answer":{"en":1}}},"meta":{"index":{"qastatus":1},"recent":{"en":{"qa":1}}},"qa":{"24388":1}}}"""))
    check("manifest: real 33652 (a language, a set file, three cards; qa and meta ignored)", real33652.languages == setOf("ja") && real33652.setCodes == setOf("VJMP-JP") && !real33652.setListChanged && real33652.konamiIds == setOf(20528, 22564, 24189))
    val real33651 = ManifestReader.read(StringReader("""{"data":{"card":{"12353":1,"12462":1,"6552":1}}}"""))
    check("manifest: only cards changed -> no language, no set", real33651.languages.isEmpty() && real33651.setCodes.isEmpty() && !real33651.setListChanged && real33651.konamiIds == setOf(12353, 12462, 6552))
    check("manifest: _sets is the set list, not a set file; the value is not looked at (0 = a removed set, still named)", ManifestReader.read(StringReader("""{"data":{"idx":{"printcode":{"_sets":1,"LOB-EN":0,"SDY-EN":1},"card":{"name":{"fr":0,"de":1}}}}}""")).let { it.setListChanged && it.setCodes == setOf("LOB-EN", "SDY-EN") && it.languages == setOf("fr", "de") })
    check("manifest: the earlier assumed shape (bare keys at the third level) names nothing", ManifestReader.read(StringReader("""{"a":{"b":{"fr":{},"LOB-EN":{"x":1}},"z":1},"c":2}""")).let { it.languages.isEmpty() && it.setCodes.isEmpty() && !it.setListChanged && it.konamiIds.isEmpty() })
    check("manifest: not an object is refused", try { ManifestReader.read(StringReader("[1]")); false } catch (error: Exception) { true })
    realManifests()

    scenarios("memory", { InMemoryCardStore() })
    try {
        Class.forName("org.sqlite.JDBC")
        val connections = ArrayList<java.sql.Connection>()
        scenarios("sqlite", {
            val file = File.createTempFile("updater", ".db")
            file.delete()
            val connection = DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath)
            connections.add(connection)
            SqlCardStore(JdbcSqlExecutor(connection))
        })
        for (connection in connections) {
            connection.close()
        }
    } catch (error: Throwable) {
        println("(the SQLite driver could not be loaded: ${error.javaClass.simpleName}; the updater was tested on the in-memory store only)")
    }
    println("$checkCount checks, $failureCount failed")
    if (failureCount > 0) {
        exitProcess(1)
    }
}
