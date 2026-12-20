package io.github.j0celyn22.potofgreedmanager

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import io.github.j0celyn22.potofgreedmanager.display.BoxHitTest
import io.github.j0celyn22.potofgreedmanager.display.DisplaySettings
import io.github.j0celyn22.potofgreedmanager.display.IdentifiedCards
import io.github.j0celyn22.potofgreedmanager.scan.CardLabel
import io.github.j0celyn22.potofgreedmanager.display.ResultSession
import io.github.j0celyn22.potofgreedmanager.display.SessionState
import io.github.j0celyn22.potofgreedmanager.display.UnrecognisableCards
import io.github.j0celyn22.potofgreedmanager.carddata.source.GateVerdict
import io.github.j0celyn22.potofgreedmanager.pipeline.CardPipeline
import io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage
import io.github.j0celyn22.potofgreedmanager.scan.BenchmarkRunner
import io.github.j0celyn22.potofgreedmanager.scan.BenchmarkStep
import io.github.j0celyn22.potofgreedmanager.scan.FrameOutcome
import io.github.j0celyn22.potofgreedmanager.scan.Measurements
import io.github.j0celyn22.potofgreedmanager.scan.ScanEngine
import io.github.j0celyn22.potofgreedmanager.scan.ScanMode
import io.github.j0celyn22.potofgreedmanager.wanted.DetailedAttacher
import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import java.io.BufferedWriter
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** What the camera is bound with. The normal screen uses the defaults; the battery benchmark changes them. */
data class CameraSettings(
    val bindAnalysis: Boolean = true,
    val capFrameRate: Boolean = true,
    val analysisWidth: Int = 1280,
    val analysisHeight: Int = 960,
)

data class ScannerUiState(
    val status: String = "loading models...",
    val modelsReady: Boolean = false,
    val active: Boolean = false,
    val mode: ScanMode = ScanMode.LIVE,
    val outcome: FrameOutcome? = null,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val frameMillis: Long = 0,
    val modelMillis: Long = 0,
    val conversionMillis: Long = 0,
    val detectorRuns: Int = 0,
    val classifierCalls: Int = 0,
    val batteryText: String = "",
    val cameraSettings: CameraSettings = CameraSettings(),
    val benchmarkRunning: Boolean = false,
    val benchmarkText: String = "",
    val wantedList: WantedList? = null,
    val validation: ValidationState = ValidationState.EMPTY,
    val wantedMessage: String = "no OuicheList imported",
    val cardPack: CardPack? = null,
    val packMessage: String = "no card data yet",
    /** An update of the card data is running (Settings shows "Updating..." and a Cancel button). */
    val cardDataBusy: Boolean = false,
    /** A question for the person before card data is downloaded (first download, mobile data). */
    val cardDataPrompt: CardDataPrompt? = null,
    val allowMeteredData: Boolean = false,
    /** What the result sheet is about (last identified card, tapped card, chosen line). */
    val session: SessionState = SessionState(),
    val displaySettings: DisplaySettings = DisplaySettings(),
    /** A short message for the top of the screen (import started / done / failed); the screen clears it after a few seconds. */
    val notice: String = "",
)

/**
 * One CSV line per analysed frame (scene check numbers, calm flag...), plus "# ..." event lines (screen on/off, toggle,
 * mode). Overwritten at every app launch, stops after about 2 MB. For tuning the thresholds offline from real recordings.
 */
private class SceneLog(file: File) {
    private val writer: BufferedWriter? = try {
        file.bufferedWriter().also {
            it.write("t_ms,mean_luma,changed_blocks,max_block_change,above6,above10,above15,above20,above25,above30,above40,above60,scene_changed,calm,analyzed,tracks,frame_ms\n")
        }
    } catch (error: Exception) {
        null
    }
    private var written = 0L
    private var lines = 0

