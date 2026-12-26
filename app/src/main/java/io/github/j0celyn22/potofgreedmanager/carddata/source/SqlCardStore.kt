package io.github.j0celyn22.potofgreedmanager.carddata.source

/**
 * The few things the store needs from a SQL engine. Implemented on Android over `SQLiteDatabase` (class `AndroidSqlExecutor`, outside the pure
 * modules) and on the JVM/Desktop over JDBC (sqlite-jdbc). Values are Long, String or null. Pure Kotlin.
 */
interface SqlExecutor {
    fun execute(sql: String, vararg arguments: Any?)

    /** The same statement for many rows (one prepared statement), inside the current transaction. */
    fun executeBatch(sql: String, rows: List<List<Any?>>)

    fun query(sql: String, vararg arguments: Any?): List<List<Any?>>

    /** Commits when the block returns, rolls back when it throws. Nested calls join the outer transaction. */
    fun <T> transaction(block: () -> T): T
}

/** The schema (version 1) and the statements. The same text runs on every engine. Never renumber `join_kind`. */
object CardStoreSql {
    const val SCHEMA_VERSION = 1

    val schema: List<String> = listOf(
        "CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        "CREATE TABLE fetch_log (key TEXT PRIMARY KEY, status INTEGER NOT NULL, epoch TEXT NOT NULL, fetched_at INTEGER NOT NULL)",
        "CREATE TABLE card (passcode INTEGER PRIMARY KEY, name_en TEXT NOT NULL, join_kind INTEGER NOT NULL)",
        "CREATE TABLE artwork (image_id INTEGER PRIMARY KEY, passcode INTEGER NOT NULL REFERENCES card(passcode), number INTEGER NOT NULL, UNIQUE (passcode, number))",
        "CREATE TABLE konami (konami_id INTEGER PRIMARY KEY, passcode INTEGER NOT NULL REFERENCES card(passcode), position INTEGER NOT NULL)",
        "CREATE TABLE konami_answer (konami_id INTEGER PRIMARY KEY, passcode INTEGER NOT NULL)",
        "CREATE TABLE card_name (passcode INTEGER NOT NULL REFERENCES card(passcode), language TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY (passcode, language)) WITHOUT ROWID",
        "CREATE TABLE card_set (passcode INTEGER NOT NULL REFERENCES card(passcode), set_code TEXT NOT NULL, PRIMARY KEY (passcode, set_code)) WITHOUT ROWID",
        "CREATE TABLE card_fact (passcode INTEGER NOT NULL REFERENCES card(passcode), key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY (passcode, key)) WITHOUT ROWID",
        "CREATE TABLE print_code (set_code TEXT NOT NULL, suffix TEXT NOT NULL, konami_id INTEGER NOT NULL, PRIMARY KEY (set_code, suffix)) WITHOUT ROWID",
        "CREATE INDEX print_code_konami ON print_code(konami_id)",
    )

    /** Tables rewritten by saveIndex, children first. */
    val indexTables: List<String> = listOf("card_fact", "card_set", "card_name", "konami", "artwork", "card")

