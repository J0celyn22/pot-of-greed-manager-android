package io.github.j0celyn22.potofgreedmanager.wanted

enum class WantedStatus { MISSING, SUBSTANDARD }

/** Where a wanted card comes from on the Desktop: collection and/or deck (collection == null: standalone deck; deck == null: the collection's own cards). */
class WantedOrigin(val collection: String?, val deck: String?)

/** An owned copy that does not fill a wanted slot (status substandard): its own condition and rarity, null = unknown. */
class WantedOwnedCopy(val condition: String?, val rarity: String?)

/**
 * One line of the compact OuicheList: copies still wanted of one card (passcode) with the artwork, condition, rarity and edition the
 * Desktop requires. count = the Desktop's OuicheList count for that line; origins and ownedCopies are empty until a detailed file is attached.
 * artwork == null: any artwork. condition == null / rarity == null / printCode == null: no requirement.
 * printCode: the specific edition wanted; shown as text, never checked by the scanner (it identifies the card, not the edition).
 */
class WantedEntry(
    val index: Int,
    val passcode: String,
    val artwork: Int?,
    val count: Int,
    val condition: String?,
    val rarity: String?,
    val printCode: String?,
    val status: WantedStatus,
    val origins: List<WantedOrigin>,
    val ownedCopies: List<WantedOwnedCopy>,
)

/**
 * The imported list (the compact OuicheList). exportedAt = the date of the file; skippedEntries = lines of the file that could not be read (also in
 * `problems`); `unresolved` = lines whose code gives no pass code.
 */
class WantedList(
    val exportedAt: String,
    val entries: List<WantedEntry>,
    val skippedEntries: Int,
    /** Lines whose code gives no pass code (shown to the user, never dropped). */
    val unresolved: List<UnresolvedLine> = emptyList(),
    /** Lines that could not be read at all (the text and the reason are kept). */
    val problems: List<CompactProblem> = emptyList(),
    /** Messages about the file as a whole (for example a newer format than the app knows). */
    val notes: List<String> = emptyList(),
    /** True when a detailed file was attached (origins and owned copies). */
    val hasDetails: Boolean = false,
) {
    private val entriesByPasscode: Map<String, List<WantedEntry>> = entries.groupBy { it.passcode }

    /** The entries wanted for this card; empty = the card is not in the list. The passcode is normalised like in the parser. */
    fun entriesForPasscode(passcode: String): List<WantedEntry> {
        return entriesByPasscode[Passcodes.normalize(passcode)] ?: emptyList()
    }

    fun totalCopies(): Int {
        return entries.sumOf { it.count }
    }

    /** Copies wanted whose code gives no pass code: the scanner can never match them. */
    fun unresolvedCopies(): Int {
        return unresolved.sumOf { it.line.count }
    }
}