    @Synchronized
    fun frame(nowMillis: Long, outcome: FrameOutcome, frameMillis: Long) {
        val profile = if (outcome.changeProfile.isEmpty()) "0,0,0,0,0,0,0,0" else outcome.changeProfile.joinToString(",")
        write("$nowMillis,${"%.1f".format(Locale.ROOT, outcome.meanLuma)},${outcome.changedBlocks},${"%.1f".format(Locale.ROOT, outcome.maxBlockChange)},$profile," +
            "${if (outcome.sceneChanged) 1 else 0},${if (outcome.calm) 1 else 0},${if (outcome.analyzed) 1 else 0},${outcome.tracks.size},$frameMillis\n")
    }

    @Synchronized
    fun event(nowMillis: Long, text: String) {
        write("# $nowMillis $text\n")
        writer?.flush()
    }

    private fun write(line: String) {
        if (writer == null || written > 2_000_000) {
            return
        }
        writer.write(line)
        written += line.length
        if (++lines % 50 == 0) {
            writer.flush()
        }
    }
}

/**
 * Glue between CameraX frames and the pure Kotlin ScanEngine. Frames are analysed one at a time on a single thread
 * (CameraX keeps only the latest frame while we are busy). Models and labels.json are read from the app's files
 * folders (see README): ygo_yolo.onnx, classifier_int8.onnx, labels.json.
 */
class ScannerController(private val context: Context) {
    private val preferences = context.getSharedPreferences("scanner", Context.MODE_PRIVATE)
    private val cardData = CardDataService(context)
    private val wantedStore = WantedListStore(context) { cardData.resolver() }
    private var updateRunning = false

    @Volatile
    private var cancelRequested = false
    private val validationSaveExecutor = Executors.newSingleThreadExecutor()

    /** The artwork matcher runs here, once per identified track of a card with several artworks (`[S4-108]`), never on the analysis thread. */
    private val artworkExecutor = Executors.newSingleThreadExecutor()

    /** Track ids whose artwork was already handled (analysis thread only). */
    private val artworkHandledTracks = HashSet<Int>()
    private val engineLock = Any()
    private var engine: ScanEngine? = null
    private var models: OnnxModels? = null

    @Volatile
    var labels: List<String> = emptyList()
        private set

    private val mutableState = MutableStateFlow(
        ScannerUiState(
            active = preferences.getBoolean(KEY_ACTIVE, false),
            mode = ScanMode.LIVE,
            displaySettings = DisplaySettings(
                primaryLanguage = preferences.getString(KEY_LANGUAGE_PRIMARY, "fr") ?: "fr",
                secondaryLanguage = (preferences.getString(KEY_LANGUAGE_SECONDARY, "en") ?: "en").ifEmpty { null },
            ),
        ).withStoredWantedList(),
    )
    val state: StateFlow<ScannerUiState> = mutableState

    val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    val analyzer = ImageAnalysis.Analyzer { imageProxy -> analyze(imageProxy) }

    @Volatile
    private var framesProcessed = 0

    @Volatile
    private var frameMillisSum = 0L

    @Volatile
    private var foreground = true

    private val sceneLog = SceneLog(File(context.getExternalFilesDir(null), "scene_log.csv"))

    @Volatile
    private var framesDelivered = 0

    @Volatile
    private var calmFrames = 0

    @Volatile
    private var changedFrames = 0

    /** Set by the camera binding: supported frame rate ranges and the chosen one (written in the benchmark file). */
    @Volatile
    var cameraNote = ""

    @Volatile
    private var benchmarkCancelled = false

    private var sessionStartMillis = 0L
    private var sessionStartCharge = 0L

