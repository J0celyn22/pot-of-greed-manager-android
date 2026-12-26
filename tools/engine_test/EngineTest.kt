package io.github.j0celyn22.potofgreedmanager.scan

import io.github.j0celyn22.potofgreedmanager.pipeline.CardPipeline
import io.github.j0celyn22.potofgreedmanager.pipeline.ClassifierModel
import io.github.j0celyn22.potofgreedmanager.pipeline.DetectorModel
import io.github.j0celyn22.potofgreedmanager.pipeline.ObbDecoder
import io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage

/** Scripted tests of ScanEngine on a 1280x720 frame (gain 0.5, so boxes are given in 640-px letterbox space). */
private var failures = 0

private fun check(condition: Boolean, message: String) {
    println((if (condition) "PASS " else "FAIL ") + message)
    if (!condition) {
        failures++
    }
}

private class Box640(val centerX: Float, val centerY: Float, val width: Float = 200f, val height: Float = 280f)

private class Rig(adaptive: Boolean, settings: ScanSettings = ScanSettings()) {
    var boxes: List<Box640> = emptyList()
    var topProbability = 0.6f
    var brightness = 128
    var patch = false                // a bright rectangle: a LOCAL change of the scene
    var textureShift = -1            // >= 0: smooth low-frequency texture shifted by this many pixels (hand tremor)
    var edgeShift = -1               // >= 0: sharp-edged stripes (period 120 px) shifted by this many pixels
    var cardSeeds: List<Int> = emptyList()   // per box: a distinct picture painted inside the box (the card's look); it moves with the box
    var detectorCalls = 0
    var clock = 0L
    var budgetTime = 0L              // the engine's real-time clock: advanced by classifierCostMillis per classifier call
    var classifierCostMillis = 0L
    private val labelCount = 50
    val engine = ScanEngine(
        CardPipeline(
            DetectorModel {
                detectorCalls++
                val raw = FloatArray(ObbDecoder.CHANNELS * ObbDecoder.ANCHORS)
                for ((index, box) in boxes.withIndex()) {
                    raw[index] = box.centerX
                    raw[ObbDecoder.ANCHORS + index] = box.centerY
                    raw[2 * ObbDecoder.ANCHORS + index] = box.width
                    raw[3 * ObbDecoder.ANCHORS + index] = box.height
                    raw[4 * ObbDecoder.ANCHORS + index] = 0.9f - 0.01f * index
                    raw[5 * ObbDecoder.ANCHORS + index] = 0f
                }
                raw
            },
            ClassifierModel {
                budgetTime += classifierCostMillis
                val logits = FloatArray(labelCount)
                logits[7] = Math.log((topProbability / (1 - topProbability) * (labelCount - 1)).toDouble()).toFloat()
                logits
            },
        ),
        settings,
        { budgetTime },
    ).also { it.adaptiveRate = adaptive }

    fun frame(): RgbImage {
        val pixels = ByteArray(1280 * 720 * 3)
        for (y in 0 until 720) {
            for (x in 0 until 1280) {
                var value = brightness
                if (textureShift >= 0) {
                    value += (50 * Math.sin((x + textureShift) * 0.03)).toInt()
                }
                if (edgeShift >= 0) {
                    value += if (((x + edgeShift) / 60) % 2 == 0) 40 else -40
                }
                if (patch && x in 100..500 && y in 100..400) {
                    value = 250
                }
                val index = (y * 1280 + x) * 3
                pixels[index] = value.toByte()
                pixels[index + 1] = value.toByte()
                pixels[index + 2] = value.toByte()
            }
        }
        for ((cardIndex, seed) in cardSeeds.withIndex()) {
            val box = boxes.getOrNull(cardIndex) ?: continue
            val left = ((box.centerX - box.width / 2) * 2).toInt()
            val top = ((box.centerY - box.height / 2 - 140) * 2).toInt()
            for (y in 0 until (box.height * 2).toInt()) {
                for (x in 0 until (box.width * 2).toInt()) {
                    val frameX = left + x
                    val frameY = top + y
                    if (frameX in 0 until 1280 && frameY in 0 until 720) {
                        val value = 60 + (seed * 71) % 120 + (50 * Math.sin(x * 0.045 * (1 + seed % 3) + y * 0.06 * (1 + seed % 5) + seed * 1.7)).toInt()
                        val index = (frameY * 1280 + frameX) * 3
                        pixels[index] = value.toByte()
                        pixels[index + 1] = value.toByte()
                        pixels[index + 2] = value.toByte()
                    }
                }
            }
        }
        return RgbImage(1280, 720, pixels)
    }

