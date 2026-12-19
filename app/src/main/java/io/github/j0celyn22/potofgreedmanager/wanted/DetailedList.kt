package io.github.j0celyn22.potofgreedmanager.wanted

enum class SlotStatus { MISSING, OWNED, SUBSTANDARD }

/**
 * One wanted slot of the detailed file. collection == null: standalone deck; deck == null: the collection's own cards.
 * artwork == null: any artwork. ownedCondition / ownedRarity: the owned copy of a substandard slot.
 */
class DetailedSlot(
    val lineNumber: Int,
    val collection: String?,
    val deck: String?,
    val code: String,
    val artwork: Int?,
    val status: SlotStatus,
    val condition: String?,
    val rarity: String?,
    val ownedCondition: String?,
    val ownedRarity: String?,
)

/** The content of a detailed file. The "Available cards" are not kept: the phone does not use them yet. */
class DetailedList(
    val slots: List<DetailedSlot>,
    val problems: List<CompactProblem>,
    /** The text of the `#saved` line, null when the file has none. */
    val savedStamp: String?,
    val warnings: List<String>,
)

/**
 * Reads OuicheListDetailed.txt, format 3 (docs/spec/ouichelist.md, "Saved files: grammar"). The whole file is refused when the first line is not
 * the format line, when the format is older than 3, or when the `#Available` section is absent (incomplete file). A card line that cannot be read
 * is returned in problems.
 */
object DetailedListParser {
    const val FORMAT_PREFIX = "#OuicheList format "
    private const val FORMAT_VERSION = 3
    private const val SAVED_PREFIX = "#saved "
    private const val COLLECTION_SUFFIX = "========"
    private const val LINKED_DECK_SUFFIX = "------------"
    private const val STANDALONE_DECK_SUFFIX = "-------"
    private const val OWN_CARDS_MARKER = "---Collection----------"
    private const val DECKS_SECTION_MARKER = "===Decks==============="
    private const val AVAILABLE_MARKER = "#Available"
    private const val HEADER_PREFIX_LENGTH = 3
    private const val MAXIMUM_ARTWORK = 99

    fun parse(text: String): DetailedList {
        val rawLines = text.removePrefix("\uFEFF").split("\r\n", "\n", "\r")
        val firstIndex = rawLines.indexOfFirst { it.isNotBlank() }
        if (firstIndex < 0) {
            throw WantedListException("the file is empty")
        }
        val formatLine = rawLines[firstIndex].trim()
        if (!formatLine.startsWith(FORMAT_PREFIX)) {
            throw WantedListException("not a detailed OuicheList (first line is not \"#OuicheList format N\")")
        }
        val version = formatLine.removePrefix(FORMAT_PREFIX).trim().toIntOrNull()
            ?: throw WantedListException("the format number of the detailed OuicheList is not readable")
        if (version < FORMAT_VERSION) {
            throw WantedListException("detailed OuicheList format $version is not supported")
        }
        val warnings = ArrayList<String>()
        if (version > FORMAT_VERSION) {
            warnings.add("the detailed file is of format $version, newer than the format $FORMAT_VERSION this app knows")
        }

        val slots = ArrayList<DetailedSlot>()
        val problems = ArrayList<CompactProblem>()
        var savedStamp: String? = null
        var collection: String? = null
        var deck: String? = null
        var inDecksSection = false
        var hasAvailableSection = false
        for (position in firstIndex + 1 until rawLines.size) {
            val line = rawLines[position].trimEnd()
            if (line.isBlank()) {
                continue
            }
            if (line == AVAILABLE_MARKER) {
                hasAvailableSection = true
                break
            }
            if (line.startsWith(SAVED_PREFIX)) {
                savedStamp = line.removePrefix(SAVED_PREFIX).trim()
            } else if (line.startsWith("#") || line.startsWith("!")) {
                // Deck parts, group separators and the Global mark do not change where a card is wanted
                continue
            } else if (line == DECKS_SECTION_MARKER) {
                inDecksSection = true
                collection = null
                deck = null
            } else if (line.startsWith("===")) {
                inDecksSection = false
                collection = headerName(line, COLLECTION_SUFFIX)
                deck = null
            } else if (line == OWN_CARDS_MARKER) {
                deck = null
            } else if (line.startsWith("---")) {
                deck = headerName(line, if (inDecksSection) STANDALONE_DECK_SUFFIX else LINKED_DECK_SUFFIX)
            } else if (collection == null && deck == null) {
                problems.add(CompactProblem(position + 1, line, "card line outside any Collection or Deck"))
            } else {
                val slot = parseSlot(position + 1, collection, deck, line)
                if (slot == null) {
                    problems.add(CompactProblem(position + 1, line, "unreadable card line"))
                } else {
                    slots.add(slot)
                }
            }
        }
        if (!hasAvailableSection) {
            throw WantedListException("the detailed OuicheList is incomplete (no #Available section)")
        }
        return DetailedList(slots, problems, savedStamp, warnings)
    }

    private fun headerName(line: String, suffix: String): String {
        val body = line.substring(HEADER_PREFIX_LENGTH)
        if (body.endsWith(suffix)) {
            return body.removeSuffix(suffix)
        }
        return body.trimEnd(line[0]).trim()
    }

    /** Null when the line cannot be read. */
    private fun parseSlot(lineNumber: Int, collection: String?, deck: String?, text: String): DetailedSlot? {
        val fields = text.split("|").map { it.trim() }
        val code = fields[0].substringBefore(",").trim()
        if (code.isEmpty()) {
            return null
        }
        val flags = fields[0].substringAfter(",", "")
        var artwork: Int? = null
        var status = SlotStatus.MISSING
        var position = 0
        while (position < flags.length) {
            val flag = flags[position]
            position++
            when (flag) {
                '*' -> {
                    val digits = flags.substring(position).takeWhile { it in '0'..'9' }
                    val number = digits.toIntOrNull()
                    if (number == null || number < 1 || number > MAXIMUM_ARTWORK) {
                        return null
                    }
                    artwork = number
                    position += digits.length
                }
                'O' -> status = SlotStatus.OWNED
                'S' -> status = SlotStatus.SUBSTANDARD
                'D', '+', ' ' -> Unit
                else -> return null
            }
        }
        return DetailedSlot(
            lineNumber = lineNumber,
            collection = collection,
            deck = deck,
            code = code,
            artwork = artwork,
            status = status,
            condition = fieldOrNull(fields, 1),
            rarity = fieldOrNull(fields, 2),
            ownedCondition = fieldOrNull(fields, 4),
            ownedRarity = fieldOrNull(fields, 5),
        )
    }

    private fun fieldOrNull(fields: List<String>, position: Int): String? {
        return fields.getOrNull(position)?.takeIf { it.isNotEmpty() }
    }
}
