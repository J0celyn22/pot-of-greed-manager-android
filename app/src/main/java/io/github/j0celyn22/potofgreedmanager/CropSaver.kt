package io.github.j0celyn22.potofgreedmanager

import android.graphics.Bitmap
import io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage
import java.io.File

/**
 * Diagnostics for the artwork matcher (Settings, off by default): saves the upright crop of an identified card that has several artworks, with the scores it got, so that the
 * matcher can be tuned on real cards. The folder keeps the newest MAX_FILES pictures. Blocking: call it off the main thread.
 */
class CropSaver(private val directory: File) {

    /** `<passcode>_t<track>_a<attempt>.png` and one line in `crops.csv`: time, file, then the image id and score of each artwork. */
    fun save(trackId: Int, passcode: String, attempt: Int, crop: RgbImage, imageIds: List<String>, scores: FloatArray) {
        directory.mkdirs()
        val name = "${passcode}_t${trackId}_a$attempt.png"
        val argb = IntArray(crop.width * crop.height)
        for (index in argb.indices) {
            val red = crop.pixels[index * 3].toInt() and 0xFF
            val green = crop.pixels[index * 3 + 1].toInt() and 0xFF
            val blue = crop.pixels[index * 3 + 2].toInt() and 0xFF
            argb[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
        val bitmap = Bitmap.createBitmap(argb, crop.width, crop.height, Bitmap.Config.ARGB_8888)
        File(directory, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val line = StringBuilder(System.currentTimeMillis().toString()).append(',').append(name)
        for (index in imageIds.indices) {
            line.append(',').append(imageIds[index]).append('=').append("%.3f".format(scores.getOrElse(index) { 0f }))
        }
        File(directory, "crops.csv").appendText(line.append('\n').toString())
        prune()
    }

    private fun prune() {
        val pictures = directory.listFiles { file -> file.extension == "png" }?.sortedBy { it.lastModified() } ?: return
        for (old in pictures.take(maxOf(0, pictures.size - MAX_FILES))) {
            old.delete()
        }
    }

    private companion object {
        const val MAX_FILES = 40
    }
}
