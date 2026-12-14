package io.github.j0celyn22.potofgreedmanager.scan

import io.github.j0celyn22.potofgreedmanager.pipeline.PixelSource

/**
 * meanLuma = brightness of the frame. changedBlocks = blocks (of 72) whose lighting-normalised brightness moved by more
 * than the analyzer's threshold since the previous frame; maxBlockChange = the largest block change; profile[i] = number
 * of blocks above PROFILE_THRESHOLDS[i] (logged so the thresholds can be tuned offline from real recordings).
 */
class SceneReading(val meanLuma: Float, val changedBlocks: Int, val maxBlockChange: Float, val profile: IntArray)

/**
 * Cheap scene check on a 48 x 27 grid of samples, each the average of 5 x 5 pixels spaced 6 px apart (about a 27 px cell,
 * 32 000 pixel reads), grouped into 8 x 9 blocks. The frame mean is subtracted first, so a global lighting change
 * (exposure, a lamp) is NOT a change; the cell averaging makes a hand tremor (a few pixels) change the thumbnail only a
 * little, while a card entering the view changes many blocks a lot.
 */
class SceneAnalyzer(private val blockThreshold: Float) {
    private var previous: FloatArray? = null

    fun reset() {
        previous = null
    }

    fun read(source: PixelSource): SceneReading {
        val current = FloatArray(COLUMNS * ROWS)
        var sum = 0f
        for (row in 0 until ROWS) {
            val centerY = (row * 2 + 1) * source.height / (ROWS * 2)
            for (column in 0 until COLUMNS) {
                val centerX = (column * 2 + 1) * source.width / (COLUMNS * 2)
                var area = 0
                for (offsetY in -2..2) {
                    for (offsetX in -2..2) {
                        val x = (centerX + offsetX * STEP).coerceIn(0, source.width - 1)
                        val y = (centerY + offsetY * STEP).coerceIn(0, source.height - 1)
                        area += source.luma(x, y)
                    }
                }
                val luma = area / 25f
                current[row * COLUMNS + column] = luma
                sum += luma
            }
        }
        val mean = sum / current.size
        for (index in current.indices) {
            current[index] -= mean
        }
        val before = previous
        previous = current
        val profile = IntArray(PROFILE_THRESHOLDS.size)
        if (before == null) {
            return SceneReading(mean, 0, 0f, profile)
        }
        var changedBlocks = 0
        var maxChange = 0f
        for (blockRow in 0 until BLOCK_ROWS) {
            for (blockColumn in 0 until BLOCK_COLUMNS) {
                var difference = 0f
                for (rowInBlock in 0 until SAMPLES_PER_BLOCK_ROW) {
                    for (columnInBlock in 0 until SAMPLES_PER_BLOCK_COLUMN) {
                        val index = (blockRow * SAMPLES_PER_BLOCK_ROW + rowInBlock) * COLUMNS +
                            blockColumn * SAMPLES_PER_BLOCK_COLUMN + columnInBlock
                        difference += Math.abs(current[index] - before[index])
                    }
                }
                difference /= (SAMPLES_PER_BLOCK_ROW * SAMPLES_PER_BLOCK_COLUMN)
                if (difference > blockThreshold) {
                    changedBlocks++
                }
                for (index in PROFILE_THRESHOLDS.indices) {
                    if (difference > PROFILE_THRESHOLDS[index]) {
                        profile[index]++
                    }
                }
                maxChange = maxOf(maxChange, difference)
            }
        }
        return SceneReading(mean, changedBlocks, maxChange, profile)
    }

    companion object {
        val PROFILE_THRESHOLDS = floatArrayOf(6f, 10f, 15f, 20f, 25f, 30f, 40f, 60f)
        private const val COLUMNS = 48
        private const val ROWS = 27
        private const val STEP = 6
        private const val SAMPLES_PER_BLOCK_COLUMN = 6
        private const val SAMPLES_PER_BLOCK_ROW = 3
        private const val BLOCK_COLUMNS = COLUMNS / SAMPLES_PER_BLOCK_COLUMN
        private const val BLOCK_ROWS = ROWS / SAMPLES_PER_BLOCK_ROW
    }
}
