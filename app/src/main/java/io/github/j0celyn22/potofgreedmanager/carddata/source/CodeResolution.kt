package io.github.j0celyn22.potofgreedmanager.carddata.source

import io.github.j0celyn22.potofgreedmanager.wanted.CodeResolver

/** Splits a print code into set code and suffix with the longest set code that starts it (`15AX-JPY01`: `_sets` says where the set code ends). */
class SetCodeSplitter(setCodes: Collection<String>) {
    private val codesLongestFirst = setCodes.sortedByDescending { it.length }

    fun split(printCode: String): Pair<String, String>? {
        val upper = printCode.trim().uppercase()
        for (code in codesLongestFirst) {
            if (upper.length > code.length && upper.startsWith(code.uppercase())) {
                return Pair(code, upper.substring(code.length))
            }
        }
        return null
    }
}

/**
 * The print code table: every set file of ygoresources (`LOB-EN` -> suffix -> Konami ID). Downloaded completely with the rest of the database
 * (about 4,400 small files today; the downloader paces them), so that a print code is resolved without any network.
 */
class PrintCodeTable {
    private val sets = HashMap<String, Map<String, Int>>()
    private val manualCodes = HashMap<String, List<Int>>()
    private var splitter: SetCodeSplitter? = null

    val setCount: Int
        get() = sets.size

    val printCodeCount: Int
        get() = sets.values.sumOf { it.size }

    fun setCodes(): Set<String> {
        return sets.keys
    }

    fun addSet(setCode: String, suffixes: Map<String, Int>) {
        sets[setCode] = suffixes
        splitter = null
    }

    /** A code filled in by hand: it replaces whatever the set file says for this print code. */
    fun addManual(printCode: String, konamiIds: List<Int>) {
        manualCodes[printCode.trim().uppercase()] = konamiIds
    }

    /** Every card under the print code: the manual list, else the one of the set file. */
    fun konamiIdsFor(printCode: String): List<Int> {
        return manualCodes[printCode.trim().uppercase()] ?: listOfNotNull(setFileKonamiIdFor(printCode))
    }

    /** The first card of the print code, for the places where one card is expected. */
    fun konamiIdFor(printCode: String): Int? {
        return konamiIdsFor(printCode).firstOrNull()
    }

    private fun setFileKonamiIdFor(printCode: String): Int? {
        val currentSplitter = splitter ?: SetCodeSplitter(sets.keys).also { splitter = it }
        val (setCode, suffix) = currentSplitter.split(printCode) ?: return null
        return sets[setCode]?.get(suffix)
    }
}

/**
 * Turns a code of the compact file into a pass code: an image id (any artwork) to the main pass code, a print code through the print code
 * table to a Konami ID, then to the card. Needs no network. `konamiFallback` (optional, may block) is the last resort for a Konami ID that
 * no card reached: the downloader's `cardinfo.php?konami_id=` with its disk cache. Answers, found or not, are kept for the session.
 */
class IndexCodeResolver(
    private val index: CardIndex,
    printCodes: Lazy<PrintCodeTable>,
    private val konamiFallback: ((Int) -> String?)? = null,
) : CodeResolver {
    constructor(index: CardIndex, printCodes: PrintCodeTable, konamiFallback: ((Int) -> String?)? = null) : this(index, lazyOf(printCodes), konamiFallback)

    /** The table (256,000 print codes) is read from the store only when a print code has to be resolved. */
    private val table: PrintCodeTable by printCodes

    private val answers = HashMap<String, String?>()

    @Synchronized
    override fun passcodeFor(code: String): String? {
        if (answers.containsKey(code)) {
            return answers[code]
        }
        val answer = resolve(code)
        answers[code] = answer
        return answer
    }

    private fun resolve(code: String): String? {
        if (code.isNotEmpty() && code.all { it in '0'..'9' }) {
            return index.passcodeForImageId(code)
        }
        val konamiIds = table.konamiIdsFor(code)
        return konamiIds.firstNotNullOfOrNull { index.passcodeForKonamiId(it) }
            ?: konamiIds.firstOrNull()?.let { konamiFallback?.invoke(it) }
    }
}
