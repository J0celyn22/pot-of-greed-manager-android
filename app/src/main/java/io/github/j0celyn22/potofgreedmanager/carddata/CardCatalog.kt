package io.github.j0celyn22.potofgreedmanager.carddata

/**
 * What the display needs to know about cards: names and artworks. Implemented by the card database built on the phone (IndexCatalog). Pure Kotlin.
 */
interface CardCatalog {
    val cardCount: Int

    /** The language codes the catalog has names for (the choices of the Settings). */
    val languages: List<String>

    /** The name in the language (code such as `fr`; case does not matter), or null when unknown: the caller falls back to English, then to the classifier label. */
    fun name(passcode: String, language: String): String?

    /** The image ids of the artworks in artwork order: artwork N of the OuicheList = element N - 1. Empty when the card is unknown. */
    fun artworkImageIds(passcode: String): List<String>

    /**
     * The card's main pass code for a code that may be the image id of any of its artworks (a classifier label can carry the image id of an alternate
     * artwork), or null when the catalog does not know the code. The default knows nothing, so that a catalog without image ids stays valid.
     */
    fun mainPasscode(code: String): String? {
        return null
    }

    /** The Cardmarket price as written in the store (`0.35`; `0.00` = not sold on Cardmarket now), or null when there is none. Memory only. */
    fun cardmarketPrice(passcode: String): String? {
        return null
    }
}
