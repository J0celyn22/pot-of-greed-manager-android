package io.github.j0celyn22.potofgreedmanager.carddata

/** SMALL = thumbnail (about 168 px wide), FULL = the whole card image. */
enum class ImageSize { SMALL, FULL }

/** Gives the bytes of a card image (JPEG, PNG or WebP, decoded by the platform). */
interface CardImageSource {
    /** The image of this id in the preferred size, else in the other size, else null. */
    fun load(imageId: String, preferred: ImageSize): ByteArray?
}
