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
}
