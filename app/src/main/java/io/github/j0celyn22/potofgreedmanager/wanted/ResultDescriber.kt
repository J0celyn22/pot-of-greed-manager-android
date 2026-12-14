package io.github.j0celyn22.potofgreedmanager.wanted

import io.github.j0celyn22.potofgreedmanager.scan.CardLabel

/**
 * One line of the result panel. entryIndex = the entry it validates (null for a message line);
 * canValidate = copies remain to validate.
 */
class ResultLine(val text: String, val entryIndex: Int?, val canValidate: Boolean)

enum class ResultKind { WANTED, DONE, NOT_WANTED, NO_LIST }

/** What the result panel shows for one identified card. WANTED = copies remain on at least one line; DONE = every line validated. */
class ResultBlock(val title: String, val kind: ResultKind, val lines: List<ResultLine>)

/**
 * Turns an identified card + the imported list + the validated counts into the texts of the result panel (English
 * placeholders). The title is the name of the classifier label: the list says what is wanted, not what a card is called.
 */
object ResultDescriber {

    fun describe(label: CardLabel, wantedList: WantedList?, validation: ValidationState): ResultBlock {
        if (wantedList == null) {
            return ResultBlock(label.name, ResultKind.NO_LIST, listOf(ResultLine("no OuicheList imported", null, false)))
        }
        val entries = wantedList.entriesForPasscode(label.passcode)
        if (entries.isEmpty()) {
            return ResultBlock(label.name, ResultKind.NOT_WANTED, listOf(ResultLine("NOT in the OuicheList", null, false)))
        }
        val lines = entries.map { entry ->
            ResultLine(describeEntry(entry, validation), entry.index, validation.remaining(entry) > 0)
        }
        if (lines.any { it.canValidate }) {
            return ResultBlock(label.name, ResultKind.WANTED, lines)
        }
        return ResultBlock(label.name, ResultKind.DONE, lines)
    }

    fun describeEntry(entry: WantedEntry, validation: ValidationState): String {
        val remaining = validation.remaining(entry)
        val parts = ArrayList<String>()
        if (remaining > 0) {
            parts.add("x$remaining left")
        } else {
            parts.add("done (${entry.count} of ${entry.count})")
        }
        parts.add(describeOrigins(entry.origins))
        if (entry.status == WantedStatus.SUBSTANDARD) {
            parts.add(describeOwnedCopies(entry.ownedCopies))
        }
        if (entry.condition != null) {
            parts.add("condition ${entry.condition} or better")
        }
        if (entry.rarity != null) {
            parts.add("rarity ${entry.rarity}")
        }
        if (entry.printCode != null) {
            parts.add("edition ${entry.printCode}")
        }
        if (entry.artwork != null) {
            parts.add("artwork #${entry.artwork} required")
        }
        return parts.joinToString(" | ")
    }

    private fun describeOwnedCopies(ownedCopies: List<WantedOwnedCopy>): String {
        if (ownedCopies.isEmpty()) {
            return "you own a lower quality copy"
        }
        val described = ownedCopies.joinToString("; ") { copy ->
            "condition ${copy.condition ?: "?"}, rarity ${copy.rarity ?: "?"}"
        }
        return "you own: $described"
    }

    private fun describeOrigins(origins: List<WantedOrigin>): String {
        if (origins.isEmpty()) {
            return "no origin"
        }
        return origins.joinToString("; ") { origin ->
            val collection = origin.collection
            val deck = origin.deck
            when {
                collection != null && deck != null -> "$collection > $deck"
                collection != null -> "$collection (collection cards)"
                else -> deck ?: ""
            }
        }
    }
}
