package io.github.j0celyn22.potofgreedmanager.scan

import io.github.j0celyn22.potofgreedmanager.pipeline.CardPipeline
import io.github.j0celyn22.potofgreedmanager.pipeline.DetectedCard
import io.github.j0celyn22.potofgreedmanager.pipeline.Identification
import io.github.j0celyn22.potofgreedmanager.pipeline.PixelSource
import io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage

enum class ScanMode { LIVE, SCAN }

enum class ScanPhase { LIVE, SCAN_IDLE, SCAN_RUNNING, SCAN_DONE, SCAN_TIMED_OUT }

class TrackSnapshot(val id: Int, val card: DetectedCard, val identification: Identification?)

/**
 * analyzed = the detector ran on this frame. keepScreenAwake = the app should ask Android to keep the screen on
 * (analysis is running and the scene is alive); false lets the normal screen timeout (which also stops the camera) happen.
 * calm = LIVE slowed the detector down (nothing changed, every card settled). changedBlocks / maxBlockChange: the scene check.
 */
class FrameOutcome(
    val phase: ScanPhase,
    val analyzed: Boolean,
    val tracks: List<TrackSnapshot>,
    val keepScreenAwake: Boolean,
    val calm: Boolean = false,
    val changedBlocks: Int = 0,
    val maxBlockChange: Float = 0f,
    val sceneChanged: Boolean = false,
    val meanLuma: Float = 0f,
    val changeProfile: IntArray = IntArray(0),
    /** The frame is darker than ScanSettings.darkLuma: the detector is OFF (stronger than calm). */
    val dark: Boolean = false,
)

private class Track(val id: Int, var card: DetectedCard, nowMillis: Long) {
    var identification: Identification? = null
    var lastSeenMillis = nowMillis
    var seenFrames = 1
    var missedDetections = 0
    var centerX = 0f
    var centerY = 0f
    var size = 0f
    var movedSincePreviousFrame = 0f
    var lastClassifiedMillis = NEVER
    var attempts = 0
    var classifiedCenterX = 0f
    var classifiedCenterY = 0f

    init {
        place(card)
    }

    private fun place(newCard: DetectedCard) {
        card = newCard
        centerX = newCard.box.centerX
        centerY = newCard.box.centerY
        size = maxOf(newCard.box.width, newCard.box.height)
    }

    fun update(newCard: DetectedCard, nowMillis: Long) {
        val previousX = centerX
        val previousY = centerY
        place(newCard)
        movedSincePreviousFrame = Math.hypot((centerX - previousX).toDouble(), (centerY - previousY).toDouble()).toFloat()
        lastSeenMillis = nowMillis
        missedDetections = 0
        seenFrames++
    }

    fun distanceTo(newCard: DetectedCard): Float {
        return Math.hypot((newCard.box.centerX - centerX).toDouble(), (newCard.box.centerY - centerY).toDouble()).toFloat()
    }

    fun movedSinceClassification(): Float {
        return Math.hypot((centerX - classifiedCenterX).toDouble(), (centerY - classifiedCenterY).toDouble()).toFloat()
    }

    companion object {
        const val NEVER = Long.MIN_VALUE
    }
}

/**
 * Decides, frame by frame, what the pipeline runs. Pure Kotlin: time comes in as a parameter, nothing from Android.
 *
 * Rule: we never try to prove that "nothing moves" (a phone in the hand always moves); we only look for "nothing NEW".
 * Whenever in doubt the detector runs at full rate; only a clearly calm scene saves battery.
 *
 * LIVE: the detector runs on every frame, except when calm (no scene change for calmAfterMillis and every card settled
 * = identified, or given up after maxAttempts): then once per calmDetectionIntervalMillis. A scene change or a new
 * card brings the full rate back at once. Per detector run the cards that are due are classified in turn within
 * classifyBudgetMillis (at least one), only when their detection is stable and (never classified | moved a lot since |
 * below the threshold, retried every retryMillis up to maxAttempts).
 * SCAN: nothing runs until requestScan(); then it runs at full rate until a card is accepted (or the timeout), then stops
 * and keeps the result.
 * Matching of detections to tracks = nearest centre, as in 7_live_webcam.py (a preview-grade design).
 */
