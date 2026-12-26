package io.github.j0celyn22.potofgreedmanager.carddata.source

import java.io.File
import java.io.Reader
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** What the updater needs from the network. Android: HttpURLConnection; tests: a fake server. Blocking. */
interface HttpSource {
    /** Downloads `url` into `destination` (only when the status is 2xx; the file is deleted otherwise). status = null for a network error. Header names are lower case. */
    fun fetch(url: String, destination: File): HttpResponse
}

class HttpResponse(val status: Int?, val headers: Map<String, String> = emptyMap())

/** An extra download of cardinfo with a `format` argument (Genesys points). name = fact marker (`genesys`), urlArgument = value in the URL (`genesys%20ocg`). */
class OverlayFormat(val name: String, val urlArgument: String)

class CardDataConfig(
    val languages: List<String> = listOf("en", "fr", "de", "es", "it", "pt", "ja", "ko"),
    val overlays: List<OverlayFormat> = listOf(OverlayFormat("genesys", "genesys"), OverlayFormat("genesys_ocg", "genesys%20ocg")),
    val ygoprodeckApi: String = "https://db.ygoprodeck.com/api/v7",
    val ygoresources: String = "https://db.ygoresources.com",
    /** The loops stop after this many failures in a row that say "try later" (429, 5xx, no network). */
    val maximumConsecutiveRetries: Int = 5,
    /** Set files saved per transaction (one commit per batch, not per file). */
    val setFileBatch: Int = 50,
    /** ZIP of the manual print code files (`[S4-147]`), the last commit of their repository. */
    val manualPrintCodesUrl: String = "https://codeload.github.com/J0celyn22/pot-of-greed-manager-printcodes/zip/HEAD",
) {
    fun versionUrl() = "$ygoprodeckApi/checkDBVer.php"
    fun cardInfoUrl() = "$ygoprodeckApi/cardinfo.php?misc=yes"
    fun overlayUrl(format: OverlayFormat) = "$ygoprodeckApi/cardinfo.php?misc=yes&format=${format.urlArgument}"
    fun konamiUrl(konamiId: Int) = "$ygoprodeckApi/cardinfo.php?konami_id=$konamiId"
    fun nameUrl(language: String) = "$ygoresources/data/idx/card/name/$language"
    fun setListUrl() = "$ygoresources/data/idx/printcode/_sets"
    fun setFileUrl(setCode: String) = "$ygoresources/data/idx/printcode/$setCode"
    fun manifestUrl(revision: Int) = "$ygoresources/manifest/$revision"
}

/** The plain files of the card data (everything else is in the store). Files are replaced atomically; a half-written file is never visible. */
class CardDataFiles(private val root: File) {
    val cardInfo = File(root, "source/cardinfo.json")
    val setList = File(root, "source/printcode/_sets.txt")
    val manualPrintCodes = File(root, "printcode_manual")
    private val temporary = File(root, "tmp")

    fun overlay(name: String) = File(root, "source/overlay_$name.json")

    fun names(language: String) = File(root, "source/names/$language.json")

    fun temporaryFile(name: String): File {
        temporary.mkdirs()
        return File(temporary, name)
    }

