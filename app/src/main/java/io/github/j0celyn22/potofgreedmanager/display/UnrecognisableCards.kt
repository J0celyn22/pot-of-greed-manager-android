package io.github.j0celyn22.potofgreedmanager.display

import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog
import io.github.j0celyn22.potofgreedmanager.scan.CardLabel
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.Passcodes

/**
 * Wanted cards the classifier can never identify (its labels.json has no label for the passcode, typically recent cards). A label may carry the code of an alternate
 * artwork: with a catalog, label codes are first brought back to the card's main pass code (the one the list uses).
 */
object UnrecognisableCards {

    /** The distinct passcodes of the list (file order) that have no classifier label. Empty when the labels are not loaded yet. */
    fun find(wantedList: WantedList?, labels: List<String>, catalog: CardCatalog? = null): List<String> {
        if (wantedList == null || labels.isEmpty()) {
            return emptyList()
        }
        val known = HashSet<String>(labels.size * 2)
        for (label in labels) {
            known.add(Passcodes.normalize(IdentifiedCards.mainPasscode(CardLabel.parse(label).passcode, catalog)))
        }
        return wantedList.entries.map { it.passcode }.distinct().filter { it !in known }
    }
}
