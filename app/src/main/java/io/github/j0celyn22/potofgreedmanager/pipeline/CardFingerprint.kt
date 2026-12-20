package io.github.j0celyn22.potofgreedmanager.pipeline

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A tiny summary of what a card looks like (its art area as a 16x16 grey grid and a 4x4 colour grid, both normalised), taken from the upright 224x224 crop.
 * The engine keeps one per identified card and compares it with the cards detected later, so that a track follows the same physical card (and not whatever is
 * now at the same place) and a card that was swapped, uncovered or moved to the next slot of a binder is noticed. Lighting changes, a slight misalignment and
 * blur keep the similarity high (0.45 and more on the test cards, mostly above 0.6); different cards are almost always below 0.5. Pure Kotlin.
 */
class CardFingerprint private constructor(private val grey: FloatArray, private val colour: FloatArray) {

    /** False for a flat picture (a dark or empty crop): it says nothing about the card, so it is never used to tell cards apart. */
    val informative: Boolean = grey.any { it != 0f }

    /** 1 = identical shape, about 0 = unrelated. */
    fun similarity(other: CardFingerprint): Float {
        return GREY_WEIGHT * dot(grey, other.grey) / grey.size + COLOUR_WEIGHT * dot(colour, other.colour) / colour.size
    }

    companion object {
        private const val GRID = 16
        private const val COLOUR_GRID = 4
        private const val GREY_WEIGHT = 0.7f
        private const val COLOUR_WEIGHT = 0.3f
        private const val LEFT = 0.10f
        private const val TOP = 0.18f
        private const val RIGHT = 0.90f
        private const val BOTTOM = 0.62f

        fun of(crop: RgbImage): CardFingerprint {
            val grid = FloatArray(GRID * GRID * 3)
            val cellWidth = (RIGHT - LEFT) * crop.width / GRID
            val cellHeight = (BOTTOM - TOP) * crop.height / GRID
            for (row in 0 until GRID) {
                val rowStart = max(0, (TOP * crop.height + row * cellHeight).toInt())
                val rowEnd = min(crop.height, max(rowStart + 1, (TOP * crop.height + (row + 1) * cellHeight).toInt()))
                for (column in 0 until GRID) {
                    val columnStart = max(0, (LEFT * crop.width + column * cellWidth).toInt())
                    val columnEnd = min(crop.width, max(columnStart + 1, (LEFT * crop.width + (column + 1) * cellWidth).toInt()))
                    for (channel in 0 until 3) {
                        var sum = 0
                        var count = 0
                        for (y in rowStart until rowEnd) {
                            for (x in columnStart until columnEnd) {
                                sum += crop.channelValue(x, y, channel)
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
            return CardFingerprint(normalise(grey), normalise(colour))
        }

        private fun dot(first: FloatArray, second: FloatArray): Float {
            var sum = 0f
            for (index in first.indices) {
                sum += first[index] * second[index]
            }
            return sum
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
            val deviation = sqrt(variance / values.size)
            if (deviation < FLAT) {
                return FloatArray(values.size)            // a flat picture resembles nothing
            }
            return FloatArray(values.size) { (values[it] - mean) / deviation }
        }

        private const val FLAT = 1e-3f
    }
}
