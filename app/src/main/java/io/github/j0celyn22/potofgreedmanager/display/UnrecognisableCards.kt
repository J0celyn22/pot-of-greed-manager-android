package io.github.j0celyn22.potofgreedmanager.display

import io.github.j0celyn22.potofgreedmanager.scan.CardLabel
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListParser

/** Wanted cards the classifier can never identify (its labels.json has no label for the passcode, typically recent cards). */
object UnrecognisableCards {

    /** The distinct passcodes of the list (file order) that have no classifier label. Empty when the labels are not loaded yet. */
    fun find(wantedList: WantedList?, labels: List<String>): List<String> {
        if (wantedList == null || labels.isEmpty()) {
            return emptyList()
        }
        val known = HashSet<String>(labels.size * 2)
        for (label in labels) {
            known.add(WantedListParser.normalizePasscode(CardLabel.parse(label).passcode))
        }
        return wantedList.entries.map { it.passcode }.distinct().filter { it !in known }
    }
}