    fun loadModels() {
        Thread {
            try {
                val directories = listOfNotNull(context.getExternalFilesDir(null), context.filesDir)
                fun find(name: String): File {
                    return directories.map { File(it, name) }.firstOrNull { it.isFile }
                        ?: error("$name not found in ${directories.joinToString { it.absolutePath }}")
                }
                val loadedLabels = JSONArray(find("labels.json").readText()).let { array ->
                    List(array.length()) { array.getString(it) }
                }
                val loadedModels = OnnxModels(find("ygo_yolo.onnx"), find("classifier_int8.onnx"))
                val newEngine = ScanEngine(CardPipeline(loadedModels.detector, loadedModels.classifier))
                newEngine.setMode(mutableState.value.mode)
                synchronized(engineLock) {
                    models = loadedModels
                    engine = newEngine
                }
                labels = loadedLabels
                mutableState.update { it.copy(modelsReady = true, status = "ready, ${loadedLabels.size} labels") }
                if (mutableState.value.active) {
                    startSession()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "model loading failed", error)
                mutableState.update { it.copy(status = "FAILED: ${error.message}") }
            }
        }.start()
    }

    /**
     * Opens the stored card data (no network) on a background thread, reads the stored list again with it (print codes and image ids of the compact
     * file need it), starts fetching the images of the list, then asks for an update (the gate decides: Wi-Fi rule, first-download question).
     */
    fun loadCardData() {
        mutableState.update { it.copy(allowMeteredData = cardData.allowMeteredData) }
        Thread {
            try {
                val freed = cardData.removeLegacyPack()
                if (freed > 0) {
                    mutableState.update { it.copy(notice = "old card pack removed (${freed / 1_000_000} MB freed)") }
                }
                val pack = cardData.loadPack()
                if (pack != null) {
                    adoptCardPack(pack, "card data loaded")
                } else {
                    mutableState.update { it.copy(packMessage = "no card data yet") }
                }
            } catch (error: Throwable) {
                Log.e(TAG, "card data unusable", error)
                mutableState.update { it.copy(packMessage = "card data unusable: ${error.message}") }
            }
            requestCardDataUpdate(userRequested = false, meteredOnce = false)
        }.start()
    }

    /** New card data is in use: clear the decoded images, read the stored list again with the new resolver, fetch the images the list needs. */
    private fun adoptCardPack(pack: CardPack, verb: String) {
        CardImageCache.clear()
        val stored = wantedStore.load()
        mutableState.update {
            it.copy(
                cardPack = pack,
                packMessage = describePack(pack, verb),
                wantedList = stored?.list ?: it.wantedList,
                validation = stored?.validation ?: it.validation,
                wantedMessage = if (stored != null) describeList(stored.list, "loaded") else it.wantedMessage,
            )
        }
        (stored?.list ?: mutableState.value.wantedList)?.let { startImagePrefetch(it) }
    }

    private fun startImagePrefetch(list: WantedList) {
        Thread {
            try {
                cardData.prefetchImages(list) { cancelRequested }
                CardImageCache.clear()
            } catch (error: Throwable) {
                Log.e(TAG, "image download failed", error)
            }
        }.start()
    }

    /** The gate decides (docs/spec/mobile-card-database.md, section 8): run, ask the first-download question, wait for Wi-Fi, or nothing. */
    fun requestCardDataUpdate(userRequested: Boolean, meteredOnce: Boolean) {
        synchronized(this) {
            if (updateRunning) {
                return
            }
        }
        Thread {
            try {
                when (cardData.verdict(userRequested, meteredOnce)) {
                    GateVerdict.PROCEED -> runCardDataUpdate(meteredOnce)
                    GateVerdict.ASK_FIRST_DOWNLOAD -> mutableState.update { it.copy(cardDataPrompt = CardDataPrompt.FirstDownload(cardData.firstDownloadText())) }
                    GateVerdict.DEFERRED -> mutableState.update { it.copy(packMessage = "card database postponed: Settings > Update now") }
                    GateVerdict.WAIT_FOR_UNMETERED -> {
                        if (userRequested) {
                            mutableState.update { it.copy(cardDataPrompt = CardDataPrompt.MobileDataBlocked("Only mobile data is available. Card data is downloaded on Wi-Fi unless you allow mobile data in Settings.")) }
                        } else {
                            mutableState.update { it.copy(packMessage = "card data update waits for Wi-Fi") }
                        }
                    }
                    GateVerdict.NO_CONNECTION -> mutableState.update { it.copy(packMessage = if (it.cardPack == null) "no card data yet, no connection" else it.packMessage) }
                }
            } catch (error: Throwable) {
                Log.e(TAG, "card data update failed", error)
                mutableState.update { it.copy(packMessage = "card data update FAILED: ${error.message}", cardDataBusy = false) }
            }
        }.start()
    }