    const val SELECT_META = "SELECT value FROM meta WHERE key = ?"
    const val REPLACE_META = "INSERT OR REPLACE INTO meta(key, value) VALUES (?, ?)"
    const val INSERT_CARD = "INSERT INTO card(passcode, name_en, join_kind) VALUES (?, ?, ?)"
    const val INSERT_ARTWORK = "INSERT INTO artwork(image_id, passcode, number) VALUES (?, ?, ?)"
    const val INSERT_KONAMI = "INSERT INTO konami(konami_id, passcode, position) VALUES (?, ?, ?)"
    const val INSERT_NAME = "INSERT INTO card_name(passcode, language, name) VALUES (?, ?, ?)"
    const val INSERT_SET = "INSERT OR IGNORE INTO card_set(passcode, set_code) VALUES (?, ?)"
    const val INSERT_FACT = "INSERT OR REPLACE INTO card_fact(passcode, key, value) VALUES (?, ?, ?)"
    const val SELECT_CARDS = "SELECT passcode, name_en, join_kind FROM card ORDER BY passcode"
    const val SELECT_ARTWORKS = "SELECT image_id, passcode, number FROM artwork"
    const val SELECT_KONAMI = "SELECT konami_id, passcode, position FROM konami"
    const val SELECT_NAMES = "SELECT passcode, language, name FROM card_name"
    const val SELECT_SETS = "SELECT passcode, set_code FROM card_set"
    const val SELECT_FACTS_OF_KEY = "SELECT passcode, key, value FROM card_fact WHERE key = ?"
    const val SELECT_FACTS_OF = "SELECT key, value FROM card_fact WHERE passcode = ? ORDER BY key"
    const val DELETE_PRINT_CODES = "DELETE FROM print_code WHERE set_code = ?"
    const val INSERT_PRINT_CODE = "INSERT OR REPLACE INTO print_code(set_code, suffix, konami_id) VALUES (?, ?, ?)"
    const val SELECT_SET_CODES = "SELECT DISTINCT set_code FROM print_code"
    const val SELECT_PRINT_CODES = "SELECT set_code, suffix, konami_id FROM print_code"
    const val SELECT_ANSWERS = "SELECT konami_id, passcode FROM konami_answer"
    const val REPLACE_ANSWER = "INSERT OR REPLACE INTO konami_answer(konami_id, passcode) VALUES (?, ?)"
    const val DELETE_ANSWER = "DELETE FROM konami_answer WHERE konami_id = ?"
    const val DELETE_NEGATIVES = "DELETE FROM fetch_log WHERE status = 404"
    const val INSERT_NEGATIVE = "INSERT OR REPLACE INTO fetch_log(key, status, epoch, fetched_at) VALUES (?, 404, ?, ?)"
    const val SELECT_NEGATIVES = "SELECT key, epoch FROM fetch_log WHERE status = 404"
}

/** CardStore over any SQL engine. All the logic is here, so one test suite covers Android and Desktop. */
class SqlCardStore(private val sql: SqlExecutor, private val clock: () -> Long = { System.currentTimeMillis() }) : CardStore {
    init {
        sql.transaction {
            val version = (sql.query("PRAGMA user_version").firstOrNull()?.firstOrNull() as? Long) ?: 0L
            if (version == 0L) {
                for (statement in CardStoreSql.schema) {
                    sql.execute(statement)
                }
                sql.execute("PRAGMA user_version = ${CardStoreSql.SCHEMA_VERSION}")
            } else if (version > CardStoreSql.SCHEMA_VERSION) {
                throw IllegalStateException("the card database is newer than this app (schema $version): update the app")
            }
        }
    }

    override fun <T> inTransaction(block: () -> T): T {
        return sql.transaction(block)
    }

    override fun meta(key: String): String? {
        return sql.query(CardStoreSql.SELECT_META, key).firstOrNull()?.firstOrNull() as? String
    }

    override fun setMeta(key: String, value: String) {
        sql.execute(CardStoreSql.REPLACE_META, key, value)
    }

    override fun saveIndex(result: BuildResult, cards: List<SourceCard>) {
        val rows = IndexRows.from(result, cards)
        sql.transaction {
            for (table in CardStoreSql.indexTables) {
                sql.execute("DELETE FROM $table")
            }
            sql.executeBatch(CardStoreSql.INSERT_CARD, rows.cards.map { listOf(it.passcode.toLong(), it.nameEnglish, it.joinKind.toLong()) })
            sql.executeBatch(CardStoreSql.INSERT_ARTWORK, rows.artworks.map { listOf(it.imageId.toLong(), it.passcode.toLong(), it.number.toLong()) })
            sql.executeBatch(CardStoreSql.INSERT_KONAMI, rows.konamis.map { listOf(it.konamiId.toLong(), it.passcode.toLong(), it.position.toLong()) })
            sql.executeBatch(CardStoreSql.INSERT_NAME, rows.names.map { listOf(it.passcode.toLong(), it.language, it.name) })
            sql.executeBatch(CardStoreSql.INSERT_SET, rows.sets.map { listOf(it.passcode.toLong(), it.setCode) })
            sql.executeBatch(CardStoreSql.INSERT_FACT, rows.facts.map { listOf(it.passcode.toLong(), it.key, it.value) })
            sql.execute(CardStoreSql.REPLACE_META, "languages", rows.languages.joinToString(","))
            sql.execute(CardStoreSql.REPLACE_META, "index_saved_at", clock().toString())
        }
    }

