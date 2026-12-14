package io.github.j0celyn22.potofgreedmanager.pipeline

/** Which way the 224x224 crop must be turned to be upright (names as in Draw2: none | cw | ccw | 180). */
enum class CropOrientation(val tag: String) {
    NONE("none"),
    HALF_TURN("180"),
    COUNTER_CLOCKWISE("ccw"),
    CLOCKWISE("cw"),
}

/**
 * Crop + rotation.
 * SRC: draw.py process(): getPerspectiveTransform(box corners -> output_pts) + warpPerspective(INTER_LINEAR),
 * output 224x224. The sampling mimics OpenCV's fixed-point warpPerspective/remap (1/32 pixel coordinates,
 * 15-bit weights, constant black border) to stay close to the Python reference.
 */
object PerspectiveCrop {
    const val SIZE = 224
    private const val TAB_BITS = 5
    private const val TAB_SIZE = 1 shl TAB_BITS
    private const val COEF_BITS = 15
    private const val COEF_SCALE = 1 shl COEF_BITS

    /** 32 x 32 sub-pixel positions x 4 weights (w00, w01, w10, w11). SRC: OpenCV initInterTab2D, bilinear. */
    private val weightTable: IntArray = buildWeightTable()

    private fun buildWeightTable(): IntArray {
        val table = IntArray(TAB_SIZE * TAB_SIZE * 4)
        val step = 1f / TAB_SIZE
        for (yIndex in 0 until TAB_SIZE) {
            val fractionY = yIndex * step
            val weightsY = floatArrayOf(1f - fractionY, fractionY)
            for (xIndex in 0 until TAB_SIZE) {
                val fractionX = xIndex * step
                val weightsX = floatArrayOf(1f - fractionX, fractionX)
                val base = (yIndex * TAB_SIZE + xIndex) * 4
                var sum = 0
                for (kY in 0..1) {
                    for (kX in 0..1) {
                        val weight = Math.rint((weightsY[kY] * weightsX[kX] * COEF_SCALE).toDouble()).toInt()
                        table[base + kY * 2 + kX] = weight
                        sum += weight
                    }
                }
                if (sum != COEF_SCALE) {
                    val difference = sum - COEF_SCALE
                    var minIndex = 0
                    var maxIndex = 0
                    for (index in 0..3) {
                        if (table[base + index] < table[base + minIndex]) {
                            minIndex = index
                        } else if (table[base + index] > table[base + maxIndex]) {
                            maxIndex = index
                        }
                    }
                    if (difference < 0) {
                        table[base + maxIndex] -= difference
                    } else {
                        table[base + minIndex] -= difference
                    }
                }
            }
        }
        return table
    }