    private fun runCardDataUpdate(meteredOnce: Boolean) {
        synchronized(this) {
            if (updateRunning) {
                return
            }
            updateRunning = true
        }
        cancelRequested = false
        mutableState.update { it.copy(cardDataBusy = true, cardDataPrompt = null) }
        try {
            val report = cardData.runUpdate(
                meteredOnce,
                { cancelRequested },
                { text -> mutableState.update { state -> state.copy(packMessage = text) } },
                { pack -> adoptCardPack(pack, "card data updated") },
            )
            val message = cardData.describe(report)
            mutableState.update { it.copy(packMessage = message, notice = if (report.cardInfoDownloaded || report.indexBuilt) "card data updated" else it.notice) }
        } finally {
            synchronized(this) {
                updateRunning = false
            }
            mutableState.update { it.copy(cardDataBusy = false) }
        }
    }

    /** "Download now" in the first-download question. */
    fun confirmFirstDownload() {
        Thread {
            cardData.confirmFirstDownload()
            requestCardDataUpdate(userRequested = true, meteredOnce = false)
        }.start()
        mutableState.update { it.copy(cardDataPrompt = null) }
    }

    /** "Later": nothing starts by itself until the person presses "Update now". */
    fun deferFirstDownload() {
        Thread { cardData.deferFirstDownload() }.start()
        mutableState.update { it.copy(cardDataPrompt = null, packMessage = "card database postponed: Settings > Update now") }
    }

    fun useMobileDataOnce() {
        mutableState.update { it.copy(cardDataPrompt = null) }
        requestCardDataUpdate(userRequested = true, meteredOnce = true)
    }

    fun dismissCardDataPrompt() {
        mutableState.update { it.copy(cardDataPrompt = null) }
    }

    fun cancelCardDataUpdate() {
        cancelRequested = true
    }

    fun setAllowMeteredData(allowed: Boolean) {
        cardData.allowMeteredData = allowed
        mutableState.update { it.copy(allowMeteredData = allowed) }
    }

    private fun importNotice(list: WantedList): String {
        val notice = StringBuilder("OuicheList imported: ${list.entries.size} entries")
        val unrecognisable = UnrecognisableCards.find(list, labels).size
        if (unrecognisable > 0) {
            notice.append("; $unrecognisable wanted cards cannot be recognised by the scanner (see Settings)")
        }
        if (DetailedAttacher.DIFFERENT_SAVES_NOTE in list.notes) {
            notice.append("; ").append(DetailedAttacher.DIFFERENT_SAVES_NOTE)
        }
        return notice.toString()
    }

    private fun describePack(pack: CardPack, verb: String): String {
        val database = pack.database
        return "$verb: ${database.cardCount} cards, languages ${database.languages.joinToString(",")}"
    }

    /** A warning about the list and the card data, or null (the pack-version check is gone: both sides now read the same public files). */
    fun compatibilityWarning(state: ScannerUiState): String? {
        return null
    }

    fun clearNotice() {
        mutableState.update { it.copy(notice = "") }
    }

    /** The user tapped the camera view at this point (frame pixels): the sheet shows the identified card there, if any. */
    fun selectTrackAt(frameX: Float, frameY: Float) {
        val identified = IdentifiedCards.from(mutableState.value.outcome, labels, mutableState.value.cardPack?.database)
        val trackId = BoxHitTest.trackAt(identified, frameX, frameY) ?: return
        mutableState.update { it.copy(session = ResultSession.selectTrack(it.session, trackId, identified)) }
    }

