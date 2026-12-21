package io.github.j0celyn22.potofgreedmanager.carddata.source

/**
 * The persistent card store (docs/spec/mobile-card-database.md, section 13). Domain level, pure Kotlin: the app uses SQLite behind it
 * (same SQL as `CardStoreSql`), the tests use InMemoryCardStore, and the Desktop can use the same file through JDBC.
 * Every method may block (disk): call them off the main thread.
 */
interface CardStore {
    /** All changes of `block` are saved together or not at all. */
    fun <T> inTransaction(block: () -> T): T

    fun meta(key: String): String?

    fun setMeta(key: String, value: String)

    /** Replaces the whole derived index (cards, artworks, Konami IDs, names, set codes, facts) in one transaction. `cards` supplies the facts. */
    fun saveIndex(result: BuildResult, cards: List<SourceCard>)

    /** The stored index, or null when none was saved. Does not parse cardinfo.json again. */
    fun loadIndex(): CardIndex?

    fun facts(passcode: String): Map<String, String>

    /** Replaces the rows of one set file (a changed set file). */
    fun putPrintCodes(setCode: String, suffixes: Map<String, Int>)

    fun removePrintCodes(setCode: String)

    fun heldSetCodes(): Set<String>

    fun loadPrintCodeTable(): PrintCodeTable

    /** Pass codes answered by `cardinfo.php?konami_id=`, kept for good until a manifest names the Konami ID. */
    fun konamiAnswers(): Map<Int, String>

    fun putKonamiAnswer(konamiId: Int, passcode: String)

    fun removeKonamiAnswer(konamiId: Int)

    /** The "not found" answers: key -> epoch (see NegativeCache). */
    fun loadNegatives(): Map<String, String>

    fun saveNegatives(negatives: Map<String, String>)
}

// ── Rows: what is stored, as plain data, shared by every implementation ─────────────

class CardRow(val passcode: String, val nameEnglish: String, val joinKind: Int)

class ArtworkRow(val imageId: String, val passcode: String, val number: Int)

class KonamiRow(val konamiId: Int, val passcode: String, val position: Int)

class NameRow(val passcode: String, val language: String, val name: String)

class SetRow(val passcode: String, val setCode: String)

class FactRow(val passcode: String, val key: String, val value: String)

class IndexRows(
    val languages: List<String>,
    val cards: List<CardRow>,
    val artworks: List<ArtworkRow>,
    val konamis: List<KonamiRow>,
    val names: List<NameRow>,
    val sets: List<SetRow>,
    val facts: List<FactRow>,
) {
    /** Rebuilds the in-memory index from the rows (the same code serves SQLite and the in-memory store). */
    fun toIndex(): CardIndex {
        val imagesByPasscode = HashMap<String, MutableList<ArtworkRow>>()
        for (row in artworks) {
            imagesByPasscode.getOrPut(row.passcode) { ArrayList() }.add(row)
        }
        val konamiByPasscode = HashMap<String, MutableList<KonamiRow>>()
        for (row in konamis) {
            konamiByPasscode.getOrPut(row.passcode) { ArrayList() }.add(row)
        }
        val namesByPasscode = HashMap<String, MutableMap<String, String>>()
        for (row in names) {
            namesByPasscode.getOrPut(row.passcode) { HashMap() }[row.language] = row.name
        }
        val setsByPasscode = HashMap<String, MutableList<String>>()
        for (row in sets) {
            setsByPasscode.getOrPut(row.passcode) { ArrayList() }.add(row.setCode)
        }
        val cardsByPasscode = LinkedHashMap<String, BuiltCard>()
        val passcodeByImageId = HashMap<String, String>()
        val passcodeByKonamiId = HashMap<Int, String>()
        for (row in cards) {
            val images = (imagesByPasscode[row.passcode] ?: emptyList<ArtworkRow>()).sortedBy { it.number }
            val konami = (konamiByPasscode[row.passcode] ?: emptyList<KonamiRow>()).sortedBy { it.position }
            val namesOfCard = namesByPasscode[row.passcode] ?: emptyMap<String, String>()
            val nameArray = arrayOfNulls<String>(languages.size)
            for ((languageIndex, language) in languages.withIndex()) {
                nameArray[languageIndex] = namesOfCard[language]
            }
            for (image in images) {
                passcodeByImageId.putIfAbsent(image.imageId.trim().trimStart('0'), row.passcode)
            }
            for (konamiRow in konami) {
                passcodeByKonamiId[konamiRow.konamiId] = row.passcode
            }
            cardsByPasscode[row.passcode] = BuiltCard(
                row.passcode,
                nameArray,
                images.map { it.imageId },
                konami.map { it.konamiId },
                JoinCodes.kind(row.joinKind),
                setsByPasscode[row.passcode] ?: emptyList(),
            )
        }
        val prices = HashMap<String, String>()
        for (fact in facts) {
            if (fact.key == FactKeys.CARDMARKET_PRICE) {
                prices[fact.passcode.trim().trimStart('0')] = fact.value
            }
        }
        return CardIndex(languages, cardsByPasscode, passcodeByKonamiId, passcodeByImageId, prices)
    }

    companion object {
        fun from(result: BuildResult, sourceCards: List<SourceCard>): IndexRows {
            val index = result.index
            val languages = index.languages
            val sourceByPasscode = HashMap<String, SourceCard>()
            for (card in sourceCards) {
                sourceByPasscode.putIfAbsent(card.passcode, card)
            }
            val cardRows = ArrayList<CardRow>()
            val artworkRows = ArrayList<ArtworkRow>()
            val konamiRows = ArrayList<KonamiRow>()
            val nameRows = ArrayList<NameRow>()
            val setRows = ArrayList<SetRow>()
            val factRows = ArrayList<FactRow>()
            for (card in index.cards) {
                val englishIndex = languages.indexOf("en")
                val english = (if (englishIndex >= 0) card.names[englishIndex] else null) ?: card.passcode
                cardRows.add(CardRow(card.passcode, english, JoinCodes.code(card.joinKind)))
                for ((position, imageId) in card.imageIds.withIndex()) {
                    artworkRows.add(ArtworkRow(imageId, card.passcode, position + 1))
                }
                for ((position, konamiId) in card.konamiIds.withIndex()) {
                    konamiRows.add(KonamiRow(konamiId, card.passcode, position))
                }
                for ((languageIndex, language) in languages.withIndex()) {
                    val name = card.names[languageIndex]
                    if (name != null) {
                        nameRows.add(NameRow(card.passcode, language, name))
                    }
                }
                for (setCode in card.setCodes) {
                    setRows.add(SetRow(card.passcode, setCode))
                }
                for ((key, value) in sourceByPasscode[card.passcode]?.facts ?: emptyMap()) {
                    factRows.add(FactRow(card.passcode, key, value))
                }
            }
            return IndexRows(languages, cardRows, artworkRows, konamiRows, nameRows, setRows, factRows)
        }
    }
}