    /** One frame every 400 ms (the detector rate measured on the phone). */
    fun step(): FrameOutcome {
        val outcome = engine.processFrame(frame(), clock)
        clock += 400
        return outcome
    }
}

private val centerBox = Box640(320f, 320f)

fun main() {
    // T1: a stable card is classified once and not again while it stays put
    run {
        val rig = Rig(adaptive = false)
        rig.boxes = listOf(centerBox)
        rig.step()
        check(rig.engine.classifierCalls == 0, "T1 not classified on the first sighting (needs ${ScanSettings().minSeenFrames} frames)")
        repeat(10) { rig.step() }
        check(rig.engine.classifierCalls == 1, "T1 one classifier call in 11 frames for a card that stays put (calls=${rig.engine.classifierCalls})")
        check(rig.engine.detectorRuns == 11, "T1 detector ran on every frame (adaptive rate off)")
        val outcome = rig.step()
        check(outcome.tracks.size == 1 && outcome.tracks[0].identification?.accepted == true, "T1 card identified and accepted")
    }
    // T2: still bright scene, card unmoving: screen kept awake for 30 s then released (also while the detector is slowed down)
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        var awakeAt10s = false
        var awakeAt35s = true
        while (rig.clock < 36_000) {
            val timeBefore = rig.clock
            val outcome = rig.step()
            if (timeBefore == 10_000L) {
                awakeAt10s = outcome.keepScreenAwake
            }
            if (timeBefore == 35_200L) {
                awakeAt35s = outcome.keepScreenAwake
            }
        }
        check(awakeAt10s && !awakeAt35s, "T2 awake at 10 s ($awakeAt10s), released at 35 s (${!awakeAt35s})")
    }
    // T3: a changing scene keeps the screen awake
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        var outcome = rig.step()
        while (rig.clock < 60_000) {
            rig.patch = !rig.patch
            outcome = rig.step()
        }
        check(outcome.keepScreenAwake, "T3 still awake after 60 s of a changing scene")
    }
    // T4: dark scene: detector skipped, screen released at once
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.brightness = 5
        val outcome = rig.step()
        check(!outcome.analyzed && outcome.dark && !outcome.keepScreenAwake && rig.detectorCalls == 0, "T4 dark frame: detector off (dark flag), no wake lock")
    }
    // T5: below-threshold card: 5 attempts (retry every 300 ms), then given up until it moves
    run {
        val rig = Rig(adaptive = false)
        rig.boxes = listOf(centerBox)
        rig.topProbability = 0.02f
        repeat(6) { rig.step() }       // t = 0..2000: attempts at 400, 800, 1200, 1600, 2000 (2 orientations each)
        check(rig.engine.classifierCalls == 10, "T5 5 attempts x 2 orientations = 10 calls (calls=${rig.engine.classifierCalls})")
        rig.topProbability = 0.6f
        repeat(4) { rig.step() }
        check(rig.engine.classifierCalls == 10, "T5 gave up after maxAttempts, even though it would now match (calls=${rig.engine.classifierCalls})")
        rig.boxes = listOf(Box640(450f, 320f))
        rig.step()
        rig.step()
        check(rig.engine.classifierCalls == 11, "T5 moving the card starts a fresh attempt, accepted (calls=${rig.engine.classifierCalls})")
        repeat(4) { rig.step() }
        check(rig.engine.classifierCalls == 11, "T5 then left alone")
    }
    // T6: the card moves a lot: same track, classified again once it is stable
    run {
        val rig = Rig(adaptive = false)
        rig.boxes = listOf(centerBox)
        repeat(4) { rig.step() }
        val idBefore = rig.step().tracks[0].id
        rig.boxes = listOf(Box640(420f, 320f))
        val moving = rig.step()
        val callsWhileMoving = rig.engine.classifierCalls
        repeat(2) { rig.step() }
        val after = rig.step()
        check(moving.tracks[0].id == idBefore && after.tracks[0].id == idBefore, "T6 same track after a 100 px move")
        check(callsWhileMoving == 1 && rig.engine.classifierCalls == 2, "T6 not classified while moving, once after it settled (calls=${rig.engine.classifierCalls})")
    }
    // T7: card gone for 2 detector runs then back = new track
    run {
        val rig = Rig(adaptive = false)
        rig.boxes = listOf(centerBox)
        repeat(3) { rig.step() }
        val firstId = rig.step().tracks[0].id
        rig.boxes = emptyList()
        repeat(4) { rig.step() }
        rig.boxes = listOf(centerBox)
        val back = rig.step()
        check(back.tracks.size == 1 && back.tracks[0].id != firstId, "T7 new track id after missing 2+ detector runs")
    }
    // T8: two cards, fast classifier: both are classified on the first eligible frame (budget not spent)
    run {
        val rig = Rig(adaptive = false)
        rig.boxes = listOf(Box640(180f, 320f, 150f, 210f), Box640(460f, 320f, 150f, 210f))
        rig.step()
        check(rig.engine.classifierCalls == 0, "T8 nothing classified before the cards were seen twice")
        rig.step()
        check(rig.engine.classifierCalls == 2, "T8 two stable cards, fast classifier: both on the first eligible frame (calls=${rig.engine.classifierCalls})")
        rig.step()
        check(rig.engine.classifierCalls == 2, "T8 nothing more once both are accepted")
    }
    // T8b: five cards, 200 ms per classification, budget 300 ms: two per detector run (the third would start after 400 ms)
    run {
        val rig = Rig(adaptive = false)
        rig.classifierCostMillis = 200
        rig.boxes = (0 until 5).map { Box640(80f + 120f * it, 320f, 100f, 140f) }
        rig.step()
        rig.step()
        check(rig.engine.classifierCalls == 2, "T8b budget: two classified on the first eligible frame (calls=${rig.engine.classifierCalls})")
        rig.step()
        check(rig.engine.classifierCalls == 4, "T8b four after the next frame (calls=${rig.engine.classifierCalls})")
        rig.step()
        check(rig.engine.classifierCalls == 5, "T8b all five after the third (calls=${rig.engine.classifierCalls})")
        val outcome = rig.step()
        check(outcome.tracks.size == 5 && outcome.tracks.all { it.identification?.accepted == true }, "T8b every card identified")
    }
    // T8c: a slow classifier (above the budget) does one per run, as before; the card waiting longest goes first
    run {
        val rig = Rig(adaptive = false)
        rig.classifierCostMillis = 1000
        rig.boxes = (0 until 3).map { Box640(100f + 200f * it, 320f, 100f, 140f) }
        rig.step()
        rig.step()
        check(rig.engine.classifierCalls == 1, "T8c slow classifier: one per run (calls=${rig.engine.classifierCalls})")
        rig.step()
        rig.step()
        check(rig.engine.classifierCalls == 3 && rig.step().tracks.all { it.identification?.accepted == true }, "T8c the three cards identified over three runs (calls=${rig.engine.classifierCalls})")
    }
    // T9: SCAN mode
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.engine.setMode(ScanMode.SCAN)
        val idle = rig.step()
        check(!idle.analyzed && rig.detectorCalls == 0 && idle.phase == ScanPhase.SCAN_IDLE, "T9 SCAN idle: detector not run")
        rig.engine.requestScan(rig.clock)
        rig.step()
        val done = rig.step()
        check(done.phase == ScanPhase.SCAN_DONE && done.tracks.size == 1 && done.tracks[0].identification?.accepted == true, "T9 scan finished with an accepted card")
        val detectorCallsAtDone = rig.detectorCalls
        repeat(5) { rig.step() }
        check(rig.detectorCalls == detectorCallsAtDone, "T9 detector stopped after the scan, result held")
        rig.topProbability = 0.02f
        rig.engine.requestScan(rig.clock)
        var outcome = rig.step()
        while (rig.clock < 11_000 + 6_000) {
            outcome = rig.step()
        }
        check(outcome.phase == ScanPhase.SCAN_TIMED_OUT, "T9 scan times out after ${ScanSettings().scanTimeoutMillis} ms without a match (${outcome.phase})")
    }
    // T10: label parsing
    run {
        val parsed = CardLabel.parse("\"A\"-Cell-Breeding-Device-34541863")
        check(parsed.name == "\"A\" Cell Breeding Device" && parsed.passcode == "34541863", "T10 label parsed (${parsed.name} / ${parsed.passcode})")
    }
    // T11: benchmark runner sequencing and arithmetic (simulated 1 A drain, then 200 mA)
    run {
        val steps = listOf("a", "b").map { BenchmarkStep(it, true, true, true, 1280, 960, ScanMode.LIVE) }
        val runner = BenchmarkRunner(steps, 180_000, 10_000)
        runner.start(0)
        var charge = 1_000_000L
        var detectorRuns = 0
        var changes = 0
        var now = 0L
        while (!runner.finished) {
            now += 1000
            val milliAmps = if (runner.stepIndex == 0) 1000.0 else 200.0
            charge -= (milliAmps * 1000.0 / 3600.0).toLong()
            detectorRuns += 1
            if (runner.update(now, Measurements(charge, 30.0, detectorRuns, detectorRuns, detectorRuns * 600L))) {
                changes++
            }
        }
        check(runner.results.size == 2 && changes == 2, "T11 two steps measured, two changes signalled")
        check(Math.abs(runner.results[0].averageMilliAmps - 1000.0) < 20 && Math.abs(runner.results[1].averageMilliAmps - 200.0) < 20,
            "T11 average mA recovered (${runner.results.map { "%.0f".format(it.averageMilliAmps) }})")
        check(Math.abs(runner.results[0].seconds - 170.0) < 1.5 && runner.results[0].meanFrameMillis == 600.0, "T11 settle time excluded (${runner.results[0].seconds} s), mean frame ms ok")
    }
    // T12: calm scene, identified card: the detector slows down, the track survives, no repeated classification
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        var firstId = -1
        var skipped: FrameOutcome? = null
        var frames = 0
        while (rig.clock < 30_000) {
            val outcome = rig.step()
            frames++
            if (firstId == -1 && outcome.tracks.isNotEmpty()) {
                firstId = outcome.tracks[0].id
            }
            if (!outcome.analyzed && rig.clock > 10_000 && skipped == null) {
                skipped = outcome
            }
        }
        val last = rig.step()
        check(rig.engine.detectorRuns <= 22 && frames == 75, "T12 detector ran ${rig.engine.detectorRuns} times in $frames frames (calm)")
        check(skipped != null && skipped.calm && skipped.tracks.size == 1 && skipped.tracks[0].identification?.accepted == true,
            "T12 a skipped frame still reports the identified card (calm=${skipped?.calm})")
        check(rig.engine.classifierCalls == 1 && (last.tracks.firstOrNull()?.id ?: last.let { firstId }) == firstId, "T12 same track, classified once in 30 s (calls=${rig.engine.classifierCalls})")
    }
    // T18 (`[S4-M132]`): an identified card in a calm scene is cropped again on request: new crops, no detector run, no classifier call
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        while (rig.clock < 12_000) {
            rig.step()
        }
        val trackId = rig.step().tracks[0].id
        val runsBefore = rig.engine.detectorRuns
        val callsBefore = rig.engine.classifierCalls
        check(rig.engine.recrops == 0, "T18 nothing is cropped again unless asked")
        rig.engine.recropTrackIds = setOf(trackId)
        val crops = ArrayList<io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage>()
        repeat(10) {
            val identification = rig.step().tracks.firstOrNull()?.identification
            val upright = identification?.upright
            if (upright != null && crops.none { it === upright }) {
                crops.add(upright)
            }
        }
        check(crops.size >= 4, "T18 new crops arrive about every 600 ms (got ${crops.size} different crops in 4 s)")
        check(rig.engine.recrops >= 3, "T18 recrops counted (${rig.engine.recrops})")
        check(rig.engine.classifierCalls == callsBefore, "T18 no classifier call for a recrop")
        check(rig.engine.detectorRuns - runsBefore <= 3, "T18 the detector stays at its calm rate (${rig.engine.detectorRuns - runsBefore} runs in 4 s)")
        rig.engine.recropTrackIds = emptySet()
        val recropsAfterAsking = rig.engine.recrops
        repeat(10) { rig.step() }
        check(rig.engine.recrops == recropsAfterAsking, "T18 no more crops once the app stops asking")
        val dropped = rig.step().tracks.firstOrNull()
        check(dropped?.identification?.accepted == true, "T18 the track keeps its identification")
    }
    // T23 (`[S4-M133]`): the card is swapped in place: the track does not keep the old identity, the new card is identified
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.cardSeeds = listOf(1)
        repeat(15) { rig.step() }
        val firstTrack = rig.step().tracks.single().id
        val callsBefore = rig.engine.classifierCalls
        rig.cardSeeds = listOf(2)
        var last: FrameOutcome? = null
        repeat(15) { last = rig.step() }
        val after = last!!.tracks.single()
        check(after.id != firstTrack, "T23 a different card at the same place is a new track (id ${after.id} vs $firstTrack)")
        check(rig.engine.classifierCalls > callsBefore && after.identification?.accepted == true, "T23 the new card is identified (calls ${rig.engine.classifierCalls - callsBefore})")
    }
    // T24: a binder: the cards move one slot sideways; the track follows its card instead of keeping the slot
    run {
        val rig = Rig(adaptive = true)
        val slotOne = Box640(250f, 320f)
        val slotTwo = Box640(250f + 230f, 320f)
        rig.boxes = listOf(slotOne, slotTwo)
        rig.cardSeeds = listOf(1, 2)
        repeat(20) { rig.step() }
        val before = rig.step().tracks.sortedBy { it.card.box.centerX }
        check(before.size == 2 && before.all { it.identification?.accepted == true }, "T24 two cards identified (${before.size})")
        val idOfFirstCard = before[0].id
        // the first card moves to slot two, a new card (seed 3) comes into slot one, the second card leaves
        rig.cardSeeds = listOf(3, 1)
        var outcome: FrameOutcome? = null
        repeat(20) { outcome = rig.step() }
        val after = outcome!!.tracks.sortedBy { it.card.box.centerX }
        check(after.size == 2, "T24 two cards in view (${after.size})")
        check(after[1].id == idOfFirstCard, "T24 the card that moved to slot two keeps its own track (id ${after[1].id}, expected $idOfFirstCard)")
        check(after[0].id != idOfFirstCard && after[0].id != before[1].id, "T24 the card now in slot one is a new track")
        check(after.all { it.identification?.accepted == true }, "T24 both identified")
    }
    // T25: no flapping: the same cards, unchanged, keep their tracks (also across a lighting change)
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(Box640(250f, 320f), Box640(480f, 320f))
        rig.cardSeeds = listOf(1, 2)
        repeat(15) { rig.step() }
        val ids = rig.step().tracks.map { it.id }.toSet()
        val callsBefore = rig.engine.classifierCalls
        repeat(10) { rig.step() }
        rig.brightness = 90
        repeat(15) { rig.step() }
        check(rig.step().tracks.map { it.id }.toSet() == ids && rig.engine.classifierCalls == callsBefore, "T25 unchanged cards keep their tracks and are not classified again (calls ${rig.engine.classifierCalls - callsBefore})")
    }
    // T26: an identification with a low score is read again (best kept), up to maxAttempts; a confident one is read once
    run {
        val low = Rig(adaptive = true)
        low.topProbability = 0.3f
        low.boxes = listOf(centerBox)
        repeat(40) { low.step() }
        check(low.engine.classifierCalls in 2..5, "T26 low score: read again up to 5 times (${low.engine.classifierCalls})")
        val high = Rig(adaptive = true)
        high.topProbability = 0.9f
        high.boxes = listOf(centerBox)
        repeat(40) { high.step() }
        check(high.engine.classifierCalls == 1, "T26 high score: read once (${high.engine.classifierCalls})")
    }
    // T27 (`[S4-M133]`): one card is replaced where another stood: ALL identified cards are read again and start their artwork evidence over (revision)
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(Box640(200f, 320f), Box640(430f, 320f), Box640(660f, 320f))
        rig.cardSeeds = listOf(1, 2, 3)
        repeat(25) { rig.step() }
        val before = rig.step().tracks.sortedBy { it.card.box.centerX }
        check(before.size == 3 && before.all { it.revision == 0 }, "T27 three cards identified, revision 0 (${before.size})")
        val callsBefore = rig.engine.classifierCalls
        rig.cardSeeds = listOf(1, 9, 3)                              // only the middle card is replaced
        var outcome: FrameOutcome? = null
        repeat(30) { outcome = rig.step() }
        val after = outcome!!.tracks.sortedBy { it.card.box.centerX }
        check(after.size == 3 && after[0].id == before[0].id && after[2].id == before[2].id && after[1].id != before[1].id, "T27 the two unchanged cards keep their tracks, the replaced one is new")
        check(after[0].revision == 1 && after[2].revision == 1, "T27 the unchanged cards were read again too (revisions ${after[0].revision}, ${after[2].revision})")
        check(rig.engine.classifierCalls - callsBefore >= 3, "T27 all three were classified again (${rig.engine.classifierCalls - callsBefore} calls)")
        check(after.all { it.identification?.accepted == true }, "T27 all identified again")
    }
    // T28: a card moves to another slot (a jump): all cards are read again
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(Box640(250f, 320f), Box640(480f, 320f))
        rig.cardSeeds = listOf(1, 2)
        repeat(25) { rig.step() }
        rig.cardSeeds = listOf(3, 1)
        var outcome: FrameOutcome? = null
        repeat(30) { outcome = rig.step() }
        check(outcome!!.tracks.any { it.revision >= 1 }, "T28 a jump makes the cards be read again")
    }
    // T29: a new card in a free place does NOT make the others be read again
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(Box640(200f, 320f))
        rig.cardSeeds = listOf(1)
        repeat(25) { rig.step() }
        val callsBefore = rig.engine.classifierCalls
        rig.boxes = listOf(Box640(200f, 320f), Box640(500f, 320f))
        rig.cardSeeds = listOf(1, 2)
        var outcome: FrameOutcome? = null
        repeat(25) { outcome = rig.step() }
        check(outcome!!.tracks.size == 2 && outcome!!.tracks.all { it.revision == 0 }, "T29 a card added in a free place leaves the first one alone")
        check(rig.engine.classifierCalls - callsBefore <= 2, "T29 only the new card is classified (${rig.engine.classifierCalls - callsBefore} calls)")
    }
    // T30: two cards with the same label that look alike (different artworks of one card) swap places: both are read again
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(Box640(250f, 320f), Box640(480f, 320f))
        rig.cardSeeds = listOf(1, 31)                                // seeds 1 and 31 paint patterns of the same frequencies, a little out of phase: they look alike
        repeat(25) { rig.step() }
        val callsBefore = rig.engine.classifierCalls
        rig.cardSeeds = listOf(31, 1)
        var outcome: FrameOutcome? = null
        repeat(30) { outcome = rig.step() }
        check(outcome!!.tracks.all { it.revision >= 1 } && rig.engine.classifierCalls - callsBefore >= 2, "T30 alike cards with one label: the swap is noticed and both are read again (${rig.engine.classifierCalls - callsBefore} calls)")
    }
    // T31: scene logs are kept: the last 5 older ones, the newest first
    run {
        val folder = java.nio.file.Files.createTempDirectory("logs").toFile()
        val log = java.io.File(folder, "scene_log.csv")
        for (launch in 1..8) {
            LogRotation.rotate(log, 5)
            log.writeText("launch $launch")
        }
        val names = folder.list()!!.sorted()
        check(names == listOf("scene_log.csv", "scene_log_1.csv", "scene_log_2.csv", "scene_log_3.csv", "scene_log_4.csv", "scene_log_5.csv"), "T31 the current log and five older ones (${names})")
        check(java.io.File(folder, "scene_log_1.csv").readText() == "launch 7" && java.io.File(folder, "scene_log_5.csv").readText() == "launch 3", "T31 newest older log first, the oldest dropped")
        LogRotation.rotate(java.io.File(folder, "missing.csv"), 5)
        check(folder.list()!!.size == 6, "T31 rotating a log that does not exist changes nothing")
        folder.deleteRecursively()
    }
    // T13: what must NOT wake the detector (lighting, tremor) and what must (local change)
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.textureShift = 0
        while (rig.clock < 12_000) {
            rig.step()
        }
        check(!rig.step().analyzed || rig.clock % 2000 == 0L, "T13 calm reached")
        // global lighting change
        rig.brightness = 150
        val lighting = (0 until 3).map { rig.step() }
        check(lighting.count { it.analyzed } <= 1 && lighting.all { it.calm || it.analyzed }, "T13 a global lighting change does not wake the detector (analyzed ${lighting.count { it.analyzed }} of 3)")
        // small hand tremor on a low-frequency texture
        val tremor = (0 until 6).map {
            rig.textureShift = if (it % 2 == 0) 3 else 0
            rig.step()
        }
        check(tremor.count { it.analyzed } <= 3, "T13 a 3 px tremor on a smooth texture stays calm (analyzed ${tremor.count { it.analyzed }} of 6)")
        // local change: something enters the view
        while (!rig.step().calm) {
            // wait until calm again
        }
        rig.patch = true
        val woken = rig.step()
        check(woken.analyzed && !woken.calm, "T13 a local change brings the full rate back at once")
    }
    // T19: the 5 tries of a card that does not match reuse its position: the detector runs twice (to track it), not once per try
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.topProbability = 0.02f
        var frames = 0
        while (rig.engine.classifierCalls < 10 && frames < 100) {
            rig.step()
            frames++
        }
        check(rig.engine.classifierCalls == 10 && frames == 6, "T19 5 tries x 2 orientations done in $frames frames, as without the reuse (calls=${rig.engine.classifierCalls})")
        check(rig.engine.detectorRuns == 2 && rig.engine.reusedDetections == 4, "T19 detector ${rig.engine.detectorRuns} runs, ${rig.engine.reusedDetections} frames on the reused position (was 6 runs)")
        repeat(40) { rig.step() }
        check(rig.engine.classifierCalls == 10, "T19 no further tries (calls=${rig.engine.classifierCalls})")
    }
    // T20: a local change during the retries brings the detector back at once
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.topProbability = 0.02f
        repeat(8) { rig.step() }
        val reusedBefore = rig.engine.reusedDetections
        val runsBefore = rig.engine.detectorRuns
        rig.patch = true
        val outcome = rig.step()
        check(reusedBefore >= 1 && outcome.analyzed && rig.engine.detectorRuns == runsBefore + 1 && rig.engine.reusedDetections == reusedBefore, "T20 scene change during retries: detector runs (reused before $reusedBefore)")
    }
    // T21: a card that appears during the retries is found within reuseMaximumMillis even if the scene check misses it
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(Box640(180f, 320f, 150f, 210f))
        rig.topProbability = 0.02f
        repeat(6) { rig.step() }
        rig.boxes = listOf(Box640(180f, 320f, 150f, 210f), Box640(460f, 320f, 150f, 210f))
        var found = false
        repeat(7) {
            if (rig.step().tracks.size == 2) {
                found = true
            }
        }
        check(found, "T21 a second card is tracked within ${ScanSettings().reuseMaximumMillis} ms (+ one frame)")
    }
    // T22: a card that moves during the retries is not reclassified on its old position
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.topProbability = 0.02f
        repeat(8) { rig.step() }
        rig.boxes = listOf(Box640(450f, 320f))
        rig.patch = true
        repeat(2) { rig.step() }
        rig.patch = false
        val outcome = rig.step()
        check(outcome.tracks.size == 1 && outcome.tracks[0].card.box.centerX > 600f, "T22 the track follows the moved card (x=${outcome.tracks.firstOrNull()?.card?.box?.centerX})")
    }
    // T23: a card that jumped between two detector runs (not stable yet) while the scene check saw nothing: the retry frames until the next
    // detector run must not convert the image for nothing (the phone log of 19/12 showed ~45 such frames in a row)
    run {
        val rig = Rig(adaptive = true, settings = ScanSettings(maxAttempts = 50))
        rig.topProbability = 0.02f
        rig.boxes = listOf(Box640(300f, 320f))
        repeat(4) { rig.step() }          // classified, not identified: its retries are due
        rig.boxes = listOf(Box640(420f, 320f))
        var wastedFrames = 0
        repeat(40) {
            val runsBefore = rig.engine.detectorRuns
            val callsBefore = rig.engine.classifierCalls
            val outcome = rig.step()
            if (outcome.analyzed && rig.engine.detectorRuns == runsBefore && rig.engine.classifierCalls == callsBefore) {
                wastedFrames++
            }
        }
        check(wastedFrames == 0, "T23 no analysed frame without detector run nor classification (wasted=$wastedFrames)")
    }
    // T14: a card that never matches: 5 attempts, then calm rate
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.topProbability = 0.02f
        repeat(60) { rig.step() }       // 24 s
        check(rig.engine.classifierCalls == 10, "T14 5 attempts x 2 orientations, then no more (calls=${rig.engine.classifierCalls})")
        check(rig.engine.detectorRuns < 30, "T14 detector slowed down for the unmatched card (runs=${rig.engine.detectorRuns} of 60 frames)")
    }
    // T15: an EMPTY scene slows down too, after the extra delay; tremor on sharp edges does not wake it
    run {
        val rig = Rig(adaptive = true)
        rig.edgeShift = 0
        val outcomes = ArrayList<Pair<Long, FrameOutcome>>()
        while (rig.clock < 20_000) {
            val time = rig.clock
            rig.edgeShift = if ((time / 400) % 2 == 0L) 0 else 5        // 5 px tremor at every frame
            outcomes.add(Pair(time, rig.step()))
        }
        val firstCalm = outcomes.firstOrNull { it.second.calm }?.first
        check(firstCalm != null && firstCalm >= 3000 && firstCalm <= 3600, "T15 empty scene: first calm frame at $firstCalm ms (extra delay 1 s after the usual 2 s)")
        val late = outcomes.filter { it.first >= 4000 }
        check(late.count { it.second.analyzed } <= 9 && late.all { it.second.maxBlockChange < ScanSettings().blockChangeThreshold }, "T15 5 px tremor on sharp stripes never counts as a change; detector ran ${late.count { it.second.analyzed }} of ${late.size} late frames (one per 2 s expected: 8)")
        val worst = outcomes.maxOf { it.second.maxBlockChange }
        println("     (largest block change seen with that tremor: ${"%.1f".format(worst)} levels, threshold ${ScanSettings().blockChangeThreshold})")
    }
    // T16: the phone starts (or lies) in the dark, then is lifted into the light: the detector must run at once, at full rate
    run {
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.brightness = 5
        repeat(10) { rig.step() }                                   // 4 s dark: longer than the calm delay
        check(rig.detectorCalls == 0, "T16 no detector run while dark")
        rig.brightness = 128
        val first = rig.step()
        check(first.analyzed && !first.calm && !first.dark, "T16 first lit frame: detector runs at full rate (analyzed=${first.analyzed}, calm=${first.calm})")
        val second = rig.step()
        check(second.analyzed && second.tracks.size == 1, "T16 second lit frame: detector still at full rate, card tracked")
    }
    // T17: dark hysteresis: dark below darkLuma, back to light only above darkExitLuma
    run {
        val settings = ScanSettings()
        val rig = Rig(adaptive = true)
        rig.boxes = listOf(centerBox)
        rig.brightness = 100
        check(!rig.step().dark, "T17 bright scene is not dark")
        rig.brightness = settings.darkLuma.toInt() - 2
        check(rig.step().dark, "T17 below darkLuma: dark")
        rig.brightness = settings.darkLuma.toInt() + 2
        check(rig.step().dark, "T17 just above darkLuma but below darkExitLuma: still dark (no flapping)")
        rig.brightness = settings.darkExitLuma.toInt() + 2
        check(!rig.step().dark, "T17 above darkExitLuma: light again")
        rig.brightness = settings.darkLuma.toInt() + 2
        check(!rig.step().dark, "T17 between the two thresholds after leaving dark: stays light")
    }
    println(if (failures == 0) "\nALL PASS" else "\n$failures FAILURE(S)")
    if (failures != 0) {
        kotlin.system.exitProcess(1)
    }
}