    /** A tap on an artwork of the sheet's row: the artwork on the table is this one (1-based); the line is chosen again for it. */
    fun selectArtwork(number: Int) {
        mutableState.update { it.copy(session = ResultSession.selectArtwork(it.session, number)) }
    }

    /**
     * For every newly accepted track whose card has several artworks, all on the phone: runs the artwork matcher once, off the analysis thread, and gives the
     * result to the session. A card whose images are not all held yet is looked at again on a later frame (nothing is downloaded for it).
     */
    private fun requestArtworkGuesses(outcome: FrameOutcome, currentLabels: List<String>) {
        val pack = mutableState.value.cardPack ?: return
        if (artworkHandledTracks.size > MAX_HANDLED_TRACKS) {
            artworkHandledTracks.clear()
        }
        for (track in outcome.tracks) {
            val identification = track.identification ?: continue
            val upright = identification.upright
            if (!identification.accepted || upright == null || artworkHandledTracks.contains(track.id)) {
                continue
            }
            val label = currentLabels.getOrNull(identification.top[0].labelIndex) ?: continue
            val passcode = IdentifiedCards.mainPasscode(CardLabel.parse(label).passcode, pack.database)
            val imageIds = pack.database.artworkImageIds(passcode)
            if (imageIds.size < 2) {
                artworkHandledTracks.add(track.id)
                continue
            }
            val guesser = ArtworkGuesser(pack.images)
            if (!guesser.canGuess(imageIds)) {
                continue
            }
            artworkHandledTracks.add(track.id)
            val trackId = track.id
            artworkExecutor.execute {
                try {
                    val guess = guesser.guess(upright, imageIds)
                    if (guess != null) {
                        mutableState.update { it.copy(session = ResultSession.withGuess(it.session, trackId, guess)) }
                    }
                } catch (error: Throwable) {
                    Log.e(TAG, "artwork guess failed", error)
                }
            }
        }
    }

    /** The arrows / swipe of the sheet: shows this wanted line. */
    fun selectEntry(entryIndex: Int) {
        mutableState.update { it.copy(session = ResultSession.selectEntry(it.session, entryIndex)) }
    }

    fun setLanguages(primary: String, secondary: String?) {
        preferences.edit().putString(KEY_LANGUAGE_PRIMARY, primary).putString(KEY_LANGUAGE_SECONDARY, secondary ?: "").apply()
        mutableState.update { it.copy(displaySettings = DisplaySettings(primary, secondary)) }
    }

    /** Reads and checks the picked files on a background thread; a bad file leaves the current list untouched. */
    fun importWantedList(uris: List<Uri>) {
        mutableState.update { it.copy(wantedMessage = "importing...", notice = "importing the OuicheList...") }
        Thread {
            try {
                val imported = wantedStore.import(uris)
                startImagePrefetch(imported.list)
                mutableState.update {
                    it.copy(
                        wantedList = imported.list,
                        validation = imported.validation,
                        wantedMessage = describeList(imported.list, "imported"),
                        notice = importNotice(imported.list),
                    )
                }
            } catch (error: Throwable) {
                Log.e(TAG, "OuicheList import failed", error)
                val message = "import FAILED: ${error.message} (previous list kept)"
                mutableState.update { it.copy(wantedMessage = message, notice = message) }
            }
        }.start()
    }

    /** Counts one more copy of the entry as bought. The new counts are saved in order on a background thread. */
    @Synchronized
    fun validateEntry(entryIndex: Int) {
        val current = mutableState.value
        val entry = current.wantedList?.entries?.firstOrNull { it.index == entryIndex } ?: return
        val updated = current.validation.withValidated(entry) ?: return
        mutableState.update { it.copy(validation = updated) }
        validationSaveExecutor.execute { wantedStore.saveValidation(updated) }
    }

