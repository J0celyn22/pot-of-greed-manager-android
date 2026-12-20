package io.github.j0celyn22.potofgreedmanager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.j0celyn22.potofgreedmanager.carddata.CardImageSource
import io.github.j0celyn22.potofgreedmanager.carddata.ImageSize
import io.github.j0celyn22.potofgreedmanager.pipeline.ArtworkGuess
import io.github.j0celyn22.potofgreedmanager.pipeline.ArtworkMatcher
import io.github.j0celyn22.potofgreedmanager.pipeline.RgbImage

/**
 * The Android side of the artwork matcher (docs/spec/mobile-display.md, section 6, `[S4-108]`): reads the images of a card's artworks that are already on the
 * phone, decodes them and runs ArtworkMatcher. It never downloads anything. Blocking: call it off the main thread.
 */
class ArtworkGuesser(private val images: CardImageSource) {

    /** Whether every artwork image is on the phone (small size, else full size), so that the guess can be made. */
    fun canGuess(imageIds: List<String>): Boolean {
        return imageIds.size >= 2 && imageIds.all { images.holds(it, ImageSize.SMALL) || images.holds(it, ImageSize.FULL) }
    }

    /** The guess for the upright crop, or null when an image is missing or cannot be decoded. */
    fun guess(upright: RgbImage, imageIds: List<String>): ArtworkGuess? {
        val references = ArrayList<RgbImage>()
        for (imageId in imageIds) {
            val bytes = images.loadHeld(imageId, ImageSize.SMALL) ?: images.loadHeld(imageId, ImageSize.FULL) ?: return null
            references.add(decode(bytes) ?: return null)
        }
        return ArtworkMatcher.match(upright, references)
    }

    private fun decode(bytes: ByteArray): RgbImage? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) {
            return null
        }
        val options = BitmapFactory.Options()
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_REFERENCE_WIDTH) {
            sample *= 2
        }
        options.inSampleSize = sample
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return toRgbImage(bitmap)
    }

    private fun toRgbImage(bitmap: Bitmap): RgbImage {
        val width = bitmap.width
        val height = bitmap.height
        val argb = IntArray(width * height)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        val pixels = ByteArray(width * height * 3)
        for (index in argb.indices) {
            val colour = argb[index]
            pixels[index * 3] = (colour shr 16).toByte()
            pixels[index * 3 + 1] = (colour shr 8).toByte()
            pixels[index * 3 + 2] = colour.toByte()
        }
        bitmap.recycle()
        return RgbImage(width, height, pixels)
    }

    private companion object {
        /** The small images are 168 px wide; a full image is reduced to about this width. */
        const val MAX_REFERENCE_WIDTH = 200
    }
}
