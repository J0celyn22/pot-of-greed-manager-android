package io.github.j0celyn22.potofgreedmanager.carddata

/** SMALL = thumbnail (about 168 px wide), FULL = the whole card image. */
enum class ImageSize { SMALL, FULL }

/** Gives the bytes of a card image (JPEG, PNG or WebP, decoded by the platform). */
interface CardImageSource {
    /** The image of this id in the preferred size, else in the other size, else null. */
    fun load(imageId: String, preferred: ImageSize): ByteArray?

    /** Whether the image of this id is already on the phone in this size (never downloads). The default knows nothing. */
    fun holds(imageId: String, size: ImageSize): Boolean {
        return false
    }

    /** The bytes of the image in this size when it is already on the phone, else null. Never downloads (the artwork matcher must not use the network). */
    fun loadHeld(imageId: String, size: ImageSize): ByteArray? {
        return null
    }
}
