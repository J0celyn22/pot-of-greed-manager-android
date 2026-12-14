package io.github.j0celyn22.potofgreedmanager.carddata.source

/** What a name found in a ygoresources manifest stands for (the manifest keys are bare: `en`, `_sets`, `LOB-EN`, `12345`). */
sealed class ManifestTarget {
    class Language(val language: String) : ManifestTarget()
    object SetList : ManifestTarget()
    class SetFile(val setCode: String) : ManifestTarget()
    class KonamiId(val konamiId: Int) : ManifestTarget()
    class Other(val name: String) : ManifestTarget()
}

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

    fun classify(key: String, languages: Collection<String>): ManifestTarget {
        if (key in languages) {
            return ManifestTarget.Language(key)
        }
        if (key == "_sets") {
            return ManifestTarget.SetList
        }
        val konamiId = key.toIntOrNull()
        if (konamiId != null) {
            return ManifestTarget.KonamiId(konamiId)
        }
        if (key.contains('-') && !key.startsWith("-")) {
            return ManifestTarget.SetFile(key)
        }
        return ManifestTarget.Other(key)
    }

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
     * downloaded. manifestKeys = the names listed by each revision between local and remote (null = they could not be read: the revision is
     * then not advanced, so the next run tries again). setCodes = the content of `_sets` (null = not read yet).
     */
    fun plan(
        cardInfoStale: Boolean,
        localRevision: Int,
        remoteRevision: Int?,
        manifestKeys: Set<String>?,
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
            } else if (manifestKeys != null) {
                for (key in manifestKeys) {
                    when (val target = classify(key, languages)) {
                        is ManifestTarget.Language -> languagesToDownload.add(target.language)
                        is ManifestTarget.SetList -> downloadSetList = true
                        is ManifestTarget.SetFile -> if (target.setCode in heldSetFiles) {
                            setFilesToDownload.add(target.setCode)
                        }
                        is ManifestTarget.KonamiId -> Unit
                        is ManifestTarget.Other -> Unit
                    }
                }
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