    override fun loadIndex(): CardIndex? {
        val languages = meta("languages")?.split(",")?.filter { it.isNotEmpty() } ?: return null
        val cards = sql.query(CardStoreSql.SELECT_CARDS).map { CardRow((it[0] as Long).toString(), it[1] as String, (it[2] as Long).toInt()) }
        if (cards.isEmpty()) {
            return null
        }
        val artworks = sql.query(CardStoreSql.SELECT_ARTWORKS).map { ArtworkRow((it[0] as Long).toString(), (it[1] as Long).toString(), (it[2] as Long).toInt()) }
        val konamis = sql.query(CardStoreSql.SELECT_KONAMI).map { KonamiRow((it[0] as Long).toInt(), (it[1] as Long).toString(), (it[2] as Long).toInt()) }
        val names = sql.query(CardStoreSql.SELECT_NAMES).map { NameRow((it[0] as Long).toString(), it[1] as String, it[2] as String) }
        val sets = sql.query(CardStoreSql.SELECT_SETS).map { SetRow((it[0] as Long).toString(), it[1] as String) }
        // Only the price is read, one value per card, so that the display needs no query (`[S4-M134]`).
        val prices = sql.query(CardStoreSql.SELECT_FACTS_OF_KEY, FactKeys.CARDMARKET_PRICE).map { FactRow((it[0] as Long).toString(), it[1] as String, it[2] as String) }
        return IndexRows(languages, cards, artworks, konamis, names, sets, prices).toIndex()
    }

    override fun facts(passcode: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (row in sql.query(CardStoreSql.SELECT_FACTS_OF, passcode.trim().trimStart('0').ifEmpty { "0" }.toLong())) {
            result[row[0] as String] = row[1] as String
        }
        return result
    }

    override fun putPrintCodes(setCode: String, suffixes: Map<String, Int>) {
        sql.transaction {
            sql.execute(CardStoreSql.DELETE_PRINT_CODES, setCode)
            sql.executeBatch(CardStoreSql.INSERT_PRINT_CODE, suffixes.map { listOf(setCode, it.key, it.value.toLong()) })
        }
    }

    override fun removePrintCodes(setCode: String) {
        sql.execute(CardStoreSql.DELETE_PRINT_CODES, setCode)
    }

    override fun heldSetCodes(): Set<String> {
        return sql.query(CardStoreSql.SELECT_SET_CODES).map { it[0] as String }.toSet()
    }

    override fun loadPrintCodeTable(): PrintCodeTable {
        val bySet = HashMap<String, MutableMap<String, Int>>()
        for (row in sql.query(CardStoreSql.SELECT_PRINT_CODES)) {
            bySet.getOrPut(row[0] as String) { HashMap() }[row[1] as String] = (row[2] as Long).toInt()
        }
        val table = PrintCodeTable()
        for ((setCode, suffixes) in bySet) {
            table.addSet(setCode, suffixes)
        }
        return table
    }

    override fun konamiAnswers(): Map<Int, String> {
        val result = HashMap<Int, String>()
        for (row in sql.query(CardStoreSql.SELECT_ANSWERS)) {
            result[(row[0] as Long).toInt()] = (row[1] as Long).toString()
        }
        return result
    }

    override fun putKonamiAnswer(konamiId: Int, passcode: String) {
        sql.execute(CardStoreSql.REPLACE_ANSWER, konamiId.toLong(), passcode.toLong())
    }

    override fun removeKonamiAnswer(konamiId: Int) {
        sql.execute(CardStoreSql.DELETE_ANSWER, konamiId.toLong())
    }

    override fun loadNegatives(): Map<String, String> {
        val result = HashMap<String, String>()
        for (row in sql.query(CardStoreSql.SELECT_NEGATIVES)) {
            result[row[0] as String] = row[1] as String
        }
        return result
    }

    override fun saveNegatives(negatives: Map<String, String>) {
        sql.transaction {
            sql.execute(CardStoreSql.DELETE_NEGATIVES)
            val now = clock()
            sql.executeBatch(CardStoreSql.INSERT_NEGATIVE, negatives.map { listOf(it.key, it.value, now) })
        }
    }
}