    private fun ScannerUiState.withStoredWantedList(): ScannerUiState {
        val stored = wantedStore.load() ?: return this
        return copy(wantedList = stored.list, validation = stored.validation, wantedMessage = describeList(stored.list, "loaded"))
    }

    private fun describeList(list: WantedList, verb: String): String {
        val message = StringBuilder("OuicheList $verb: ${list.entries.size} entries, ${list.totalCopies()} copies, exported ${list.exportedAt}")
        if (list.skippedEntries > 0) {
            message.append(", ${list.skippedEntries} invalid entries ignored")
        }
        if (list.hasDetails) {
            message.append(", with details")
        }
        for (note in list.notes) {
            message.append(", WARNING: ").append(note)
        }
        if (list.unresolved.isNotEmpty() || list.problems.isNotEmpty()) {
            message.append(", WARNING: ${list.unresolvedCopies()} copies on ${list.unresolved.size} lines have no usable card code and ${list.problems.size} lines cannot be read (see Settings)")
        }
        return message.toString()
    }

    /**
     * Called when the app goes to / comes back from the background (screen off, phone locked, another app in front).
     * CameraX itself closes the camera when the activity stops and reopens it when it starts again; this flag also makes
     * sure no late frame is analysed, forgets the scene and the tracks, and writes the event to the scene log.
     */
    fun onForeground(isForeground: Boolean) {
        foreground = isForeground
        synchronized(engineLock) { engine?.reset() }
        sceneLog.event(SystemClock.elapsedRealtime(), if (isForeground) "app in foreground (camera reopens if the toggle is on)" else "app in background / screen off (camera closes)")
        if (!isForeground) {
            Thread { cardData.persistNegatives() }.start()
        }
    }

    fun setActive(active: Boolean) {
        sceneLog.event(SystemClock.elapsedRealtime(), "toggle active=$active")
        preferences.edit().putBoolean(KEY_ACTIVE, active).apply()
        synchronized(engineLock) { engine?.reset() }
        mutableState.update { it.copy(active = active, outcome = null, session = ResultSession.onFrame(it.session, emptyList(), null, 0, 0)) }
        if (active) {
            startSession()
        } else {
            Log.i(TAG, "session ended: ${batterySummary()}")
        }
    }

    fun setMode(mode: ScanMode) {
        sceneLog.event(SystemClock.elapsedRealtime(), "mode=$mode")
        preferences.edit().putString(KEY_MODE, mode.name).apply()
        synchronized(engineLock) { engine?.setMode(mode) }
        mutableState.update { it.copy(mode = mode, outcome = null, session = ResultSession.onFrame(it.session, emptyList(), null, 0, 0)) }
    }

    fun requestScan() {
        synchronized(engineLock) { engine?.requestScan(SystemClock.elapsedRealtime()) }
    }

