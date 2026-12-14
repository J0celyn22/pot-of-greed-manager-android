package io.github.j0celyn22.potofgreedmanager

import io.github.j0celyn22.potofgreedmanager.pipeline.PixelSource
import java.nio.ByteBuffer

/**
 * Reads the brightness straight from the CameraX RGBA_8888 buffer, without copying it: used for the cheap scene check
 * that runs on every delivered frame. Valid only while the ImageProxy is open.
 */
class RgbaPixelSource(
    private val buffer: ByteBuffer,
    override val width: Int,
    override val height: Int,
    private val rowStrideBytes: Int,
) : PixelSource {
    override fun luma(x: Int, y: Int): Int {
        val index = y * rowStrideBytes + x * 4
        val red = buffer.get(index).toInt() and 0xFF
        val green = buffer.get(index + 1).toInt() and 0xFF
        val blue = buffer.get(index + 2).toInt() and 0xFF
        return (299 * red + 587 * green + 114 * blue) / 1000
    }
}
