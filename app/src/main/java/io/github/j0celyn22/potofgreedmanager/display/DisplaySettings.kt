package io.github.j0celyn22.potofgreedmanager.display

import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog

/** SINGLE: one card at a time, sheet open. BINDER: many cards in view, camera first, sheet closed to a strip, marks on the boxes. */
enum class DisplayMode { SINGLE, BINDER }

/** Up to two card name languages (codes of the card pack). secondaryLanguage == null: only one language is shown. */
data class DisplaySettings(
    val primaryLanguage: String = "fr",
    val secondaryLanguage: String? = "en",
)

/** The names shown for a card: primary always, secondary only when it exists and differs from the primary. */
class CardNames(val primary: String, val secondary: String?)

object CardNaming {
    private const val FALLBACK_LANGUAGE = "en"

    /** Primary: pack name in the primary language, else English, else the name of the classifier label. */
    fun resolve(passcode: String, labelName: String, database: CardCatalog?, settings: DisplaySettings): CardNames {
        if (database == null) {
            return CardNames(labelName, null)
        }
        val primary = database.name(passcode, settings.primaryLanguage)
            ?: database.name(passcode, FALLBACK_LANGUAGE)
            ?: labelName
        val secondaryLanguage = settings.secondaryLanguage
        val secondary = if (secondaryLanguage == null) null else database.name(passcode, secondaryLanguage)
        return CardNames(primary, secondary?.takeIf { it != primary })
    }
}