    fun install(from: File, to: File) {
        to.parentFile.mkdirs()
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (error: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun heldLanguages(languages: Collection<String>): Set<String> {
        return languages.filter { names(it).exists() }.toSet()
    }

    fun open(file: File): Reader {
        return file.bufferedReader(Charsets.UTF_8)
    }
}

class UpdateReport {
    val notes = ArrayList<String>()
    var cardInfoDownloaded = false
    var languagesDownloaded = 0
    var setFilesDownloaded = 0
    var konamiAsked = 0
    var konamiAnswered = 0
    var indexBuilt = false
    var aborted = false
    var buildReport: BuildReport? = null

    fun note(text: String) {
        notes.add(text)
    }
}

/** Version of the set of facts kept per card: 1 = before `[S4-127]`, 2 = with `cardmarket_price` and `rarity_codes`, 3 = English names from cardinfo, no empty rarity code (`[S4-144]`). Raise it to rebuild from the held cardinfo.json. */
private const val FACTS_FORMAT = "3"

/**
 * One update run of the card data (docs/spec/mobile-card-database.md, sections 3 and 8). Steps are independent: a failure in one never cancels the
 * others. Everything a run downloads is checked before it replaces what is held; the store is written in transactions, so a stopped run is resumed
 * by the next one (what is already stored is not asked again). The new index is handed to `onIndex` as soon as it is saved: the app swaps it in at once.
 * Blocking: call from a background thread. `isCancelled` is polled between requests.
 */
class CardDataUpdater(
    private val http: HttpSource,
    private val pacer: RequestPacer,
    private val store: CardStore,
    private val files: CardDataFiles,
    private val config: CardDataConfig = CardDataConfig(),
    private val isCancelled: () -> Boolean = { false },
    private val progress: (String) -> Unit = {},
    private val onIndex: (CardIndex) -> Unit = {},
    /** The "not found" answers shared with the image downloader (one instance, so neither overwrites the other's answers when saved). null = a private one read from the store. */
    private val sharedNegatives: NegativeCache? = null,
) {
    private val revisionKey = "ygoresources_revision"
    private val versionKey = "cardinfo_version"
    private val lastUpdateKey = "cardinfo_last_update"
    private val factsFormatKey = "facts_format"

    fun run(): UpdateReport {
        val report = UpdateReport()
        val negatives = sharedNegatives ?: NegativeCache().also { it.restore(store.loadNegatives()) }
        var changed = false
        var parsed: CardInfoResult? = null
        var versionToStore: CardInfoVersion? = null

        // ── ygoprodeck: cardinfo and its format overlays ────────────────────────
        progress("Checking the card database version")
        val remoteVersion = fetchVersion(report)
        val storedVersionText = store.meta(versionKey)
        val storedVersion = if (storedVersionText != null) CardInfoVersion(storedVersionText, store.meta(lastUpdateKey) ?: "") else null
        val stale = !files.cardInfo.exists() || UpdatePolicy.cardInfoStale(storedVersion, remoteVersion)
        if (stale && !isCancelled()) {
            progress("Downloading the card database")
            val downloaded = downloadCardInfo(report)
            if (downloaded != null) {
                parsed = downloaded
                changed = true
                versionToStore = remoteVersion
                report.cardInfoDownloaded = true
            }
        }
        val cardInfoEpoch = (remoteVersion ?: storedVersion)?.let { it.databaseVersion + "|" + it.lastUpdate } ?: "unknown"

        // ── ygoresources: names, set list, set files ───────────────────────────
        val remoteRevision = fetchRevision(report)
        val localRevision = store.meta(revisionKey)?.toIntOrNull() ?: 0
        var manifest: ManifestChanges? = null
        if (remoteRevision != null && localRevision != 0 && localRevision < remoteRevision) {
            manifest = fetchManifest(localRevision, report)
            if (manifest != null) {
                // What the manifest names has changed at the source: an earlier "not found" for it is worth one new request.
                manifest.konamiIds.forEach { negatives.forget(it.toString()) }
                manifest.setCodes.forEach { negatives.forget("printcode/$it") }
            }
        }
        val firstPlan = UpdatePolicy.plan(false, localRevision, remoteRevision, manifest, config.languages, files.heldLanguages(config.languages), readSetList(), store.heldSetCodes(), files.setList.exists())
        if (firstPlan.downloadSetList && !isCancelled()) {
            downloadSetList(report)
        }
        val plan = UpdatePolicy.plan(false, localRevision, remoteRevision, manifest, config.languages, files.heldLanguages(config.languages), readSetList(), store.heldSetCodes(), files.setList.exists())
        for (language in plan.languagesToDownload.sorted()) {
            if (isCancelled()) {
                report.aborted = true
                break
            }
            progress("Downloading names ($language)")
            if (downloadValidated(config.nameUrl(language), files.names(language), "names $language", report) { NameIndexReader.read(it) }) {
                report.languagesDownloaded++
                changed = true
            }
        }
        val revisionEpoch = "revision " + (remoteRevision ?: localRevision)
        val setsComplete = downloadSetFiles(plan.setFilesToDownload, negatives, revisionEpoch, report)
        if (report.setFilesDownloaded > 0) {
            changed = true
        }
        if (remoteRevision != null && plan.newRevision != null && setsComplete && !report.aborted) {
            store.setMeta(revisionKey, plan.newRevision.toString())
        }

        // ── Manual print code files (`[S4-147]`): downloaded only when none is held ──
        if (!ManualPrintCodes.isHeld(files.manualPrintCodes) && !isCancelled()) {
            if (downloadManualPrintCodes(report)) {
                changed = true
            }
        }

        // ── Build, save, hand over ─────────────────────────────────────────────
        // A store built before `[S4-127]` has no price and no rarity codes: it is rebuilt once from the held cardinfo.json (no download).
        val needIndex = store.meta("languages") == null || store.meta(factsFormatKey) != FACTS_FORMAT
        var built: BuildResult? = null
        // Building is local work: it also runs after a cancel or an abort, so that what was downloaded (and its version) is never wasted.
        if (changed || needIndex) {
            built = buildAndSave(parsed, versionToStore, report)
        }

        // ── Konami IDs that no card reached: one request each, answers kept ────
        val unreached = built?.report?.unreachedKonamiIds ?: (store.meta("unreached_konami")?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList())
        if (unreached.isNotEmpty() && !isCancelled()) {
            val ids = UpdatePolicy.konamiIdsToAsk(unreached, store.konamiAnswers().keys, negatives, cardInfoEpoch)
            if (askKonamiIds(ids, negatives, cardInfoEpoch, report) > 0 && !isCancelled()) {
                buildAndSave(null, null, report)
            }
        }
        store.saveNegatives(negatives.export())
        return report
    }

    // ── ygoprodeck ───────────────────────────────────────────────────────────

    private fun fetchVersion(report: UpdateReport): CardInfoVersion? {
        val target = files.temporaryFile("version.json")
        pacer.acquire()
        val response = http.fetch(config.versionUrl(), target)
        if (DownloadPolicy.classify(response.status) != DownloadOutcome.SUCCESS) {
            report.note("checkDBVer failed (status ${response.status})")
            target.delete()
            return null
        }
        return try {
            files.open(target).use { CardInfoVersionReader.read(it) }
        } catch (error: Exception) {
            report.note("checkDBVer answer not readable: ${error.message}")
            null
        } finally {
            target.delete()
        }
    }

    /** Downloads cardinfo and the overlays, checks them, installs them, returns the merged cards. Anything wrong: nothing is replaced, null. */
    private fun downloadCardInfo(report: UpdateReport): CardInfoResult? {
        val baseTemp = files.temporaryFile("cardinfo.json")
        pacer.acquire()
        val response = http.fetch(config.cardInfoUrl(), baseTemp)
        if (DownloadPolicy.classify(response.status) != DownloadOutcome.SUCCESS) {
            report.note("cardinfo not downloaded (status ${response.status}); the held file stays in use")
            baseTemp.delete()
            return null
        }
        val base = try {
            files.open(baseTemp).use { CardInfoReader.read(it) }
        } catch (error: Exception) {
            report.note("cardinfo refused (${error.message}); the held file stays in use")
            baseTemp.delete()
            return null
        }
        if (base.cards.isEmpty()) {
            report.note("cardinfo refused (no card); the held file stays in use")
            baseTemp.delete()
            return null
        }
        var merged = base
        val installs = ArrayList<Pair<File, File>>()
        installs.add(Pair(baseTemp, files.cardInfo))
        for (format in config.overlays) {
            if (isCancelled()) {
                break
            }
            val overlayTemp = files.temporaryFile("overlay_${format.name}.json")
            pacer.acquire()
            val overlayResponse = http.fetch(config.overlayUrl(format), overlayTemp)
            var source: File? = null
            if (DownloadPolicy.classify(overlayResponse.status) == DownloadOutcome.SUCCESS) {
                source = overlayTemp
                installs.add(Pair(overlayTemp, files.overlay(format.name)))
            } else {
                report.note("overlay ${format.name} not downloaded (status ${overlayResponse.status})")
                overlayTemp.delete()
                if (files.overlay(format.name).exists()) {
                    source = files.overlay(format.name)
                }
            }
            if (source != null) {
                try {
                    val overlay = files.open(source).use { CardInfoReader.read(it) }
                    merged = CardInfoOverlay.merge(merged, overlay, format.name).result
                } catch (error: Exception) {
                    report.note("overlay ${format.name} refused (${error.message})")
                    installs.removeAll { it.first == overlayTemp }
                    overlayTemp.delete()
                }
            }
        }
        for ((from, to) in installs) {
            files.install(from, to)
        }
        return merged
    }

    private fun loadCardInfoFromFiles(report: UpdateReport): CardInfoResult? {
        if (!files.cardInfo.exists()) {
            report.note("no cardinfo file to build the index from")
            return null
        }
        return try {
            var merged = files.open(files.cardInfo).use { CardInfoReader.read(it) }
            for (format in config.overlays) {
                if (files.overlay(format.name).exists()) {
                    val overlay = files.open(files.overlay(format.name)).use { CardInfoReader.read(it) }
                    merged = CardInfoOverlay.merge(merged, overlay, format.name).result
                }
            }
            merged
        } catch (error: Exception) {
            report.note("held cardinfo not readable: ${error.message}")
            null
        }
    }

    // ── ygoresources ─────────────────────────────────────────────────────────

    private fun fetchRevision(report: UpdateReport): Int? {
        val target = files.temporaryFile("manifest0.json")
        pacer.acquire()
        val response = http.fetch(config.manifestUrl(0), target)
        target.delete()
        val revision = response.headers["x-cache-revision"]?.trim()?.toIntOrNull()
        if (DownloadPolicy.classify(response.status) != DownloadOutcome.SUCCESS || revision == null) {
            report.note("ygoresources revision not readable (status ${response.status})")
            return null
        }
        return revision
    }

    /**
     * What changed since the held revision, or null when it cannot be read (the revision is then not advanced). One request is enough: the
     * manifest of a revision lists every path changed since that revision (`[S4-128]`), so the manifests of the later revisions add nothing.
     */
    private fun fetchManifest(local: Int, report: UpdateReport): ManifestChanges? {
        val target = files.temporaryFile("manifest$local.json")
        pacer.acquire()
        val response = http.fetch(config.manifestUrl(local), target)
        if (DownloadPolicy.classify(response.status) != DownloadOutcome.SUCCESS) {
            report.note("manifest $local not readable (status ${response.status})")
            target.delete()
            return null
        }
        return try {
            files.open(target).use { ManifestReader.read(it) }
        } catch (error: Exception) {
            report.note("manifest $local refused: ${error.message}")
            null
        } finally {
            target.delete()
        }
    }

    private fun readSetList(): List<String>? {
        if (!files.setList.exists()) {
            return null
        }
        return try {
            files.open(files.setList).use { SetFileReader.readSetList(it) }
        } catch (error: Exception) {
            null
        }
    }

    private fun downloadSetList(report: UpdateReport) {
        progress("Downloading the list of sets")
        downloadValidated(config.setListUrl(), files.setList, "set list", report) { SetFileReader.readSetList(it) }
    }

    /** Returns true when every file asked was stored (or known missing), false when the loop stopped early. */
    private fun downloadSetFiles(wanted: Set<String>, negatives: NegativeCache, epoch: String, report: UpdateReport): Boolean {
        val todo = wanted.filter { !negatives.isKnownNotFound("printcode/$it", epoch) }.sorted()
        var done = 0
        var retries = 0
        var complete = true
        val batch = ArrayList<Pair<String, Map<String, Int>>>()
        fun flush() {
            if (batch.isEmpty()) {
                return
            }
            val pending = ArrayList(batch)
            batch.clear()
            store.inTransaction {
                for ((setCode, suffixes) in pending) {
                    store.putPrintCodes(setCode, suffixes)
                }
            }
            report.setFilesDownloaded += pending.size
        }
        try {
            for (setCode in todo) {
                if (isCancelled()) {
                    report.aborted = true
                    complete = false
                    break
                }
                done++
                if (done % 100 == 1) {
                    progress("Downloading print codes ($done / ${todo.size})")
                }
                val target = files.temporaryFile("set.json")
                pacer.acquire()
                val response = http.fetch(config.setFileUrl(setCode), target)
                when (DownloadPolicy.classify(response.status)) {
                    DownloadOutcome.SUCCESS -> {
                        retries = 0
                        try {
                            batch.add(Pair(setCode, files.open(target).use { SetFileReader.read(it) }))
                        } catch (error: Exception) {
                            report.note("set file $setCode refused: ${error.message}")
                            complete = false
                        }
                        target.delete()
                        if (batch.size >= config.setFileBatch) {
                            flush()
                        }
                    }
                    DownloadOutcome.NOT_FOUND -> {
                        retries = 0
                        negatives.markNotFound("printcode/$setCode", epoch)
                    }
                    else -> {
                        target.delete()
                        retries++
                        complete = false
                        if (retries >= config.maximumConsecutiveRetries) {
                            report.note("print code download stopped after $retries failures in a row (status ${response.status}); the next run continues")
                            report.aborted = true
                            break
                        }
                    }
                }
            }
        } finally {
            flush()
        }
        return complete
    }

    private fun downloadManualPrintCodes(report: UpdateReport): Boolean {
        progress("Downloading the manual print codes")
        val archive = files.temporaryFile("printcodes.zip")
        pacer.acquire()
        val response = http.fetch(config.manualPrintCodesUrl, archive)
        if (DownloadPolicy.classify(response.status) != DownloadOutcome.SUCCESS) {
            report.note("manual print codes not downloaded (status ${response.status})")
            archive.delete()
            return false
        }
        return try {
            ManualPrintCodes.install(archive, files.temporaryFile("printcode_manual"), files.manualPrintCodes)
            true
        } catch (error: Exception) {
            report.note("manual print codes refused: ${error.message}")
            false
        } finally {
            archive.delete()
        }
    }

    // ── Build ────────────────────────────────────────────────────────────────

    private fun buildAndSave(parsed: CardInfoResult?, version: CardInfoVersion?, report: UpdateReport): BuildResult? {
        progress("Building the card database")
        val cards = parsed ?: loadCardInfoFromFiles(report) ?: return null
        val nameIndexes = HashMap<String, Map<String, List<Int>>>()
        for (language in config.languages) {
            val file = files.names(language)
            if (file.exists()) {
                try {
                    nameIndexes[language] = files.open(file).use { NameIndexReader.read(it) }
                } catch (error: Exception) {
                    report.note("held names $language not readable: ${error.message}")
                }
            }
        }
        val result = CardIndexBuilder.build(cards, nameIndexes, config.languages, loadPrintCodes(report), store.konamiAnswers().mapValues { it.value })
        store.inTransaction {
            store.saveIndex(result, cards.cards)
            if (version != null) {
                store.setMeta(versionKey, version.databaseVersion)
                store.setMeta(lastUpdateKey, version.lastUpdate)
            }
            store.setMeta("unreached_konami", result.report.unreachedKonamiIds.joinToString(","))
            store.setMeta(factsFormatKey, FACTS_FORMAT)
        }
        report.indexBuilt = true
        report.buildReport = result.report
        onIndex(result.index)
        return result
    }

    private fun loadPrintCodes(report: UpdateReport): PrintCodeTable {
        val table = store.loadPrintCodeTable()
        ManualPrintCodes.addTo(table, files.manualPrintCodes) { report.note(it) }
        return table
    }

    private fun askKonamiIds(ids: List<Int>, negatives: NegativeCache, epoch: String, report: UpdateReport): Int {
        var answered = 0
        var retries = 0
        for ((position, konamiId) in ids.withIndex()) {
            if (isCancelled()) {
                report.aborted = true
                break
            }
            if (position % 20 == 0) {
                progress("Asking for missing cards (${position} / ${ids.size})")
            }
            val target = files.temporaryFile("konami.json")
            pacer.acquire()
            val response = http.fetch(config.konamiUrl(konamiId), target)
            report.konamiAsked++
            when (DownloadPolicy.classify(response.status)) {
                DownloadOutcome.SUCCESS -> {
                    retries = 0
                    try {
                        val card = files.open(target).use { CardInfoReader.read(it, keepFacts = false) }.cards.firstOrNull()
                        if (card != null) {
                            store.putKonamiAnswer(konamiId, card.passcode)
                            answered++
                            report.konamiAnswered++
                        } else {
                            negatives.markNotFound(konamiId.toString(), epoch)
                        }
                    } catch (error: Exception) {
                        negatives.markNotFound(konamiId.toString(), epoch)
                    }
                    target.delete()
                }
                DownloadOutcome.NOT_FOUND -> {
                    retries = 0
                    negatives.markNotFound(konamiId.toString(), epoch)
                    target.delete()
                }
                else -> {
                    target.delete()
                    retries++
                    if (retries >= config.maximumConsecutiveRetries) {
                        report.note("Konami ID requests stopped after $retries failures in a row; the next run continues")
                        report.aborted = true
                        break
                    }
                }
            }
        }
        return answered
    }

    // ── Shared ───────────────────────────────────────────────────────────────

    /** Downloads, checks with `validate` (throws if the file is not what was asked), then installs. The held file is replaced only after the check. */
    private fun <T> downloadValidated(url: String, destination: File, label: String, report: UpdateReport, validate: (Reader) -> T): Boolean {
        val target = files.temporaryFile(destination.name + ".new")
        pacer.acquire()
        val response = http.fetch(url, target)
        if (DownloadPolicy.classify(response.status) != DownloadOutcome.SUCCESS) {
            report.note("$label not downloaded (status ${response.status})")
            target.delete()
            return false
        }
        return try {
            files.open(target).use { validate(it) }
            files.install(target, destination)
            true
        } catch (error: Exception) {
            report.note("$label refused: ${error.message}")
            target.delete()
            false
        }
    }
}

/**
 * ygoresources manifests (`[S4-128]`, shape checked on real manifests 32999, 33000, 33650, 33651 and 33652): `data.card.<konami id>`,
 * `data.idx.card.name.<language>`, `data.idx.printcode.<set code>` and `data.idx.printcode._sets`. The value is not looked at: 31 of the 1,324 set codes of manifest 33000 have the value 0 (sets that
 * no longer exist), and the Desktop invalidates every key it finds. Everything else (`meta`, `qa`, the other `idx.card` fields) is skipped.
 */
object ManifestReader {
    fun read(reader: Reader): ManifestChanges {
        val source = JsonPullReader(reader)
        val languages = LinkedHashSet<String>()
        val setCodes = LinkedHashSet<String>()
        val konamiIds = LinkedHashSet<Int>()
        var setListChanged = false
        source.beginObject()
        while (source.hasNext()) {
            val name = source.nextName()
            if (name == "data" && source.peek() == JsonToken.BEGIN_OBJECT) {
                source.beginObject()
                while (source.hasNext()) {
                    when (source.nextName()) {
                        "card" -> readFlags(source) { key -> key.toIntOrNull()?.let { konamiIds.add(it) } }
                        "idx" -> readIndex(source, languages, setCodes) { setListChanged = true }
                        else -> source.skipValue()
                    }
                }
                source.endObject()
            } else {
                source.skipValue()
            }
        }
        source.endObject()
        source.requireEndOfDocument()
        return ManifestChanges(languages, setListChanged, setCodes, konamiIds)
    }

    private fun readIndex(source: JsonPullReader, languages: MutableSet<String>, setCodes: MutableSet<String>, onSetList: () -> Unit) {
        if (source.peek() != JsonToken.BEGIN_OBJECT) {
            source.skipValue()
            return
        }
        source.beginObject()
        while (source.hasNext()) {
            when (source.nextName()) {
                "card" -> readCardIndex(source, languages)
                "printcode" -> readFlags(source) { key ->
                    if (key == "_sets") {
                        onSetList()
                    } else {
                        setCodes.add(key)
                    }
                }
                else -> source.skipValue()
            }
        }
        source.endObject()
    }

    private fun readCardIndex(source: JsonPullReader, languages: MutableSet<String>) {
        if (source.peek() != JsonToken.BEGIN_OBJECT) {
            source.skipValue()
            return
        }
        source.beginObject()
        while (source.hasNext()) {
            if (source.nextName() == "name") {
                readFlags(source) { key -> languages.add(key) }
            } else {
                source.skipValue()
            }
        }
        source.endObject()
    }

    /** An object whose keys are the changed names: `onKey` is called for each key, whatever its value (a non-object is skipped). */
    private fun readFlags(source: JsonPullReader, onKey: (String) -> Unit) {
        if (source.peek() != JsonToken.BEGIN_OBJECT) {
            source.skipValue()
            return
        }
        source.beginObject()
        while (source.hasNext()) {
            val key = source.nextName()
            source.skipValue()
            onKey(key)
        }
        source.endObject()
    }
}
