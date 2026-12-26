package io.github.j0celyn22.potofgreedmanager.display

/**
 * The Cardmarket price of a card for the sheet (`[S4-M134]`). A price of 0 means that the card is not sold on Cardmarket at the moment: it is shown as
 * "0" (never hidden) and greyed, `isZero`. Anything that is not a number is no price. Pure Kotlin.
 */
class CardPrice(val amount: String, val isZero: Boolean) {
    /** The price on one line, for the accessibility text and the tests: `0.35€`, `0€`. */
    val text: String
        get() = amount + CURRENCY

    companion object {
        const val CURRENCY = "€"

        /** `raw` is the stored `cardmarket_price` (`0.35`, `0.00`, `0.0`), null when the store has none. */
        fun from(raw: String?): CardPrice? {
            val trimmed = raw?.trim()
            if (trimmed.isNullOrEmpty()) {
                return null
            }
            val value = trimmed.toDoubleOrNull() ?: return null
            if (value.isNaN() || value.isInfinite() || value < 0.0) {
                return null
            }
            return if (value == 0.0) CardPrice("0", true) else CardPrice(trimmed, false)
        }
    }
}