/** The numbers stored for each join kind: never renumber (they are in the file). */
object JoinCodes {
    fun code(kind: JoinKind): Int {
        return when (kind) {
            JoinKind.NONE -> 0
            JoinKind.EXACT_NAME -> 1
            JoinKind.NORMALIZED_NAME -> 2
            JoinKind.PRINT_CODE -> 3
            JoinKind.KONAMI_REQUEST -> 4
            JoinKind.KONAMI_FIELD -> 5
        }
    }

    fun kind(code: Int): JoinKind {
        return when (code) {
            1 -> JoinKind.EXACT_NAME
            2 -> JoinKind.NORMALIZED_NAME
            3 -> JoinKind.PRINT_CODE
            4 -> JoinKind.KONAMI_REQUEST
            5 -> JoinKind.KONAMI_FIELD
            else -> JoinKind.NONE
        }
    }
}

/** Keeps everything in memory: for tests and as the reference of the contract. A failed transaction is rolled back. */
class InMemoryCardStore : CardStore {
    private var metaValues = HashMap<String, String>()
    private var rows: IndexRows? = null
    private var printCodes = HashMap<String, Map<String, Int>>()
    private var answers = HashMap<Int, String>()
    private var negatives = HashMap<String, String>()

    override fun <T> inTransaction(block: () -> T): T {
        val savedMeta = HashMap(metaValues)
        val savedRows = rows
        val savedPrintCodes = HashMap(printCodes)
        val savedAnswers = HashMap(answers)
        val savedNegatives = HashMap(negatives)
        try {
            return block()
        } catch (error: Throwable) {
            metaValues = savedMeta
            rows = savedRows
            printCodes = savedPrintCodes
            answers = savedAnswers
            negatives = savedNegatives
            throw error
        }
    }

    override fun meta(key: String): String? {
        return metaValues[key]
    }

    override fun setMeta(key: String, value: String) {
        metaValues[key] = value
    }

    override fun saveIndex(result: BuildResult, cards: List<SourceCard>) {
        rows = IndexRows.from(result, cards)
        metaValues["languages"] = result.index.languages.joinToString(",")
    }

    override fun loadIndex(): CardIndex? {
        return rows?.toIndex()
    }

    override fun facts(passcode: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (row in rows?.facts ?: emptyList()) {
            if (row.passcode == passcode) {
                result[row.key] = row.value
            }
        }
        return result
    }

    override fun putPrintCodes(setCode: String, suffixes: Map<String, Int>) {
        printCodes[setCode] = HashMap(suffixes)
    }

    override fun removePrintCodes(setCode: String) {
        printCodes.remove(setCode)
    }

    override fun heldSetCodes(): Set<String> {
        return HashSet(printCodes.keys)
    }

    override fun loadPrintCodeTable(): PrintCodeTable {
        val table = PrintCodeTable()
        for ((setCode, suffixes) in printCodes) {
            table.addSet(setCode, suffixes)
        }
        return table
    }

    override fun konamiAnswers(): Map<Int, String> {
        return HashMap(answers)
    }

    override fun putKonamiAnswer(konamiId: Int, passcode: String) {
        answers[konamiId] = passcode
    }

    override fun removeKonamiAnswer(konamiId: Int) {
        answers.remove(konamiId)
    }

    override fun loadNegatives(): Map<String, String> {
        return HashMap(negatives)
    }

    override fun saveNegatives(negatives: Map<String, String>) {
        this.negatives = HashMap(negatives)
    }
}
