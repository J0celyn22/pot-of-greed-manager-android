package io.github.j0celyn22.potofgreedmanager.carddata.source

/** What the phone is connected to. UNMETERED = Wi-Fi without a data limit (Android: NET_CAPABILITY_NOT_METERED); METERED = mobile data or a limited hotspot. */
enum class ConnectionKind { UNMETERED, METERED, NONE }

/** The user's setting: by default nothing is downloaded on a metered connection. The same rule for the first download and for the updates. */
class DataUpdateSettings(val allowMeteredData: Boolean = false)

enum class GateVerdict {
    PROCEED,

    /** First build of the database: show the warning (size, duration) with "Download now" and "Later". */
    ASK_FIRST_DOWNLOAD,

    /** The user chose "Later" for the first download: do not start and do not ask again by itself. */
    DEFERRED,

    /** Connected, but only to a metered network and the setting forbids it. */
    WAIT_FOR_UNMETERED,

    NO_CONNECTION,
}

/**
 * Decides whether an update run may start (docs/spec/mobile-card-database.md, section 8). Pure. The Android side gives the connection kind, reads and writes
 * the answers of the first-download dialog through the store (`firstDownloadConfirmed`, `firstDownloadDeferred`), and polls `allows` between requests
 * (through the `isCancelled` of CardDataUpdater) so that a run stops when Wi-Fi is lost.
 */
object UpdateGate {
    const val CONFIRMED_KEY = "first_download_confirmed"
    const val DEFERRED_KEY = "first_download_deferred"

    fun allows(connection: ConnectionKind, settings: DataUpdateSettings, meteredAllowedOnce: Boolean = false): Boolean {
        return when (connection) {
            ConnectionKind.NONE -> false
            ConnectionKind.UNMETERED -> true
            ConnectionKind.METERED -> settings.allowMeteredData || meteredAllowedOnce
        }
    }

    /**
     * isFirstBuild: the store holds no index yet. userRequestedNow: the person pressed "Update now" (an explicit request asks again after a "Later").
     * meteredAllowedOnce: the person agreed in a dialog to use mobile data for this run only.
     */
    fun decide(
        connection: ConnectionKind,
        settings: DataUpdateSettings,
        isFirstBuild: Boolean,
        firstDownloadConfirmed: Boolean,
        firstDownloadDeferred: Boolean,
        userRequestedNow: Boolean,
        meteredAllowedOnce: Boolean = false,
    ): GateVerdict {
        if (connection == ConnectionKind.NONE) {
            return GateVerdict.NO_CONNECTION
        }
        if (!allows(connection, settings, meteredAllowedOnce)) {
            return GateVerdict.WAIT_FOR_UNMETERED
        }
        if (isFirstBuild && !firstDownloadConfirmed) {
            if (firstDownloadDeferred && !userRequestedNow) {
                return GateVerdict.DEFERRED
            }
            return GateVerdict.ASK_FIRST_DOWNLOAD
        }
        return GateVerdict.PROCEED
    }

    fun isFirstBuild(store: CardStore): Boolean {
        return store.meta("languages") == null
    }

    fun decide(store: CardStore, connection: ConnectionKind, settings: DataUpdateSettings, userRequestedNow: Boolean, meteredAllowedOnce: Boolean = false): GateVerdict {
        return decide(
            connection,
            settings,
            isFirstBuild(store),
            store.meta(CONFIRMED_KEY) != null,
            store.meta(DEFERRED_KEY) != null,
            userRequestedNow,
            meteredAllowedOnce,
        )
    }

    /** "Download now" in the first-download dialog. */
    fun confirmFirstDownload(store: CardStore) {
        store.setMeta(CONFIRMED_KEY, "yes")
    }

    /** "Later" in the first-download dialog: nothing starts by itself until the person asks. */
    fun deferFirstDownload(store: CardStore) {
        store.setMeta(DEFERRED_KEY, "yes")
    }
}

/** What the first-download warning can say before any file was downloaded. */
class FirstDownloadEstimate(val requests: Int, val minimumSeconds: Int)

object FirstDownloadEstimates {
    /**
     * Requests of a first build: version, cardinfo, overlays, revision, names, set list, set files, and the Konami IDs that no card reaches.
     * The duration is the pacing alone (real time is longer: the servers' answers take time). setFileCount: 4,392 on the Desktop (12/12/2026).
     */
    fun estimate(config: CardDataConfig, requestsPerSecond: Double, setFileCount: Int = 4392, konamiRequests: Int = 40): FirstDownloadEstimate {
        val requests = 1 + 1 + config.overlays.size + 1 + config.languages.size + 1 + setFileCount + konamiRequests
        return FirstDownloadEstimate(requests, Math.ceil(requests / requestsPerSecond).toInt())
    }
}
