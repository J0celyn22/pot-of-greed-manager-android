package io.github.j0celyn22.potofgreedmanager.pipeline

import kotlin.math.exp

/** Detector session: input = Letterbox blob (1x3x640x640), output = flattened (1, 6, 8400). */
fun interface DetectorModel {
    fun run(blob: FloatArray): FloatArray
}

/** Classifier session: input = CHW float32 3x224x224 (see toClassifierInput), output = logits, one per label. */
fun interface ClassifierModel {
    fun run(input: FloatArray): FloatArray
}

class DetectedCard(val box: OrientedBox, val confidence: Float, val corners: FloatArray)

/** labelIndex = index in labels.json (classifier output order). score = softmax probability. */
class LabelScore(val labelIndex: Int, val score: Float)

class Identification(
    val orientation: CropOrientation,
    val top: List<LabelScore>,
    val accepted: Boolean,
    val classifierCalls: Int,
    /** The upright 224x224 crop that gave `top` (what the artwork matcher compares); null when not kept. */
    val upright: RgbImage? = null,
) {
    /** The same identification with a newer crop of the same card (no classifier call): what the artwork matcher uses for more evidence. */
    fun withUpright(crop: RgbImage): Identification {
        return Identification(orientation, top, accepted, 0, crop)
    }
}

/**
 * SRC: 6_onnx_pipeline.py detect_cards / identify_card (orient = "geometry") / classify.
 * The pipeline only knows the two model interfaces, so the ONNX Runtime adapters stay in the app.
 */
class CardPipeline(private val detector: DetectorModel, private val classifier: ClassifierModel) {

    fun detectCards(image: RgbImage): List<DetectedCard> {
        val letterbox = Letterbox.apply(image)
        val raw = detector.run(letterbox.blob)
        return ObbDecoder.decode(raw).map { detection ->
            val box = ObbDecoder.toOriginalFrame(detection, letterbox)
            DetectedCard(box, detection.confidence, ObbDecoder.corners(box))
        }
    }

    /**
     * Crops the card, tries the 2 orientations the box shape allows (the second only if the first top-1 is below
     * the threshold), keeps the best top-1. Returns null if the box is degenerate.
     */
    fun identify(image: RgbImage, card: DetectedCard): Identification? {
        val crop = PerspectiveCrop.warp(image, card.corners) ?: return null
        var bestOrientation: CropOrientation? = null
        var bestUpright: RgbImage? = null
        var bestTop: List<LabelScore> = emptyList()
        var calls = 0
        for (orientation in PerspectiveCrop.candidateOrientations(card.box)) {
            calls++
            val upright = PerspectiveCrop.rotate(crop, orientation)
            val top = classify(upright)
            if (bestOrientation == null || top[0].score > bestTop[0].score) {
                bestOrientation = orientation
                bestUpright = upright
                bestTop = top
            }
            if (top[0].score.toDouble() >= SCORE_THRES) {
                break
            }
        }
        return Identification(
            orientation = bestOrientation!!,
            top = bestTop,
            accepted = bestTop[0].score.toDouble() >= SCORE_THRES,
            classifierCalls = calls,
            upright = bestUpright,
        )
    }

    /** A new upright crop of an identified card (same orientation, no classifier call). Null if the box is degenerate. */
    fun recrop(image: RgbImage, card: DetectedCard, orientation: CropOrientation): RgbImage? {
        val crop = PerspectiveCrop.warp(image, card.corners) ?: return null
        return PerspectiveCrop.rotate(crop, orientation)
    }

    /** SRC: classify(): ViTImageProcessor (RGB, /255, mean 0.5, std 0.5), softmax, top_k. */
    private fun classify(crop: RgbImage): List<LabelScore> {
        return topScores(classifier.run(toClassifierInput(crop)), TOP_K)
    }

    companion object {
        const val TOP_K = 15
        const val SCORE_THRES = 0.05    // draw.py: confidence_threshold = 5 -> 5 / 100 (compared as a double)
        private const val MEAN = 0.5f
        private const val STANDARD_DEVIATION = 0.5f

        fun toClassifierInput(crop: RgbImage): FloatArray {
            val plane = crop.width * crop.height
            val input = FloatArray(3 * plane)
            for (index in 0 until plane) {
                for (channelIndex in 0 until 3) {
                    val value = crop.pixels[index * 3 + channelIndex].toInt() and 0xFF
                    input[channelIndex * plane + index] = (value / 255f - MEAN) / STANDARD_DEVIATION
                }
            }
            return input
        }

        /** Softmax + the k best, descending, ties to the lower index (like a stable argsort of -p). */
        fun topScores(logits: FloatArray, count: Int): List<LabelScore> {
            var maximum = logits[0]
            for (value in logits) {
                if (value > maximum) {
                    maximum = value
                }
            }
            val exponentials = FloatArray(logits.size) { exp((logits[it] - maximum).toDouble()).toFloat() }
            var sum = 0.0
            for (value in exponentials) {
                sum += value
            }
            val bestIndices = IntArray(count) { -1 }
            val bestValues = FloatArray(count)
            for (index in exponentials.indices) {
                val value = exponentials[index]
                if (bestIndices[count - 1] != -1 && value <= bestValues[count - 1]) {
                    continue
                }
                var position = count - 1
                while (position > 0 && (bestIndices[position - 1] == -1 || value > bestValues[position - 1])) {
                    bestIndices[position] = bestIndices[position - 1]
                    bestValues[position] = bestValues[position - 1]
                    position--
                }
                bestIndices[position] = index
                bestValues[position] = value
            }
            return (0 until count).filter { bestIndices[it] != -1 }.map {
                LabelScore(bestIndices[it], (bestValues[it] / sum).toFloat())
            }
        }
    }
}