    private fun analyze(imageProxy: ImageProxy) {
        try {
            val currentEngine = engine
            if (currentEngine == null || !mutableState.value.active || !foreground) {
                return
            }
            framesDelivered++
            if (!synchronized(engineLock) { currentEngine.wantsFrames() }) {
                return
            }
            val plane = imageProxy.planes[0]
            val source = RgbaPixelSource(plane.buffer, imageProxy.width, imageProxy.height, plane.rowStride)
            val start = SystemClock.elapsedRealtime()
            var conversionMillis = 0L
            var detectorRuns = 0
            var classifierCalls = 0
            val outcome = synchronized(engineLock) {
                val result = currentEngine.processFrame(
                    source,
                    {
                        val conversionStart = SystemClock.elapsedRealtime()
                        val converted = toRgbImage(imageProxy)
                        conversionMillis = SystemClock.elapsedRealtime() - conversionStart
                        converted
                    },
                    start,
                )
                detectorRuns = currentEngine.detectorRuns
                classifierCalls = currentEngine.classifierCalls
                result
            }
            // frame time = everything done for this frame (scene check, conversion, detector, classifier); only for frames where the detector ran
            val frameMillis = SystemClock.elapsedRealtime() - start
            if (outcome.analyzed) {
                framesProcessed++
                frameMillisSum += frameMillis
            }
            sceneLog.frame(start, outcome, frameMillis)
            if (outcome.calm) {
                calmFrames++
            }
            if (outcome.sceneChanged) {
                changedFrames++
            }
            val modelMillis = models?.detectorMillis ?: 0L
            val currentLabels = labels
            val identified = IdentifiedCards.from(outcome, currentLabels, mutableState.value.cardPack?.database)
            val unsure = IdentifiedCards.unsureCandidate(outcome, currentLabels)
            mutableState.update {
                it.copy(
                    session = ResultSession.onFrame(it.session, identified, unsure, imageProxy.width, imageProxy.height),
                    outcome = outcome, frameWidth = imageProxy.width, frameHeight = imageProxy.height,
                    frameMillis = if (outcome.analyzed) frameMillis else it.frameMillis,
                    modelMillis = if (outcome.analyzed) modelMillis else it.modelMillis,
                    conversionMillis = if (outcome.analyzed) conversionMillis else it.conversionMillis,
                    detectorRuns = detectorRuns, classifierCalls = classifierCalls, batteryText = batterySummary(),
                )
            }
            requestArtworkGuesses(outcome, currentLabels)
        } catch (error: Throwable) {
            Log.e(TAG, "frame analysis failed", error)
            mutableState.update { it.copy(status = "FAILED: ${error.message}") }
        } finally {
            imageProxy.close()
        }
    }

    /** Needs ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888 and output image rotation enabled (upright frames). */
    private fun toRgbImage(imageProxy: ImageProxy): RgbImage {
        val plane = imageProxy.planes[0]
        plane.buffer.rewind()
        val bytes = ByteArray(plane.buffer.remaining())
        plane.buffer.get(bytes)
        return RgbImage.fromRgba(bytes, imageProxy.width, imageProxy.height, plane.rowStride)
    }

    /**
     * Battery benchmark: runs BENCHMARK_STEPS one after the other (STEP_MINUTES each), switching the camera settings
     * itself, then writes the table to battery_benchmark.txt in the app's files folder and to Logcat. Needs the cable
     * unplugged. Leaves the app in the state it was in before.
     */
    fun startBenchmark() {
        if (!mutableState.value.modelsReady || mutableState.value.benchmarkRunning) {
            return
        }
        if (isPlugged()) {
            mutableState.update { it.copy(benchmarkText = "unplug the USB cable and the charger first") }
            return
        }
        benchmarkCancelled = false
        val previous = mutableState.value
        mutableState.update { it.copy(benchmarkRunning = true, benchmarkText = "starting...") }
        Thread {
            val runner = BenchmarkRunner(BENCHMARK_STEPS, STEP_MINUTES * 60_000L, SETTLE_SECONDS * 1000L)
            runner.start(SystemClock.elapsedRealtime())
            applyStep(runner.currentStep!!)
            while (!runner.finished && !benchmarkCancelled) {
                Thread.sleep(1000)
                val now = SystemClock.elapsedRealtime()
                if (runner.update(now, measurements()) && !runner.finished) {
                    applyStep(runner.currentStep!!)
                }
                val step = runner.currentStep
                val remainingSeconds = runner.remainingMillis(now) / 1000
                val header = if (step == null) "finished" else
                    "step ${runner.stepIndex + 1}/${runner.steps.size}: ${step.name} (total remaining ${remainingSeconds / 60} min ${remainingSeconds % 60} s)"
                mutableState.update { it.copy(benchmarkText = header + "\n" + runner.report()) }
            }
            val report = runner.report()
            File(context.getExternalFilesDir(null), "battery_benchmark.txt")
                .appendText(
                    "=== ${java.util.Date()} (steps of $STEP_MINUTES min, first $SETTLE_SECONDS s not measured)\n" +
                        "camera: $cameraNote | analysis frame ${mutableState.value.frameWidth}x${mutableState.value.frameHeight}\n$report\n",
                )
            Log.i(TAG, "benchmark report:\n$report")
            synchronized(engineLock) {
                engine?.setMode(previous.mode)
                engine?.adaptiveRate = true
            }
            mutableState.update {
                it.copy(
                    active = previous.active, mode = previous.mode, cameraSettings = previous.cameraSettings, outcome = null,
                    benchmarkRunning = false, benchmarkText = (if (benchmarkCancelled) "cancelled\n" else "done\n") + report,
                )
            }
        }.start()
    }

