package io.github.j0celyn22.potofgreedmanager.wanted

/**
 * Finds the pass code (the number at the end of the classifier label) of a card code of the compact file: a print code
 * ("LOB-EN005") through the print code table, or an artwork image id that is not the card's main pass code.
 * Returns null when the code is unknown.
 */
fun interface CodeResolver {
    fun passcodeFor(code: String): String?
}

/** A line of the compact file whose code gives no pass code (unknown print code, the text "null", ...): shown, never dropped. */
class UnresolvedLine(val line: CompactLine)

object CompactListConverter {
    /**
     * Turns a compact file into the list the scanner uses. Digits-only codes are pass codes (leading zeros removed;
     * the resolver may still map an artwork image id to the main pass code). Other codes go through the resolver; those
     * it does not know are returned in WantedList.unresolved. exportedAt = the date to show (the file has none).
     */
    fun toWantedList(compact: CompactList, exportedAt: String, resolver: CodeResolver?): WantedList {
        val entries = ArrayList<WantedEntry>()
        val unresolved = ArrayList<UnresolvedLine>()
        for ((position, line) in compact.lines.withIndex()) {
            val passcode = passcodeOf(line.code, resolver)
            if (passcode == null) {
                unresolved.add(UnresolvedLine(line))
                continue
            }
            entries.add(
                WantedEntry(
                    // The position of the line in the file, not among the resolved lines: validated counts are stored by this number, and a later
                    // update that resolves one more line must not move the others.
                    index = position,
                    passcode = passcode,
                    artwork = line.artwork,
                    count = line.count,
                    condition = line.condition,
                    rarity = line.rarity,
                    printCode = null,
                    status = if (line.section == CompactSection.MISSING) WantedStatus.MISSING else WantedStatus.SUBSTANDARD,
                    origins = emptyList(),
                    ownedCopies = emptyList(),
                ),
            )
        }
        return WantedList(
            exportedAt = exportedAt,
            entries = entries,
            skippedEntries = compact.problems.size,
            skippedAtExport = 0,
            unresolved = unresolved,
            problems = compact.problems,
        )
    }

    private fun passcodeOf(code: String, resolver: CodeResolver?): String? {
        if (code.all { it in '0'..'9' }) {
            val normalised = WantedListParser.normalizePasscode(code)
            if (normalised == "0") {
                return null
            }
            return resolver?.passcodeFor(normalised)?.let { WantedListParser.normalizePasscode(it) } ?: normalised
        }
        val resolved = resolver?.passcodeFor(code) ?: return null
        val normalised = WantedListParser.normalizePasscode(resolved)
        return if (normalised.isNotEmpty() && normalised.all { it in '0'..'9' } && normalised != "0") normalised else null
    }
}
