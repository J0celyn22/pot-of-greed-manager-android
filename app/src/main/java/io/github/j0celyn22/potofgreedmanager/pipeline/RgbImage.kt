package io.github.j0celyn22.potofgreedmanager.pipeline

/** Read-only access to the brightness of a frame, so that cheap scene checks do not need a converted copy of it. */
interface PixelSource {
    val width: Int
    val height: Int

    /** Brightness 0..255 of one pixel (BT.601 luma). */
    fun luma(x: Int, y: Int): Int
}

/**
 * Interleaved 8-bit RGB image, row-major, no row padding. Plain Kotlin on purpose: nothing from
 * android.* or ONNX Runtime may appear in this package, so that the pipeline can be ported to iOS.
 */
class RgbImage(override val width: Int, override val height: Int, val pixels: ByteArray) : PixelSource {

    init {
        require(width > 0 && height > 0) { "empty image" }
        require(pixels.size == width * height * 3) { "pixels.size ${pixels.size} != ${width * height * 3}" }
    }

    override fun luma(x: Int, y: Int): Int {
        return (299 * channelValue(x, y, 0) + 587 * channelValue(x, y, 1) + 114 * channelValue(x, y, 2)) / 1000
    }

    fun channelValue(column: Int, row: Int, channelIndex: Int): Int {
        return pixels[(row * width + column) * 3 + channelIndex].toInt() and 0xFF
    }

    companion object {
        /** From an RGBA_8888 buffer (CameraX ImageAnalysis RGBA output); the row stride may exceed width * 4. */
        fun fromRgba(rgba: ByteArray, width: Int, height: Int, rowStrideBytes: Int = width * 4): RgbImage {
            val pixels = ByteArray(width * height * 3)
            var target = 0
            for (row in 0 until height) {
                var source = row * rowStrideBytes
                for (column in 0 until width) {
                    pixels[target] = rgba[source]
                    pixels[target + 1] = rgba[source + 1]
                    pixels[target + 2] = rgba[source + 2]
                    target += 3
                    source += 4
                }
            }
            return RgbImage(width, height, pixels)
        }
    }
}
