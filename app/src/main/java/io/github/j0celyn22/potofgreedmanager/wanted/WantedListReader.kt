package io.github.j0celyn22.potofgreedmanager.wanted

/**
 * Reads an imported list file whatever its format: the compact OuicheList (`#OuicheList compact format N`, first line) or, until the compact reader is
 * validated on the phone, the JSON export of the Desktop (`mobile-export.md`). Pure Kotlin.
 */
object WantedListReader {
    fun isCompact(text: String): Boolean {
        return text.removePrefix("\uFEFF").trimStart().startsWith("#OuicheList compact")
    }

    /**
     * resolver: print codes and image ids to pass codes (null = none available yet: those lines are returned as unresolved and a later call with a
     * resolver finds them; entry indexes do not change, see CompactListConverter). exportedAt is only used for the compact format, which carries no
     * date: give the date of the file.
     */
    fun parse(text: String, resolver: CodeResolver?, exportedAt: String): WantedList {
        if (isCompact(text)) {
            return CompactListConverter.toWantedList(CompactListParser.parse(text), exportedAt, resolver)
        }
        return WantedListParser.parse(text)
    }
}