class ScanEngine(
    private val pipeline: CardPipeline,
    private val settings: ScanSettings = ScanSettings(),
    /** Real elapsed time in milliseconds, only used to spend the classification budget (a parameter for the tests). */
    private val budgetClock: () -> Long = { System.nanoTime() / NANOSECONDS_PER_MILLISECOND },
) {
    var mode = ScanMode.LIVE
        private set

    /** Slow the detector down when calm (LIVE). Switch off to measure the full-rate cost. */
    var adaptiveRate = true
    /** Track ids that want newer crops of their (identified) card, set by the app while their artwork is still being refined. */
    @Volatile
    var recropTrackIds: Set<Int> = emptySet()

    /** Frames where identified cards were cropped again for the artwork matcher. */
    var recrops = 0
    private var lastRecropMillis = Long.MIN_VALUE

    var detectorRuns = 0
        private set
    var classifierCalls = 0
        private set

    /** Frames where the retries reused the positions of the last detection (no detector run). */
    var reusedDetections = 0
        private set

    private val scene = SceneAnalyzer(settings.blockChangeThreshold)
    private val tracks = ArrayList<Track>()
    private var nextTrackId = 1
    private var lastActivityMillis = Long.MIN_VALUE
    private var lastChangeMillis = Long.MIN_VALUE
    private var lastDetectionMillis = Long.MIN_VALUE
    private var wasDark = false
    private var scanPhase = ScanPhase.SCAN_IDLE
    private var scanDeadlineMillis = 0L
    private var heldTracks: List<TrackSnapshot> = emptyList()
    private var latestTracks: List<TrackSnapshot> = emptyList()

    fun setMode(newMode: ScanMode) {
        mode = newMode
        reset()
    }

    /** Forget tracks and scene history (camera toggled, mode changed...). */
    fun reset() {
        tracks.clear()
        scene.reset()
        lastActivityMillis = Long.MIN_VALUE
        lastChangeMillis = Long.MIN_VALUE
        lastDetectionMillis = Long.MIN_VALUE
        lastRecropMillis = Long.MIN_VALUE
        wasDark = false
        scanPhase = ScanPhase.SCAN_IDLE
        heldTracks = emptyList()
        latestTracks = emptyList()
    }

    /** SCAN mode: start one scan (the Scan button). */
    fun requestScan(nowMillis: Long) {
        if (mode != ScanMode.SCAN) {
            return
        }
        reset()
        scanPhase = ScanPhase.SCAN_RUNNING
        scanDeadlineMillis = nowMillis + settings.scanTimeoutMillis
    }

    /** False when processFrame would do nothing (SCAN idle, done or timed out): the caller can skip looking at the frame. */
    fun wantsFrames(): Boolean {
        return mode == ScanMode.LIVE || scanPhase == ScanPhase.SCAN_RUNNING
    }

    fun processFrame(image: RgbImage, nowMillis: Long): FrameOutcome {
        return processFrame(image, { image }, nowMillis)
    }

    /**
     * source = cheap brightness access to the frame (read on every frame); toImage = full conversion, called only
     * when the detector actually runs on this frame.
     */
    fun processFrame(source: PixelSource, toImage: () -> RgbImage, nowMillis: Long): FrameOutcome {
        if (mode == ScanMode.SCAN) {
            if (scanPhase == ScanPhase.SCAN_RUNNING && nowMillis >= scanDeadlineMillis) {
                scanPhase = ScanPhase.SCAN_TIMED_OUT
                heldTracks = latestTracks
            }
            if (scanPhase != ScanPhase.SCAN_RUNNING) {
                return FrameOutcome(scanPhase, false, heldTracks, false)
            }
        }
        val phase = if (mode == ScanMode.SCAN) ScanPhase.SCAN_RUNNING else ScanPhase.LIVE

        val reading = scene.read(source)
        val changed = reading.changedBlocks >= settings.minChangedBlocks
        if (lastActivityMillis == Long.MIN_VALUE || changed) {
            lastActivityMillis = nowMillis
            lastChangeMillis = nowMillis
        }
        val dark = if (wasDark) reading.meanLuma < settings.darkExitLuma else reading.meanLuma < settings.darkLuma
        wasDark = dark
        if (dark) {
            tracks.clear()
            latestTracks = emptyList()
            // Leaving the dark is a scene change the brightness-normalised check cannot see: the first lit frames must run at full rate.
            lastChangeMillis = nowMillis
            lastDetectionMillis = Long.MIN_VALUE
            return FrameOutcome(phase, false, emptyList(), false, false, reading.changedBlocks, reading.maxBlockChange, changed, reading.meanLuma, reading.profile, dark = true)
        }

        val calmDelay = settings.calmAfterMillis + (if (tracks.isEmpty()) settings.emptySceneExtraDelayMillis else 0L)
        val calm = adaptiveRate && mode == ScanMode.LIVE &&
            nowMillis - lastChangeMillis >= calmDelay && tracks.all { isSettled(it) }
        // lastDetectionMillis == Long.MIN_VALUE means "never": subtracting it would overflow, so test it first.
        if (calm && lastDetectionMillis != Long.MIN_VALUE && nowMillis - lastDetectionMillis < settings.calmDetectionIntervalMillis) {
            if (!changed && recropIsDue(nowMillis) && recropWantedTracks(toImage(), nowMillis)) {
                latestTracks = latestTracks.map { snapshot -> tracks.firstOrNull { it.id == snapshot.id }?.let { TrackSnapshot(it.id, it.card, it.identification) } ?: snapshot }
            }
            return FrameOutcome(phase, false, latestTracks, isAwake(nowMillis), true, reading.changedBlocks, reading.maxBlockChange, changed, reading.meanLuma, reading.profile)
        }

        if (retriesCanReuseDetection(changed, nowMillis)) {
            return retryWithoutDetection(toImage, nowMillis, phase, reading, changed)
        }

        val image = toImage()
        val detections = pipeline.detectCards(image)
        detectorRuns++
        lastDetectionMillis = nowMillis
        updateTracks(detections, nowMillis)
        classifyDueTracks(image, nowMillis)
        if (recropIsDue(nowMillis)) {
            recropWantedTracks(image, nowMillis)
        }

        if (mode == ScanMode.SCAN && tracks.any { it.lastSeenMillis == nowMillis && it.identification?.accepted == true }) {
            scanPhase = ScanPhase.SCAN_DONE
            heldTracks = snapshots(nowMillis).filter { it.identification?.accepted == true }
            latestTracks = heldTracks
            return FrameOutcome(scanPhase, true, heldTracks, false)
        }
        latestTracks = snapshots(nowMillis)
        return FrameOutcome(phase, true, latestTracks, isAwake(nowMillis), false, reading.changedBlocks, reading.maxBlockChange, changed, reading.meanLuma, reading.profile)
    }

    /**
     * True when the only work left is to retry cards that did not match yet and nothing suggests that a card moved: the scene is still (not
     * changed on this frame nor for reuseAfterStillMillis), every card was seen by the last detection and classified at least once, and the
     * last detection is younger than reuseMaximumMillis.
     */
    private fun retriesCanReuseDetection(changed: Boolean, nowMillis: Long): Boolean {
        return adaptiveRate && mode == ScanMode.LIVE && !changed && tracks.isNotEmpty() &&
            lastDetectionMillis != Long.MIN_VALUE &&
            nowMillis - lastChangeMillis >= settings.reuseAfterStillMillis &&
            nowMillis - lastDetectionMillis < settings.reuseMaximumMillis &&
            tracks.all { it.missedDetections == 0 && (isSettled(it) || it.lastClassifiedMillis != Track.NEVER) }
    }

    /** One frame of retries on the positions of the last detection: no detector run; nothing is done until a retry is due. */
    private fun retryWithoutDetection(toImage: () -> RgbImage, nowMillis: Long, phase: ScanPhase, reading: SceneReading, changed: Boolean): FrameOutcome {
        // A card that is not stable yet (it jumped between the last two detector runs) cannot be tried before the next detector run
        val retryDue = tracks.any { !isSettled(it) && isStable(it) && needsClassification(it, nowMillis) }
        if (!retryDue) {
            return FrameOutcome(phase, false, latestTracks, isAwake(nowMillis), false, reading.changedBlocks, reading.maxBlockChange, changed, reading.meanLuma, reading.profile)
        }
        for (track in tracks) {
            track.lastSeenMillis = nowMillis
        }
        reusedDetections++
        classifyDueTracks(toImage(), nowMillis)
        latestTracks = snapshots(nowMillis)
        return FrameOutcome(phase, true, latestTracks, isAwake(nowMillis), false, reading.changedBlocks, reading.maxBlockChange, changed, reading.meanLuma, reading.profile)
    }

    private fun isAwake(nowMillis: Long): Boolean {
        return nowMillis - lastActivityMillis < settings.idleScreenTimeoutMillis
    }

    private fun updateTracks(detections: List<DetectedCard>, nowMillis: Long) {
        val used = HashSet<Int>()
        for (detection in detections) {
            var best: Track? = null
            var bestDistance = Float.MAX_VALUE
            for (track in tracks) {
                if (track.id in used) {
                    continue
                }
                val distance = track.distanceTo(detection)
                if (distance < bestDistance && distance < settings.matchDistanceFraction * maxOf(track.size, 1f)) {
                    best = track
                    bestDistance = distance
                }
            }
            if (best == null) {
                best = Track(nextTrackId++, detection, nowMillis)
                tracks.add(best)
                lastActivityMillis = nowMillis                     // a new card in front of the camera counts as activity
                lastChangeMillis = nowMillis                       // and brings the full detector rate back
            } else {
                best.update(detection, nowMillis)
            }
            used.add(best.id)
        }
        for (track in tracks) {
            if (track.id !in used) {
                track.missedDetections++
            }
        }
        tracks.removeAll { it.missedDetections >= settings.maxMissedDetections }
    }

    private fun recropIsDue(nowMillis: Long): Boolean {
        return recropTrackIds.isNotEmpty() && (lastRecropMillis == Long.MIN_VALUE || nowMillis - lastRecropMillis >= settings.recropIntervalMillis)
    }

    /** Crops the identified, still cards that want it once more, on the positions of the last detection. True when at least one new crop was made. */
    private fun recropWantedTracks(image: RgbImage, nowMillis: Long): Boolean {
        lastRecropMillis = nowMillis
        val wanted = recropTrackIds
        var done = false
        for (track in tracks) {
            val identification = track.identification
            if (identification == null || !identification.accepted || !wanted.contains(track.id) || track.lastClassifiedMillis == nowMillis ||
                track.missedDetections > 0 || track.movedSincePreviousFrame > settings.stableMoveFraction * track.size
            ) {
                continue
            }
            val crop = pipeline.recrop(image, track.card, identification.orientation) ?: continue
            track.identification = identification.withUpright(crop)
            done = true
        }
        if (done) {
            recrops++
        }
        return done
    }

    private fun classifyDueTracks(image: RgbImage, nowMillis: Long) {
        val due = tracks.filter { it.lastSeenMillis == nowMillis && isStable(it) && needsClassification(it, nowMillis) }
            .sortedBy { it.lastClassifiedMillis }
        if (due.isEmpty()) {
            return
        }
        val startMillis = budgetClock()
        for ((position, chosen) in due.withIndex()) {
            if (position > 0 && budgetClock() - startMillis >= settings.classifyBudgetMillis) {
                return
            }
            classify(image, chosen, nowMillis)
        }
    }

    private fun classify(image: RgbImage, chosen: Track, nowMillis: Long) {
        if (chosen.lastClassifiedMillis != Track.NEVER && chosen.movedSinceClassification() > settings.reclassifyMoveFraction * chosen.size) {
            chosen.attempts = 0                                    // the card moved: a fresh series of attempts
        }
        val identification = pipeline.identify(image, chosen.card)
        classifierCalls += identification?.classifierCalls ?: 0
        chosen.identification = identification
        chosen.attempts++
        chosen.lastClassifiedMillis = nowMillis
        chosen.classifiedCenterX = chosen.centerX
        chosen.classifiedCenterY = chosen.centerY
    }

    private companion object {
        const val NANOSECONDS_PER_MILLISECOND = 1_000_000L
    }

    private fun isStable(track: Track): Boolean {
        return track.seenFrames >= settings.minSeenFrames &&
            track.movedSincePreviousFrame <= settings.stableMoveFraction * track.size
    }

    private fun needsClassification(track: Track, nowMillis: Long): Boolean {
        if (track.lastClassifiedMillis == Track.NEVER) {
            return true
        }
        if (track.movedSinceClassification() > settings.reclassifyMoveFraction * track.size) {
            return true
        }
        return track.identification?.accepted != true && track.attempts < settings.maxAttempts &&
            nowMillis - track.lastClassifiedMillis >= settings.retryMillis
    }

    /** Nothing left to do for this card: identified, or tried maxAttempts times without a match. */
    private fun isSettled(track: Track): Boolean {
        return track.identification?.accepted == true ||
            (track.lastClassifiedMillis != Track.NEVER && track.attempts >= settings.maxAttempts)
    }

    private fun snapshots(nowMillis: Long): List<TrackSnapshot> {
        return tracks.filter { it.lastSeenMillis == nowMillis }.map { TrackSnapshot(it.id, it.card, it.identification) }
    }
}
