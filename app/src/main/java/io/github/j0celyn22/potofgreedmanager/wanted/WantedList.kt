package io.github.j0celyn22.potofgreedmanager.wanted

enum class WantedStatus { MISSING, SUBSTANDARD }

/** Where a wanted card comes from on the Desktop: collection and/or deck (collection == null: standalone deck; deck == null: the collection's own cards). */
class WantedOrigin(val collection: String?, val deck: String?)

/** An owned copy that does not fill a wanted slot (status substandard): its own condition and rarity, null = unknown. */
class WantedOwnedCopy(val condition: String?, val rarity: String?)

/**
 * One line of the mobile export: copies still wanted of one card (passcode) with the artwork, condition and rarity the
 * Desktop requires. count = the Desktop's OuicheList count for that line; origins = where the card is wanted (information only,
 * not a split of count). See docs/spec/mobile-export.md.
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
 * The imported list. skippedEntries = entries of the file that were invalid and ignored;
 * skippedAtExport = cards the Desktop could not export (no passcode), as declared in the file.
 */
class WantedList(
    val exportedAt: String,
    val entries: List<WantedEntry>,
    val skippedEntries: Int,
    val skippedAtExport: Int,
    /** Version of the Desktop card database the list was exported with (optional field of the file), to compare with the card pack. */
    val cardDataVersion: String? = null,
    /** Compact file only: lines whose code gives no pass code (shown to the user, never dropped). */
    val unresolved: List<UnresolvedLine> = emptyList(),
    /** Compact file only: lines that could not be read at all (the text and the reason are kept). */
    val problems: List<CompactProblem> = emptyList(),
) {
    private val entriesByPasscode: Map<String, List<WantedEntry>> = entries.groupBy { it.passcode }

    /** The entries wanted for this card; empty = the card is not in the list. The passcode is normalised like in the parser. */
    fun entriesForPasscode(passcode: String): List<WantedEntry> {
        return entriesByPasscode[WantedListParser.normalizePasscode(passcode)] ?: emptyList()
    }

    fun totalCopies(): Int {
        return entries.sumOf { it.count }
    }

    /** Copies wanted whose code gives no pass code: the scanner can never match them. */
    fun unresolvedCopies(): Int {
        return unresolved.sumOf { it.line.count }
    }
}

/** Reads the file described in docs/spec/mobile-export.md. */
object WantedListParser {
    const val FORMAT = "pot-of-greed-ouichelist-mobile"
    const val SUPPORTED_VERSION = 1L

    /** Passcodes are compared as decimal strings without leading zeros. */
    fun normalizePasscode(passcode: String): String {
        val trimmed = passcode.trim().trimStart('0')
        if (trimmed.isEmpty() && passcode.isNotBlank()) {
            return "0"
        }
        return trimmed
    }

    fun parse(text: String): WantedList {
        val root = MiniJson.parse(text) as? Map<*, *> ?: throw WantedListException("the file is not a JSON object")
        if (root["format"] != FORMAT) {
            throw WantedListException("not an OuicheList mobile export (format field missing or different)")
        }
        val version = root["format_version"] as? Long ?: throw WantedListException("format_version missing")
        if (version > SUPPORTED_VERSION) {
            throw WantedListException("file format version $version is newer than this app supports ($SUPPORTED_VERSION): update the app")
        }
        if (version < 1) {
            throw WantedListException("invalid format_version $version")
        }
        val exportedAt = root["exported_at"] as? String ?: throw WantedListException("exported_at missing")
        val rawEntries = root["entries"] as? List<*> ?: throw WantedListException("entries missing")
        val skippedAtExport = (root["skipped_without_passcode"] as? Long)?.toInt() ?: 0
        val entries = ArrayList<WantedEntry>()
        var skipped = 0
        for ((position, rawEntry) in rawEntries.withIndex()) {
            val entry = parseEntry(position, rawEntry)
            if (entry == null) {
                skipped++
            } else {
                entries.add(entry)
            }
        }
        val cardDataVersion = (root["card_data_version"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        return WantedList(exportedAt, entries, skipped, skippedAtExport, cardDataVersion)
    }

    private fun parseEntry(position: Int, rawEntry: Any?): WantedEntry? {
        val entry = rawEntry as? Map<*, *> ?: return null
        val passcode = normalizePasscode(entry["passcode"] as? String ?: return null)
        if (passcode.isEmpty() || !passcode.all { it in '0'..'9' }) {
            return null
        }
        val count = (entry["count"] as? Long) ?: return null
        if (count < 1 || count > MAXIMUM_COUNT) {
            return null
        }
        val rawArtwork = entry["artwork"]
        var artwork: Int? = null
        if (rawArtwork != null) {
            if (rawArtwork !is Long || rawArtwork < 1 || rawArtwork > MAXIMUM_ARTWORK) {
                return null
            }
            artwork = rawArtwork.toInt()
        }
        val status = when (entry["status"]) {
            "missing" -> WantedStatus.MISSING
            "substandard" -> WantedStatus.SUBSTANDARD
            else -> return null
        }
        return WantedEntry(
            index = position,
            passcode = passcode,
            artwork = artwork,
            count = count.toInt(),
            condition = (entry["condition"] as? String)?.takeIf { it.isNotBlank() },
            rarity = (entry["rarity"] as? String)?.takeIf { it.isNotBlank() },
            printCode = (entry["print_code"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            status = status,
            origins = parseOrigins(entry["origins"]),
            ownedCopies = parseOwnedCopies(entry["owned"]),
        )
    }

    private fun parseOrigins(rawOrigins: Any?): List<WantedOrigin> {
        val origins = ArrayList<WantedOrigin>()
        for (rawOrigin in rawOrigins as? List<*> ?: return origins) {
            val origin = rawOrigin as? Map<*, *> ?: continue
            val collection = (origin["collection"] as? String)?.takeIf { it.isNotBlank() }
            val deck = (origin["deck"] as? String)?.takeIf { it.isNotBlank() }
            if (collection != null || deck != null) {
                origins.add(WantedOrigin(collection, deck))
            }
        }
        return origins
    }

    private fun parseOwnedCopies(rawCopies: Any?): List<WantedOwnedCopy> {
        val copies = ArrayList<WantedOwnedCopy>()
        for (rawCopy in rawCopies as? List<*> ?: return copies) {
            val copy = rawCopy as? Map<*, *> ?: continue
            val condition = (copy["condition"] as? String)?.takeIf { it.isNotBlank() }
            val rarity = (copy["rarity"] as? String)?.takeIf { it.isNotBlank() }
            copies.add(WantedOwnedCopy(condition, rarity))
        }
        return copies
    }

    private const val MAXIMUM_COUNT = 999L
    private const val MAXIMUM_ARTWORK = 99L
}
