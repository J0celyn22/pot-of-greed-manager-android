package io.github.j0celyn22.potofgreedmanager.wanted

/** Reads an imported list file: the compact OuicheList (`#OuicheList compact format N`, first line). Pure Kotlin. */
object WantedListReader {
    fun isCompact(text: String): Boolean {
        return text.removePrefix("\uFEFF").trimStart().startsWith("#OuicheList compact")
    }

    /**
     * resolver: print codes and image ids to pass codes (null = none available yet: those lines are returned as unresolved and a later call with a
     * resolver finds them; entry indexes do not change, see CompactListConverter). exportedAt: the compact format carries no date, give the date of the file.
     * Throws WantedListException when the file is not a compact OuicheList.
     */
    fun parse(text: String, resolver: CodeResolver?, exportedAt: String): WantedList {
        return CompactListConverter.toWantedList(CompactListParser.parse(text), exportedAt, resolver)
    }
}
