package io.github.j0celyn22.potofgreedmanager

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog
import io.github.j0celyn22.potofgreedmanager.carddata.CardImageSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataConfig
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataFiles
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardDataUpdater
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardIndex
import io.github.j0celyn22.potofgreedmanager.carddata.source.CardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.ConnectionKind
import io.github.j0celyn22.potofgreedmanager.carddata.source.DataUpdateSettings
import io.github.j0celyn22.potofgreedmanager.carddata.source.DownloadingImageSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.FirstDownloadEstimates
import io.github.j0celyn22.potofgreedmanager.carddata.source.GateVerdict
import io.github.j0celyn22.potofgreedmanager.carddata.source.HttpUrlConnectionSource
import io.github.j0celyn22.potofgreedmanager.carddata.source.ImagePlan
import io.github.j0celyn22.potofgreedmanager.carddata.source.IndexCatalog
import io.github.j0celyn22.potofgreedmanager.carddata.source.IndexCodeResolver
import io.github.j0celyn22.potofgreedmanager.carddata.source.ManualPrintCodes
import io.github.j0celyn22.potofgreedmanager.carddata.source.NegativeCache
import io.github.j0celyn22.potofgreedmanager.carddata.source.RequestPacer
import io.github.j0celyn22.potofgreedmanager.carddata.source.SqlCardStore
import io.github.j0celyn22.potofgreedmanager.carddata.source.UpdateGate
import io.github.j0celyn22.potofgreedmanager.carddata.source.UpdateReport
import io.github.j0celyn22.potofgreedmanager.wanted.CodeResolver
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import java.io.File

/**
 * The card data the display uses: names and artworks (`database`) and the images (`images`, downloaded when first shown). The name is kept from the
 * pack time so that the screens do not change; there is no pack any more (docs/spec/mobile-card-database.md).
 */
class CardPack(val database: CardCatalog, val images: CardImageSource)

/** A question to put to the person before card data is downloaded. */
sealed interface CardDataPrompt {
    /** First build of the database: warning with "Download now" and "Later". */
    class FirstDownload(val text: String) : CardDataPrompt

    /** Only a metered network is available and the setting forbids it: "Use mobile data this time". */
    class MobileDataBlocked(val text: String) : CardDataPrompt
}

/**
 * Owns the card database on the phone: the SQLite store, the downloaded files and images, the update run and the network rule (unmetered only unless the
 * setting allows mobile data). Not compiled by the author (Android classes): the logic it calls is tested on the JVM (`tools/carddata_test`).
 * Every method that touches the disk or the network blocks: call it from a background thread.
 */
class CardDataService(private val context: Context) {
    private val preferences = context.getSharedPreferences("carddata", Context.MODE_PRIVATE)
    private val root = File(context.filesDir, "carddata")
    private val files = CardDataFiles(root)
    private val http = HttpUrlConnectionSource()
    private val pacer = RequestPacer(REQUESTS_PER_SECOND, { System.currentTimeMillis() }, { Thread.sleep(it) })
    private val negatives = NegativeCache()
    private val config = CardDataConfig()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val storeLock = Any()
    private var storeBacking: CardStore? = null

    @Volatile
    private var epochText = "unknown"

    @Volatile
    private var meteredAllowedOnce = false

    @Volatile
    private var index: CardIndex? = null

    private val images = DownloadingImageSource(root, http, pacer, negatives, { epochText }, { allowedNow() })

    var allowMeteredData: Boolean
        get() = preferences.getBoolean(KEY_METERED, false)
        set(value) {
            preferences.edit().putBoolean(KEY_METERED, value).apply()
        }

    private fun store(): CardStore {
        synchronized(storeLock) {
            storeBacking?.let { return it }
            root.mkdirs()
            val database = SQLiteDatabase.openOrCreateDatabase(File(root, "carddata.db"), null)
            database.enableWriteAheadLogging()
            val opened = SqlCardStore(AndroidSqlExecutor(database))
            negatives.restore(opened.loadNegatives())
            storeBacking = opened
            return opened
        }
    }

    private fun settings(): DataUpdateSettings {
        return DataUpdateSettings(allowMeteredData)
    }