    fun stopBenchmark() {
        benchmarkCancelled = true
    }

    private fun applyStep(step: BenchmarkStep) {
        sceneLog.event(SystemClock.elapsedRealtime(), "benchmark step: ${step.name}")
        synchronized(engineLock) {
            engine?.setMode(step.mode)
            engine?.adaptiveRate = step.adaptive
        }
        mutableState.update {
            it.copy(
                active = step.cameraOn, mode = step.mode, outcome = null,
                cameraSettings = CameraSettings(step.bindAnalysis, step.capFrameRate, step.analysisWidth, step.analysisHeight),
            )
        }
    }

    private fun batteryIntent(): Intent? {
        return context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    private fun isPlugged(): Boolean {
        return (batteryIntent()?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    private fun measurements(): Measurements {
        val temperature = (batteryIntent()?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val runs = synchronized(engineLock) { engine?.detectorRuns ?: 0 }
        return Measurements(chargeCounter(), temperature, runs, framesProcessed, frameMillisSum, framesDelivered, calmFrames, changedFrames)
    }

    private fun startSession() {
        sessionStartMillis = SystemClock.elapsedRealtime()
        sessionStartCharge = chargeCounter()
    }

    private fun chargeCounter(): Long {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
    }

    /** Charge counter drain since the toggle was switched on (uAh, 1 mAh steps on this phone: coarse). */
    private fun batterySummary(): String {
        val minutes = (SystemClock.elapsedRealtime() - sessionStartMillis) / 60_000.0
        val drainMicroAmpHours = sessionStartCharge - chargeCounter()
        return "session %.1f min, drain %d uAh".format(minutes, drainMicroAmpHours)
    }

    private companion object {
        const val TAG = "SCANNER"
        const val KEY_ACTIVE = "active"
        const val KEY_MODE = "mode"
        const val KEY_LANGUAGE_PRIMARY = "language_primary"
        const val KEY_LANGUAGE_SECONDARY = "language_secondary"
        const val STEP_MINUTES = 3
        const val MAX_HANDLED_TRACKS = 200
        const val SETTLE_SECONDS = 10

        /** Put ONE card in front of the camera (phone on a stand) before starting; the LIVE steps need it. */
        val BENCHMARK_STEPS = listOf(
            BenchmarkStep("1 screen only", false, false, true, 1280, 960, ScanMode.LIVE),
            BenchmarkStep("2 camera+preview 15 fps, no analysis", true, false, true, 1280, 960, ScanMode.LIVE),
            BenchmarkStep("3 + analysis frames delivered, engine idle", true, true, true, 1280, 960, ScanMode.SCAN),
            BenchmarkStep("4 LIVE full rate, still card", true, true, true, 1280, 960, ScanMode.LIVE, adaptive = false),
            BenchmarkStep("5 LIVE adaptive rate, still card", true, true, true, 1280, 960, ScanMode.LIVE, adaptive = true),
            BenchmarkStep("6 screen only (drift check)", false, false, true, 1280, 960, ScanMode.LIVE),
        )
    }
}