    /**
     * corners = 8 floats in the order of ObbDecoder.corners (pt1..pt4 map to crop (224,224), (224,0), (0,0), (0,224)).
     * Returns null when the corners are degenerate (singular transform).
     */
    fun warp(image: RgbImage, corners: FloatArray): RgbImage? {
        val last = (SIZE).toDouble()
        val destination = doubleArrayOf(last, last, last, 0.0, 0.0, 0.0, 0.0, last)
        // Solve the transform crop -> frame directly (OpenCV solves frame -> crop, then inverts it).
        val matrix = solveHomography(destination, DoubleArray(8) { corners[it].toDouble() }) ?: return null

        val output = ByteArray(SIZE * SIZE * 3)
        var outputIndex = 0
        for (row in 0 until SIZE) {
            val rowX = matrix[1] * row + matrix[2]
            val rowY = matrix[4] * row + matrix[5]
            val rowW = matrix[7] * row + matrix[8]
            for (column in 0 until SIZE) {
                val denominator = rowW + matrix[6] * column
                val factor = if (denominator != 0.0) TAB_SIZE / denominator else 0.0
                val fixedX = Math.rint(((rowX + matrix[0] * column) * factor).coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble())).toInt()
                val fixedY = Math.rint(((rowY + matrix[3] * column) * factor).coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble())).toInt()
                val sourceX = fixedX shr TAB_BITS
                val sourceY = fixedY shr TAB_BITS
                val tableBase = (((fixedY and (TAB_SIZE - 1)) * TAB_SIZE) + (fixedX and (TAB_SIZE - 1))) * 4
                for (channelIndex in 0 until 3) {
                    val value = weightTable[tableBase] * sample(image, sourceX, sourceY, channelIndex) +
                        weightTable[tableBase + 1] * sample(image, sourceX + 1, sourceY, channelIndex) +
                        weightTable[tableBase + 2] * sample(image, sourceX, sourceY + 1, channelIndex) +
                        weightTable[tableBase + 3] * sample(image, sourceX + 1, sourceY + 1, channelIndex)
                    output[outputIndex] = ((value + (1 shl (COEF_BITS - 1))) shr COEF_BITS).coerceIn(0, 255).toByte()
                    outputIndex++
                }
            }
        }
        return RgbImage(SIZE, SIZE, output)
    }

    /** BORDER_CONSTANT, value 0. */
    private fun sample(image: RgbImage, column: Int, row: Int, channelIndex: Int): Int {
        if (column < 0 || column >= image.width || row < 0 || row >= image.height) {
            return 0
        }
        return image.channelValue(column, row, channelIndex)
    }

    /** 3x3 homography (h33 = 1) mapping the 4 `from` points onto the 4 `to` points; null if singular. */
    private fun solveHomography(from: DoubleArray, to: DoubleArray): DoubleArray? {
        val system = Array(8) { DoubleArray(9) }
        for (point in 0 until 4) {
            val x = from[2 * point]
            val y = from[2 * point + 1]
            val u = to[2 * point]
            val v = to[2 * point + 1]
            system[2 * point] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * u, -y * u, u)
            system[2 * point + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * v, -y * v, v)
        }
        for (column in 0 until 8) {
            var pivotRow = column
            for (row in column + 1 until 8) {
                if (Math.abs(system[row][column]) > Math.abs(system[pivotRow][column])) {
                    pivotRow = row
                }
            }
            if (Math.abs(system[pivotRow][column]) < 1e-12) {
                return null
            }
            val swap = system[column]
            system[column] = system[pivotRow]
            system[pivotRow] = swap
            for (row in column + 1 until 8) {
                val factor = system[row][column] / system[column][column]
                for (index in column until 9) {
                    system[row][index] -= factor * system[column][index]
                }
            }
        }
        val solution = DoubleArray(9)
        for (row in 7 downTo 0) {
            var sum = system[row][8]
            for (index in row + 1 until 8) {
                sum -= system[row][index] * solution[index]
            }
            solution[row] = sum / system[row][row]
        }
        solution[8] = 1.0
        return solution
    }

    /**
     * SRC: draw.py `roi = cv2.rotate(roi, rotation)`. The Draw2 clockwise bug (never rotated) is NOT reproduced:
     * the geometry mode of 6_onnx_pipeline.py calls apply_rotation(fix_clockwise=True), so CLOCKWISE rotates.
     */
    fun rotate(crop: RgbImage, orientation: CropOrientation): RgbImage {
        if (orientation == CropOrientation.NONE) {
            return crop
        }
        val size = crop.width
        val output = ByteArray(crop.pixels.size)
        for (row in 0 until size) {
            for (column in 0 until size) {
                val sourceColumn: Int
                val sourceRow: Int
                when (orientation) {
                    CropOrientation.CLOCKWISE -> {          // cv2.ROTATE_90_CLOCKWISE: dst(i, j) = src(n-1-j, i)
                        sourceRow = size - 1 - column
                        sourceColumn = row
                    }
                    CropOrientation.COUNTER_CLOCKWISE -> {  // cv2.ROTATE_90_COUNTERCLOCKWISE: dst(i, j) = src(j, n-1-i)
                        sourceRow = column
                        sourceColumn = size - 1 - row
                    }
                    else -> {                               // cv2.ROTATE_180
                        sourceRow = size - 1 - row
                        sourceColumn = size - 1 - column
                    }
                }
                for (channelIndex in 0 until 3) {
                    output[(row * size + column) * 3 + channelIndex] =
                        crop.pixels[(sourceRow * size + sourceColumn) * 3 + channelIndex]
                }
            }
        }
        return RgbImage(size, size, output)
    }

    /**
     * SRC: 6_onnx_pipeline.py candidate_tags. The crop x axis is the box w side. h > w: the long axis of the card is
     * vertical, so the crop is upright or upside-down. Otherwise the card top is on the left (CLOCKWISE) or the
     * right (COUNTER_CLOCKWISE). The box cannot tell which: both are tried, in this order.
     */
    fun candidateOrientations(box: OrientedBox): List<CropOrientation> {
        return if (box.height > box.width) {
            listOf(CropOrientation.NONE, CropOrientation.HALF_TURN)
        } else {
            listOf(CropOrientation.COUNTER_CLOCKWISE, CropOrientation.CLOCKWISE)
        }
    }
}
