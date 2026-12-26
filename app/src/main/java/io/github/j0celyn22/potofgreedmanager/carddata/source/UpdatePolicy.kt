package io.github.j0celyn22.potofgreedmanager.carddata.source

/**
 * What one ygoresources manifest says changed since its revision (`[S4-M135]`). The real shape is
 * `{"data":{"card":{"<konami id>":1},"idx":{"card":{"name":{"<language>":1}},"printcode":{"_sets":1,"<set code>":1}},"meta":{},"qa":{}}}`;
 * only the paths below are used, the rest is skipped.
 */
class ManifestChanges(
    /** `data.idx.card.name.<language>`: the name indexes that changed. */
    val languages: Set<String>,
    /** `data.idx.printcode._sets`: the list of sets changed. */
    val setListChanged: Boolean,
    /** `data.idx.printcode.<set code>`: the set files that changed. */
    val setCodes: Set<String>,
    /** `data.card.<konami id>`: the cards that changed (a "not found" answer kept for one of them is worth asking again). */
    val konamiIds: Set<Int>,
)

/** What the update has to do, decided from facts only (no I/O here). */
class UpdatePlan(
    val downloadCardInfo: Boolean,
    val languagesToDownload: Set<String>,
    val downloadSetList: Boolean,
    /** Set files to download: the ones not held yet (initial build) and the held ones that a manifest says changed. */
    val setFilesToDownload: Set<String>,
    val newRevision: Int?,
)

object UpdatePolicy {

    /**
     * cardinfo.json is stale when it is not held, or when ygoprodeck's `checkDBVer.php` gives another `database_version` or another `last_update`
     * than the ones stored when the file was downloaded (compared as text: no time zone to guess). If the check itself failed (remote null) and a
     * file is held, nothing is downloaded: no evidence, the next run asks again.
     */
    fun cardInfoStale(stored: CardInfoVersion?, remote: CardInfoVersion?): Boolean {
        if (stored == null) {
            return true
        }
        if (remote == null) {
            return false
        }
        return stored.databaseVersion != remote.databaseVersion || stored.lastUpdate != remote.lastUpdate
    }

    /**
     * Plan of one update run. Every step is independent: a failure to read the remote revision (remoteRevision null) does not cancel the
     * cardinfo check, which was the case in the Desktop's `updateCache`. localRevision 0 = first run: nothing to invalidate, what is absent is
     * downloaded. manifest = what the manifest of the held revision lists, which is everything changed since (`[S4-M135]`; null = it could not be read: the
     * revision is then not advanced, so the next run tries again). setCodes = the content of `_sets` (null = not read yet).
     */
    fun plan(
        cardInfoStale: Boolean,
        localRevision: Int,
        remoteRevision: Int?,
        manifest: ManifestChanges?,
        languages: Collection<String>,
        heldLanguages: Set<String>,
        setCodes: Collection<String>?,
        heldSetFiles: Set<String>,
        setListHeld: Boolean,
    ): UpdatePlan {
        val languagesToDownload = HashSet<String>(languages.filter { it !in heldLanguages })
        var downloadSetList = !setListHeld
        val setFilesToDownload = HashSet<String>()
        if (setCodes != null) {
            setFilesToDownload.addAll(setCodes.filter { it !in heldSetFiles })
        }
        var newRevision: Int? = null
        if (remoteRevision != null) {
            if (localRevision == 0 || localRevision >= remoteRevision) {
                newRevision = remoteRevision
            } else if (manifest != null) {
                languagesToDownload.addAll(manifest.languages.filter { it in languages })
                if (manifest.setListChanged) {
                    downloadSetList = true
                }
                setFilesToDownload.addAll(manifest.setCodes.filter { it in heldSetFiles })
                newRevision = remoteRevision
            }
        }
        return UpdatePlan(cardInfoStale, languagesToDownload, downloadSetList, setFilesToDownload, newRevision)
    }

