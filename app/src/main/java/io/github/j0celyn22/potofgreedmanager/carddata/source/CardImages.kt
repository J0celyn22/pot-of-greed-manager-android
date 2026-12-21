package io.github.j0celyn22.potofgreedmanager.carddata.source

import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog
import io.github.j0celyn22.potofgreedmanager.carddata.CardImageSource
import io.github.j0celyn22.potofgreedmanager.carddata.ImageSize
import io.github.j0celyn22.potofgreedmanager.wanted.WantedEntry
import java.io.File
import java.util.Locale

/** The card database built on the phone, seen by the display. */
class IndexCatalog(private val index: CardIndex) : CardCatalog {
    override val cardCount: Int
        get() = index.cardCount

    override val languages: List<String>
        get() = index.languages

    override fun name(passcode: String, language: String): String? {
        val card = index.card(passcode) ?: return null
        val languageIndex = index.languages.indexOf(language.lowercase(Locale.ROOT))
        return if (languageIndex >= 0) card.names[languageIndex] else null
    }

    override fun artworkImageIds(passcode: String): List<String> {
        return index.card(passcode)?.imageIds ?: emptyList()
    }

    override fun mainPasscode(code: String): String? {
        return index.passcodeForImageId(code)
    }

    override fun cardmarketPrice(passcode: String): String? {
        return index.cardmarketPrice(passcode)
    }
}

/**
 * The images downloaded from ygoprodeck, kept as files (`images/small/<id>.jpg`, `images/full/<id>.jpg`). `load` is the contract of CardImageSource:
 * blocking, called off the main thread. A held image is returned at once. A missing one is downloaded (paced, one request per image even when several
 * screens ask at the same time) when `isDownloadAllowed()` says so (Wi-Fi rule), then kept for good: it is never requested again. An image that the server
 * does not have is remembered as "not found" for as long as the source is the same (`epoch`, like every other file). When the wanted size is not available,
 * the other size is returned if it is held.
 */
class DownloadingImageSource(
    private val root: File,
    private val http: HttpSource,
    private val pacer: RequestPacer,
    private val negatives: NegativeCache,
    private val epoch: () -> String,
    private val isDownloadAllowed: () -> Boolean,
    private val urls: ImageUrls = ImageUrls(),
) : CardImageSource {
    private val locks = HashMap<String, Any>()

    fun file(imageId: String, size: ImageSize): File {
        return File(root, "images/" + folder(size) + "/" + imageId.trim().trimStart('0') + ".jpg")
    }

    fun isHeld(imageId: String, size: ImageSize): Boolean {
        return file(imageId, size).length() > 0
    }

    override fun holds(imageId: String, size: ImageSize): Boolean {
        return isHeld(imageId, size)
    }

    override fun loadHeld(imageId: String, size: ImageSize): ByteArray? {
        val held = file(imageId, size)
        return if (held.length() > 0) held.readBytes() else null
    }

    override fun load(imageId: String, preferred: ImageSize): ByteArray? {
        val other = if (preferred == ImageSize.FULL) ImageSize.SMALL else ImageSize.FULL
        if (!isHeld(imageId, preferred)) {
            ensure(imageId, preferred)
        }
        for (size in listOf(preferred, other)) {
            val file = file(imageId, size)
            if (file.length() > 0) {
                return file.readBytes()
            }
        }
        return null
    }

    /** Downloads the image when it is not held. Returns true when it is held afterwards. */
    fun ensure(imageId: String, size: ImageSize): Boolean {
        if (isHeld(imageId, size)) {
            return true
        }
        val key = "image/" + folder(size) + "/" + imageId
        val lock = synchronized(locks) { locks.getOrPut(key) { Any() } }
        synchronized(lock) {
            if (isHeld(imageId, size)) {
                return true
            }
            if (negatives.isKnownNotFound(key, epoch()) || !isDownloadAllowed()) {
                return false
            }
            val target = file(imageId, size)
            pacer.acquire()
            val response = http.fetch(urls.url(imageId, size), target)
            return when (DownloadPolicy.classify(response.status)) {
                DownloadOutcome.SUCCESS -> target.length() > 0
                DownloadOutcome.NOT_FOUND -> {
                    negatives.markNotFound(key, epoch())
                    false
                }
                else -> false
            }
        }
    }

    private fun folder(size: ImageSize): String {
        return if (size == ImageSize.FULL) "full" else "small"
    }
}

class ImageUrls(
    private val full: String = "https://images.ygoprodeck.com/images/cards",
    private val small: String = "https://images.ygoprodeck.com/images/cards_small",
) {
    fun url(imageId: String, size: ImageSize): String {
        val base = if (size == ImageSize.FULL) full else small
        return "$base/${imageId.trim().trimStart('0')}.jpg"
    }
}

class ImageTask(val imageId: String, val size: ImageSize)

object ImagePlan {
    /**
     * The images to fetch after a list is imported, most useful first (docs/spec/mobile-card-database.md, section 7): the full image of the needed
     * artwork of every line (artwork 1 when any artwork), then the small image of every other artwork of those cards. No duplicates, nothing held.
     */
    fun forList(entries: List<WantedEntry>, catalog: CardCatalog, isHeld: (String, ImageSize) -> Boolean): List<ImageTask> {
        val tasks = LinkedHashMap<String, ImageTask>()
        for (entry in entries) {
            val images = catalog.artworkImageIds(entry.passcode)
            val needed = if (entry.artwork == null) images.firstOrNull() else images.getOrNull(entry.artwork - 1)
            if (needed != null && !isHeld(needed, ImageSize.FULL)) {
                tasks.putIfAbsent("F$needed", ImageTask(needed, ImageSize.FULL))
            }
        }
        for (entry in entries) {
            for (imageId in catalog.artworkImageIds(entry.passcode)) {
                if (!tasks.containsKey("F$imageId") && !isHeld(imageId, ImageSize.SMALL) && !isHeld(imageId, ImageSize.FULL)) {
                    tasks.putIfAbsent("S$imageId", ImageTask(imageId, ImageSize.SMALL))
                }
            }
        }
        return tasks.values.toList()
    }

    /** Runs the tasks in order; stops when cancelled or when downloads stop being allowed. Returns how many images were fetched. */
    fun run(tasks: List<ImageTask>, source: DownloadingImageSource, isCancelled: () -> Boolean, progress: (Int, Int) -> Unit = { _, _ -> }): Int {
        var fetched = 0
        for ((position, task) in tasks.withIndex()) {
            if (isCancelled()) {
                break
            }
            if (position % 50 == 0) {
                progress(position, tasks.size)
            }
            if (!source.isHeld(task.imageId, task.size) && source.ensure(task.imageId, task.size)) {
                fetched++
            }
        }
        return fetched
    }
}
