package io.github.j0celyn22.potofgreedmanager.pipeline

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Which artwork of a card is on the table. index = position in the card's artwork list (0-based), score = similarity of the best artwork,
 * margin = score of the best minus the score of the second. confident: the margin and the score are high enough for the artwork to be
 * preselected (docs/spec/mobile-display.md, section 6, `[S4-M132]`).
 */
class ArtworkGuess(val index: Int, val score: Float, val margin: Float, val confident: Boolean)

/**
 * Compares the upright card crop (the one given to the classifier) with the images of the card's artworks, on the art window only. Each image is
 * reduced to a small grey grid and a coarser colour grid, both normalised; the similarity is their correlation. The scan is compared at 9 small
 * shifts of the window and the best score counts, because the crop is never perfectly aligned. No `android.*`: pixels come as RgbImage.
 */
object ArtworkMatcher {
    private const val GRID = 24
    private const val COLOUR_GRID = 6
    private const val GREY_WEIGHT = 0.7f
    private const val COLOUR_WEIGHT = 0.3f

    /** The part of a card face that is artwork for every frame type (a Pendulum monster's art window is the smallest). Fractions of the card. */
    private const val WINDOW_LEFT = 0.14f
    private const val WINDOW_TOP = 0.22f
    private const val WINDOW_RIGHT = 0.86f
    private const val WINDOW_BOTTOM = 0.56f
    private val SHIFTS_X = floatArrayOf(-0.03f, 0f, 0.03f)
    private val SHIFTS_Y = floatArrayOf(-0.04f, 0f, 0.04f)

    /** Provisional, from 36 photos of a screen (correct matches: margin 0.15 and more, score 0.34 and more; with the true artwork removed, 2 of 26 stayed above); to be set again from printed cards. */
    const val MIN_MARGIN = 0.10f
    const val MIN_SCORE = 0.30f

    private class Feature(val grey: FloatArray, val colour: FloatArray)

    /** null when there is nothing to choose between (fewer than two references). */
    fun match(scan: RgbImage, references: List<RgbImage>): ArtworkGuess? {
        val scores = scores(scan, references) ?: return null
        return guessFrom(scores)
    }

    /** The similarity of the scan to each reference (best of the 9 shifts), or null with fewer than two references. */
    fun scores(scan: RgbImage, references: List<RgbImage>): FloatArray? {
        if (references.size < 2) {
            return null
        }
        val scanFeatures = ArrayList<Feature>()
        for (shiftY in SHIFTS_Y) {
            for (shiftX in SHIFTS_X) {
                scanFeatures.add(feature(scan, shiftX, shiftY))
            }
        }
        val scores = FloatArray(references.size)
        for (index in references.indices) {
            val referenceFeature = feature(references[index], 0f, 0f)
            var best = -2f
            for (scanFeature in scanFeatures) {
                best = max(best, similarity(scanFeature, referenceFeature))
            }
            scores[index] = best
        }
        return scores
    }

    /** The best artwork of these scores with its margin over the second, and whether it is confident enough to be preselected. */
    fun guessFrom(scores: FloatArray): ArtworkGuess {
        var bestIndex = 0
        for (index in scores.indices) {
            if (scores[index] > scores[bestIndex]) {
                bestIndex = index
            }
        }
        var second = -2f
        for (index in scores.indices) {
            if (index != bestIndex) {
                second = max(second, scores[index])
            }
        }
        val margin = scores[bestIndex] - second
        return ArtworkGuess(bestIndex, scores[bestIndex], margin, margin >= MIN_MARGIN && scores[bestIndex] >= MIN_SCORE)
    }

    private fun similarity(first: Feature, second: Feature): Float {
        return GREY_WEIGHT * dot(first.grey, second.grey) / first.grey.size + COLOUR_WEIGHT * dot(first.colour, second.colour) / first.colour.size
    }

    private fun dot(first: FloatArray, second: FloatArray): Float {
        var sum = 0f
        for (index in first.indices) {
            sum += first[index] * second[index]
        }
        return sum
    }

    private fun feature(image: RgbImage, shiftX: Float, shiftY: Float): Feature {
        val left = (WINDOW_LEFT + shiftX) * image.width
        val top = (WINDOW_TOP + shiftY) * image.height
        val cellWidth = (WINDOW_RIGHT - WINDOW_LEFT) * image.width / GRID
        val cellHeight = (WINDOW_BOTTOM - WINDOW_TOP) * image.height / GRID
        val grid = FloatArray(GRID * GRID * 3)
        for (row in 0 until GRID) {
            val rowStart = max(0, (top + row * cellHeight).toInt())
            val rowEnd = min(image.height, max(rowStart + 1, ceil(top + (row + 1) * cellHeight).toInt()))
            for (column in 0 until GRID) {
                val columnStart = max(0, (left + column * cellWidth).toInt())
                val columnEnd = min(image.width, max(columnStart + 1, ceil(left + (column + 1) * cellWidth).toInt()))
                for (channel in 0 until 3) {
                    var sum = 0
                    var count = 0
                    for (y in rowStart until rowEnd) {
                        for (x in columnStart until columnEnd) {
                            sum += image.channelValue(x, y, channel)
                            count++
                        }
                    }
                    grid[(row * GRID + column) * 3 + channel] = if (count == 0) 0f else sum.toFloat() / count
                }
            }
        }
        val grey = FloatArray(GRID * GRID)
        for (cell in grey.indices) {
            grey[cell] = 0.299f * grid[cell * 3] + 0.587f * grid[cell * 3 + 1] + 0.114f * grid[cell * 3 + 2]
        }
        val block = GRID / COLOUR_GRID
        val colour = FloatArray(COLOUR_GRID * COLOUR_GRID * 3)
        for (row in 0 until COLOUR_GRID) {
            for (column in 0 until COLOUR_GRID) {
                for (channel in 0 until 3) {
                    var sum = 0f
                    for (innerRow in 0 until block) {
                        for (innerColumn in 0 until block) {
                            sum += grid[((row * block + innerRow) * GRID + column * block + innerColumn) * 3 + channel]
                        }
                    }
                    colour[(row * COLOUR_GRID + column) * 3 + channel] = sum / (block * block)
                }
            }
        }
        return Feature(normalise(grey), normalise(colour))
    }

    private fun normalise(values: FloatArray): FloatArray {
        var mean = 0f
        for (value in values) {
            mean += value
        }
        mean /= values.size
        var variance = 0f
        for (value in values) {
            variance += (value - mean) * (value - mean)
        }
        val deviation = sqrt(variance / values.size) + 1e-6f
        return FloatArray(values.size) { (values[it] - mean) / deviation }
    }
}
