package io.github.j0celyn22.potofgreedmanager.pipeline

/**
 * Detector pre-processing.
 * SRC: 6_onnx_pipeline.py letterbox() = ultralytics LetterBox(auto=False, center=True, scaleup=True)
 * + scale_boxes() parameters. The ONNX is the static 640x640 export, so the canvas is always full size.
 * Python round() is banker's rounding: Math.rint is used everywhere, never Math.round.
 */
object Letterbox {
    const val SIZE = 640
    const val PAD_VALUE = 114

    /** blob = float32 CHW RGB in [0, 1], 3 * 640 * 640 values. gain/pad map 640-space back to the frame. */
    class Result(val blob: FloatArray, val gainX: Float, val gainY: Float, val padX: Int, val padY: Int)

    fun apply(image: RgbImage): Result {
        val ratio = minOf(SIZE.toDouble() / image.height, SIZE.toDouble() / image.width)
        val newWidth = maxOf(Math.rint(image.width * ratio).toInt(), 1)
        val newHeight = maxOf(Math.rint(image.height * ratio).toInt(), 1)
        val deltaWidth = (SIZE - newWidth) / 2.0
        val deltaHeight = (SIZE - newHeight) / 2.0
        val top = Math.rint(deltaHeight - 0.1).toInt()
        val bottom = Math.rint(deltaHeight + 0.1).toInt()
        val left = Math.rint(deltaWidth - 0.1).toInt()
        val right = Math.rint(deltaWidth + 0.1).toInt()
        check(newWidth + left + right == SIZE && newHeight + top + bottom == SIZE) { "letterbox does not fill the canvas" }

        val resized = if (newWidth == image.width && newHeight == image.height) {
            image
        } else {
            Cv2Resize.bilinear(image, newWidth, newHeight)
        }

        val plane = SIZE * SIZE
        val blob = FloatArray(3 * plane)
        blob.fill(PAD_VALUE / 255f)
        for (row in 0 until newHeight) {
            for (column in 0 until newWidth) {
                val targetIndex = (row + top) * SIZE + column + left
                for (channelIndex in 0 until 3) {
                    blob[channelIndex * plane + targetIndex] = resized.channelValue(column, row, channelIndex) / 255f
                }
            }
        }
        return Result(
            blob = blob,
            gainX = (newWidth.toDouble() / image.width).toFloat(),
            gainY = (newHeight.toDouble() / image.height).toFloat(),
            padX = left,
            padY = top,
        )
    }
}

/**
 * SRC: OpenCV cv::resize, INTER_LINEAR, 8-bit (fixed point: 11-bit weights, horizontal pass kept as int,
 * vertical pass rounded with a 22-bit shift). Reproduced to stay close to the Python reference.
 */
internal object Cv2Resize {
    private const val WEIGHT_BITS = 11
    private const val WEIGHT_SCALE = 1 shl WEIGHT_BITS

    private class Axis(val first: IntArray, val second: IntArray, val weightFirst: IntArray, val weightSecond: IntArray)

    private fun buildAxis(sourceSize: Int, targetSize: Int): Axis {
        val scale = sourceSize.toDouble() / targetSize
        val first = IntArray(targetSize)
        val second = IntArray(targetSize)
        val weightFirst = IntArray(targetSize)
        val weightSecond = IntArray(targetSize)
        for (index in 0 until targetSize) {
            val position = ((index + 0.5) * scale - 0.5).toFloat()
            var base = Math.floor(position.toDouble()).toInt()
            var fraction = position - base
            if (base < 0) {
                base = 0
                fraction = 0f
            }
            if (base >= sourceSize - 1) {
                base = sourceSize - 1
                fraction = 0f
            }
            first[index] = base
            second[index] = minOf(base + 1, sourceSize - 1)
            weightFirst[index] = Math.rint(((1f - fraction) * WEIGHT_SCALE).toDouble()).toInt()
            weightSecond[index] = Math.rint((fraction * WEIGHT_SCALE).toDouble()).toInt()
        }
        return Axis(first, second, weightFirst, weightSecond)
    }

    fun bilinear(source: RgbImage, targetWidth: Int, targetHeight: Int): RgbImage {
        val columns = buildAxis(source.width, targetWidth)
        val rows = buildAxis(source.height, targetHeight)
        val data = source.pixels
        val output = ByteArray(targetWidth * targetHeight * 3)
        var outputIndex = 0
        for (row in 0 until targetHeight) {
            val rowOffsetFirst = rows.first[row] * source.width
            val rowOffsetSecond = rows.second[row] * source.width
            for (column in 0 until targetWidth) {
                val indexFirstA = (rowOffsetFirst + columns.first[column]) * 3
                val indexFirstB = (rowOffsetFirst + columns.second[column]) * 3
                val indexSecondA = (rowOffsetSecond + columns.first[column]) * 3
                val indexSecondB = (rowOffsetSecond + columns.second[column]) * 3
                for (channelIndex in 0 until 3) {
                    val horizontalFirst = columns.weightFirst[column] * (data[indexFirstA + channelIndex].toInt() and 0xFF) +
                        columns.weightSecond[column] * (data[indexFirstB + channelIndex].toInt() and 0xFF)
                    val horizontalSecond = columns.weightFirst[column] * (data[indexSecondA + channelIndex].toInt() and 0xFF) +
                        columns.weightSecond[column] * (data[indexSecondB + channelIndex].toInt() and 0xFF)
                    val value = (rows.weightFirst[row] * horizontalFirst + rows.weightSecond[row] * horizontalSecond +
                        (1 shl 21)) shr 22
                    output[outputIndex] = value.coerceIn(0, 255).toByte()
                    outputIndex++
                }
            }
        }
        return RgbImage(targetWidth, targetHeight, output)
    }
}