    /** Konami IDs to ask the network (one request each): not answered before, and not known as "not found" for the current epoch. */
    fun konamiIdsToAsk(unreached: Collection<Int>, answered: Set<Int>, negative: NegativeCache, epoch: String): List<Int> {
        return unreached.filter { it !in answered && !negative.isKnownNotFound(it.toString(), epoch) }
    }
}

/** The version of cardinfo.json as ygoprodeck's `checkDBVer.php` gives it: `[{"database_version":"148.34","last_update":"2026-12-13 00:05:44"}]`. */
class CardInfoVersion(val databaseVersion: String, val lastUpdate: String)

object CardInfoVersionReader {
    fun read(reader: java.io.Reader): CardInfoVersion {
        val source = JsonPullReader(reader)
        var version: String? = null
        var lastUpdate: String? = null
        source.beginArray()
        if (source.hasNext()) {
            source.beginObject()
            while (source.hasNext()) {
                when (source.nextName()) {
                    "database_version" -> version = source.nextString()
                    "last_update" -> lastUpdate = source.nextString()
                    else -> source.skipValue()
                }
            }
            source.endObject()
        }
        while (source.hasNext()) {
            source.skipValue()
        }
        source.endArray()
        source.requireEndOfDocument()
        return CardInfoVersion(version ?: throw JsonFormatException("no database_version"), lastUpdate ?: throw JsonFormatException("no last_update"))
    }
}

/**
 * Spaces the requests out (the Desktop's FileFetcher limits how many run at the same time, not how many start per second: its
 * semaphore of 20 is released as soon as a request ends). acquire() blocks until the next slot. clock and sleeper are injected for tests.
 */
class RequestPacer(requestsPerSecond: Double, private val clock: () -> Long, private val sleeper: (Long) -> Unit) {
    private val intervalMillis: Long = Math.max(1L, Math.round(1000.0 / requestsPerSecond))
    private var nextSlotMillis = Long.MIN_VALUE

    @Synchronized
    fun acquire() {
        val now = clock()
        val slot = if (nextSlotMillis == Long.MIN_VALUE || nextSlotMillis < now) now else nextSlotMillis
        nextSlotMillis = slot + intervalMillis
        if (slot > now) {
            sleeper(slot - now)
        }
    }
}

/** The answer to a download, as the policy sees it. */
enum class DownloadOutcome { SUCCESS, NOT_MODIFIED, NOT_FOUND, RETRY_LATER }

object DownloadPolicy {
    /** 2xx success; 304 not modified; 429 and 5xx and network errors (status null) retry later; other 4xx: the file does not exist. */
    fun classify(status: Int?): DownloadOutcome {
        return when {
            status == null -> DownloadOutcome.RETRY_LATER
            status in 200..299 -> DownloadOutcome.SUCCESS
            status == 304 -> DownloadOutcome.NOT_MODIFIED
            status == 408 || status == 429 -> DownloadOutcome.RETRY_LATER
            status in 400..499 -> DownloadOutcome.NOT_FOUND
            else -> DownloadOutcome.RETRY_LATER
        }
    }
}

/**
 * Keys that answered "not found" (a Konami ID, an image): they are **not asked again for as long as the source has not changed** (no timer:
 * the database is small and the answer is kept). `epoch` identifies the state of the source, for example the `database_version` of cardinfo:
 * a new epoch makes every earlier "not found" retryable once. A key a manifest names is cleared by `forget`. Persist `export()` and
 * `restore()` it (the store's `fetch_log`).
 */
class NegativeCache {
    private val recordedEpoch = HashMap<String, String>()

    @Synchronized
    fun markNotFound(key: String, epoch: String) {
        recordedEpoch[key] = epoch
    }

    @Synchronized
    fun isKnownNotFound(key: String, epoch: String): Boolean {
        return recordedEpoch[key] == epoch
    }

    @Synchronized
    fun forget(key: String) {
        recordedEpoch.remove(key)
    }

    @Synchronized
    fun export(): Map<String, String> {
        return HashMap(recordedEpoch)
    }

    @Synchronized
    fun restore(saved: Map<String, String>) {
        recordedEpoch.clear()
        recordedEpoch.putAll(saved)
    }
}
