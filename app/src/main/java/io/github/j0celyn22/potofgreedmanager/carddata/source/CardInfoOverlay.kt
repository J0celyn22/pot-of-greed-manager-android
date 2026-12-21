package io.github.j0celyn22.potofgreedmanager.carddata.source

/**
 * ygoprodeck answers a request with `format=genesys` (or `genesys ocg`) with the cards of that format, and adds the points to `misc_info`
 * (`genesys_points`, `genesys_ocg_points`). A second `format` replaces the first, so each format is a separate request
 * (`cardinfo.php?misc=yes&format=genesys`). The base file (`cardinfo.php?misc=yes`) stays the reference for everything; an overlay only adds facts.
 */
object CardInfoOverlay {
    /** Facts that belong to the base file: an overlay is asked at another time and must not add a second price or rarity list. */
    private val baseOnlyFacts = setOf(FactKeys.CARDMARKET_PRICE, FactKeys.RARITY_CODES)

    /**
     * For every card of the overlay: `overlay.<format> = true`; each fact the base does not have is added under its own key (the Genesys points have
     * keys of their own, so they stay `misc_info.genesys_points`); a fact the base has with **another value** is added as `<format>.<key>` so that
     * neither is lost. Cards of the overlay that the base does not know are counted in `unknown` (not added). `format` = `genesys`, `genesys_ocg`.
     */
    fun merge(base: CardInfoResult, overlay: CardInfoResult, format: String): OverlayResult {
        val overlayByPasscode = HashMap<String, SourceCard>()
        for (card in overlay.cards) {
            overlayByPasscode[card.passcode] = card
        }
        val merged = ArrayList<SourceCard>(base.cards.size)
        var matched = 0
        for (card in base.cards) {
            val extra = overlayByPasscode.remove(card.passcode)
            if (extra == null) {
                merged.add(card)
                continue
            }
            matched++
            val facts = LinkedHashMap(card.facts)
            facts["overlay.$format"] = "true"
            for ((key, value) in extra.facts) {
                if (key in baseOnlyFacts) {
                    continue
                }
                val existing = card.facts[key]
                if (existing == null) {
                    facts[key] = value
                } else if (existing != value) {
                    facts["$format.$key"] = value
                }
            }
            merged.add(SourceCard(card.passcode, card.name, card.imageIds, card.setCodes, card.konamiId, card.rarityCodes, facts))
        }
        return OverlayResult(CardInfoResult(merged, base.skipped), matched, overlayByPasscode.size)
    }
}

class OverlayResult(val result: CardInfoResult, val matched: Int, val unknown: Int)