    fun connection(): ConnectionKind {
        val network = connectivity.activeNetwork ?: return ConnectionKind.NONE
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return ConnectionKind.NONE
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return ConnectionKind.NONE
        }
        return if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) ConnectionKind.UNMETERED else ConnectionKind.METERED
    }

    private fun allowedNow(): Boolean {
        return UpdateGate.allows(connection(), settings(), meteredAllowedOnce)
    }

    /**
     * Deletes the ZIP of the abandoned card pack (`card_pack.zip`, its `.tmp`, and the copy put by hand in the app's external files folder). The pack was
     * about 2 GB and nothing reads it any more. Only these exact file names are touched. Returns the number of bytes freed.
     */
    fun removeLegacyPack(): Long {
        var freed = 0L
        val candidates = listOfNotNull(
            File(context.filesDir, "card_pack.zip"),
            File(context.filesDir, "card_pack.zip.tmp"),
            context.getExternalFilesDir(null)?.let { File(it, "card_pack.zip") },
        )
        for (file in candidates) {
            if (file.isFile) {
                val size = file.length()
                if (file.delete()) {
                    freed += size
                }
            }
        }
        return freed
    }

    // ── What the display uses ────────────────────────────────────────────────

    /** The stored index (no network, no parsing of cardinfo), or null when the database was never built. */
    fun loadPack(): CardPack? {
        val loaded = store().loadIndex() ?: return null
        return install(loaded)
    }

    private fun install(newIndex: CardIndex): CardPack {
        val saved = store()
        epochText = (saved.meta("cardinfo_version") ?: "?") + "|" + (saved.meta("cardinfo_last_update") ?: "?")
        index = newIndex
        return CardPack(IndexCatalog(newIndex), images)
    }

    /** Resolves print codes and image ids of the compact file to pass codes; null until the index is loaded. */
    fun resolver(): CodeResolver? {
        val current = index ?: return null
        return IndexCodeResolver(current, lazy {
            val table = store().loadPrintCodeTable()
            ManualPrintCodes.addTo(table, files.manualPrintCodes)
            table
        })
    }

    fun lastUpdateText(): String {
        return store().meta("cardinfo_last_update") ?: "never"
    }

    // ── Updates ──────────────────────────────────────────────────────────────

    fun verdict(userRequestedNow: Boolean, meteredOnce: Boolean): GateVerdict {
        return UpdateGate.decide(store(), connection(), settings(), userRequestedNow, meteredOnce)
    }

    fun firstDownloadText(): String {
        val estimate = FirstDownloadEstimates.estimate(config, REQUESTS_PER_SECOND)
        val minutes = (estimate.minimumSeconds + 59) / 60
        return "The card database (names in 8 languages, artworks, print codes) is built from the same public sources as the Desktop version. " +
            "It needs about ${estimate.requests} requests, at least $minutes minutes, and a few hundred MB of data. It continues where it stopped if it is interrupted. " +
            "Images are downloaded later, when needed."
    }

    fun confirmFirstDownload() {
        UpdateGate.confirmFirstDownload(store())
    }

    fun deferFirstDownload() {
        UpdateGate.deferFirstDownload(store())
    }

    /** One update run. `onIndex` is called with the new card data as soon as it is saved (the app swaps it in at once). */
    fun runUpdate(meteredOnce: Boolean, isCancelled: () -> Boolean, progress: (String) -> Unit, onIndex: (CardPack) -> Unit): UpdateReport {
        meteredAllowedOnce = meteredOnce
        try {
            val updater = CardDataUpdater(
                http,
                pacer,
                store(),
                files,
                config,
                { isCancelled() || !allowedNow() },
                progress,
                { newIndex -> onIndex(install(newIndex)) },
                negatives,
            )
            return updater.run()
        } finally {
            meteredAllowedOnce = false
        }
    }

    fun describe(report: UpdateReport): String {
        val text = StringBuilder()
        val built = report.buildReport
        if (built != null) {
            text.append("card data: ${built.cardCount} cards, ${built.unjoinedPasscodes.size} without a Konami ID (English name only), from ${lastUpdateText()}")
        } else {
            text.append("card data: up to date (${lastUpdateText()})")
        }
        if (report.aborted) {
            text.append("; update interrupted, it continues next time")
        }
        if (report.notes.isNotEmpty()) {
            text.append("; ").append(report.notes.take(2).joinToString("; "))
        }
        return text.toString()
    }

    // ── Images ───────────────────────────────────────────────────────────────

    /** Downloads, in the background, the images the list needs (needed artworks in full size first, the other artworks small). Returns how many were fetched. */
    fun prefetchImages(list: WantedList, isCancelled: () -> Boolean): Int {
        val current = index ?: return 0
        val tasks = ImagePlan.forList(list.entries, IndexCatalog(current)) { imageId, size -> images.isHeld(imageId, size) }
        return ImagePlan.run(tasks, images, { isCancelled() || !allowedNow() })
    }

    /** Saves what the image downloader learned ("not found" answers). Call when the app goes to the background. */
    fun persistNegatives() {
        store().saveNegatives(negatives.export())
    }

    private companion object {
        const val KEY_METERED = "allow_metered_data"
        const val REQUESTS_PER_SECOND = 10.0
    }
}
