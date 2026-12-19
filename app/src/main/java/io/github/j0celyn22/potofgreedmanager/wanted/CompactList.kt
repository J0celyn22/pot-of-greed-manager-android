package io.github.j0celyn22.potofgreedmanager.wanted

/** The two sections of OuicheListCompact.txt: cards still to get, and cards owned but below the required quality. */
enum class CompactSection { MISSING, UPGRADE }

/**
 * One card line of the compact file, as written: nothing is resolved yet. code is the text before the first comma
 * (a pass code, a print code, or the raw text the Desktop read the card from); count is the number of copies needed.
 * lineNumber is 1-based in the file.
 */
class CompactLine(
    val lineNumber: Int,
    val section: CompactSection,
    val count: Int,
    val code: String,
    val artwork: Int?,
    val condition: String?,
    val rarity: String?,
    /** The edition required (`LOB-EN005`), written only when a specific one was asked for. */
    val printCode: String?,
)

/** A card line that could not be read. The text is kept, so the problem can be shown and nothing is lost silently. */
class CompactProblem(val lineNumber: Int, val text: String, val reason: String)

/**
 * The content of a compact file. ignoredDirectives = the `#` lines that are not the format line or a section header
 * (ignored, kept for the log).
 */
class CompactList(
    val formatVersion: Int,
    val lines: List<CompactLine>,
    val problems: List<CompactProblem>,
    val ignoredDirectives: List<String>,
    /** Things the person should know: for example that the file is of a newer format than this app knows. */
    val warnings: List<String> = emptyList(),
)

/**
 * Reads OuicheListCompact.txt, formats 2 and 3 (docs/spec/ouichelist.md, "Saved files: grammar"):
 * first line `#OuicheList compact format N`, sections `#Missing` and `#Upgrade` (any case), one line per distinct card:
 * `[Nx]code[,*N][|condition|rarity[|printcode]]`.
 *
 * The whole file is refused (WantedListException) when the first line is not the format line, when the number is not readable or is below OLDEST_VERSION. A file of a
 * **newer** format than LATEST_KNOWN_VERSION is read as that format and returned with a warning (the Desktop adds optional fields without breaking old readers; a line that
 * cannot be read is still reported, never dropped). A card line that cannot be read does not stop the reading: it is returned in problems.
 */
object CompactListParser {
    /** Formats read without a warning: 2 (sections `#missing` / `#upgrade`) and 3 (`#Missing` / `#Upgrade`, S4-90). The line grammar is the same. */
    const val OLDEST_VERSION = 2
    const val LATEST_KNOWN_VERSION = 3
    private const val FORMAT_PREFIX = "#OuicheList compact format "
    private const val MAXIMUM_ARTWORK = 99
    private const val BYTE_ORDER_MARK = '\uFEFF'

    fun parse(text: String): CompactList {
        val rawLines = text.removePrefix(BYTE_ORDER_MARK.toString()).split("\r\n", "\n", "\r")
        var firstIndex = 0
        while (firstIndex < rawLines.size && rawLines[firstIndex].isBlank()) {
            firstIndex++
        }
        if (firstIndex >= rawLines.size) {
            throw WantedListException("the file is empty")
        }
        val formatLine = rawLines[firstIndex].trim()
        if (!formatLine.startsWith(FORMAT_PREFIX)) {
            throw WantedListException("not a compact OuicheList (first line is not \"#OuicheList compact format N\")")
        }
        val version = formatLine.removePrefix(FORMAT_PREFIX).trim().toIntOrNull()
            ?: throw WantedListException("the format number of the compact OuicheList is not readable")
        val warnings = ArrayList<String>()
        if (version > LATEST_KNOWN_VERSION) {
            warnings.add("the file is of format $version, newer than the format $LATEST_KNOWN_VERSION this app knows: it was read as format $LATEST_KNOWN_VERSION, check the list")
        }
        if (version < OLDEST_VERSION) {
            throw WantedListException("compact OuicheList format $version is not supported")
        }

        val lines = ArrayList<CompactLine>()
        val problems = ArrayList<CompactProblem>()
        val ignoredDirectives = ArrayList<String>()
        var section: CompactSection? = null
        for (position in firstIndex + 1 until rawLines.size) {
            val trimmed = rawLines[position].trim()
            if (trimmed.isEmpty()) {
                continue
            }
            val lineNumber = position + 1
            if (trimmed.startsWith("#")) {
                when (trimmed.lowercase()) {
                    "#missing" -> section = CompactSection.MISSING
                    "#upgrade" -> section = CompactSection.UPGRADE
                    else -> ignoredDirectives.add(trimmed)
                }
                continue
            }
            if (section == null) {
                problems.add(CompactProblem(lineNumber, trimmed, "card line before any section (#missing or #upgrade)"))
                continue
            }
            val result = parseCardLine(lineNumber, section, trimmed)
            if (result.line != null) {
                lines.add(result.line)
            } else {
                problems.add(CompactProblem(lineNumber, trimmed, result.problem ?: "unreadable line"))
            }
        }
        return CompactList(version, lines, problems, ignoredDirectives, warnings)
    }

    private class LineResult(val line: CompactLine?, val problem: String?)

    private fun parseCardLine(lineNumber: Int, section: CompactSection, text: String): LineResult {
        val fields = text.split("|")
        val head = fields[0].trim()
        var count = 1
        var rest = head
        val multiplierEnd = head.indexOf('x')
        if (multiplierEnd > 0 && head.substring(0, multiplierEnd).all { it in '0'..'9' }) {
            val parsedCount = head.substring(0, multiplierEnd).toIntOrNull()
            if (parsedCount == null || parsedCount < 1) {
                return LineResult(null, "number of copies not usable (1 to ${Int.MAX_VALUE})")
            }
            count = parsedCount
            rest = head.substring(multiplierEnd + 1)
        }
        val headParts = rest.split(",")
        val code = headParts[0].trim()
        if (code.isEmpty()) {
            return LineResult(null, "no card code")
        }
        if (code.any { it.isWhitespace() }) {
            return LineResult(null, "the card code contains a space")
        }
        var artwork: Int? = null
        for (flag in headParts.drop(1).map { it.trim() }) {
            if (flag.startsWith("*")) {
                val number = flag.substring(1).toIntOrNull()
                if (number == null || number < 1 || number > MAXIMUM_ARTWORK) {
                    return LineResult(null, "artwork number not readable (\"$flag\")")
                }
                artwork = number
            } else {
                return LineResult(null, "unknown flag \"$flag\"")
            }
        }
        val condition = fields.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        val rarity = fields.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
        val printCode = fields.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
        return LineResult(CompactLine(lineNumber, section, count, code, artwork, condition, rarity, printCode), null)
    }
}
