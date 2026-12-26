package io.github.j0celyn22.potofgreedmanager.carddata.source

import java.text.Normalizer
import java.util.Locale

/** How a card got its Konami IDs (and so its names in the other languages). */
enum class JoinKind { KONAMI_FIELD, EXACT_NAME, NORMALIZED_NAME, PRINT_CODE, KONAMI_REQUEST, NONE }

/**
 * A card of the phone's database. names = one entry per language of CardIndex.languages (null = unknown, the display falls back
 * to English, then to the classifier label). imageIds = the artworks in order (artwork N = imageIds[N - 1]).
 */
class BuiltCard(
    val passcode: String,
    val names: Array<String?>,
    val imageIds: List<String>,
    val konamiIds: List<Int>,
    val joinKind: JoinKind,
    val setCodes: List<String>,
)

class BuildReport(
    val cardCount: Int,
    /** Cards joined by the `konami_id` of cardinfo itself (file asked with `misc=yes`): an ID join, no name involved. */
    val fieldJoins: Int,
    val exactJoins: Int,
    val normalizedJoins: Int,
    /** Cards joined through one of their print codes (set code of cardinfo -> Konami ID), when the print code table was given. */
    val printCodeJoins: Int,
    /** Cards joined through a Konami ID answered by the network (the `extraKonamiToPasscode` of an earlier run). */
    val konamiRequestJoins: Int,
    /** Cards that could not be joined at all: English name only (listed in Settings). */
    val unjoinedPasscodes: List<String>,
    /** Konami IDs of the English index that no card reached: to ask the network (one request each, persisted), or cards absent from cardinfo. */
    val unreachedKonamiIds: List<Int>,
    /** Konami IDs claimed by two cards: the first card keeps it. */
    val konamiIdConflicts: Int,
    /** What each refused claim was (a Konami ID wanted by two cards: the first keeps it), for the log. */
    val conflictDetails: List<String>,
    /** Cards whose `konami_id` field is not among the Konami IDs of their English name (the name join would have been wrong or incomplete). */
    val fieldNameDisagreements: List<String>,
    /** Zero or negative Konami IDs of the name index (placeholders): ignored, not asked to the network. */
    val placeholderKonamiIds: Int,
    val skippedSourceCards: List<String>,
)

/** The card database built on the phone. Pure data, no `android.*`. */
class CardIndex(
    val languages: List<String>,
    private val cardsByPasscode: Map<String, BuiltCard>,
    private val passcodeByKonamiId: Map<Int, String>,
    private val passcodeByImageId: Map<String, String>,
    private val cardmarketPrices: Map<String, String> = emptyMap(),
) {
    val cardCount: Int
        get() = cardsByPasscode.size

    val cards: Collection<BuiltCard>
        get() = cardsByPasscode.values

    fun card(passcode: String): BuiltCard? {
        return cardsByPasscode[passcode.trim().trimStart('0')]
    }

    /**
     * The Cardmarket price of the card as the store keeps it (`cardmarket_price`, `[S4-127]`: `0.00` = not sold on Cardmarket now), or null when
     * the store has none for this card. Held in memory with the index, so that the scan path reads no file and no database.
     */
    fun cardmarketPrice(passcode: String): String? {
        return cardmarketPrices[passcode.trim().trimStart('0')]
    }

    fun passcodeForKonamiId(konamiId: Int): String? {
        return passcodeByKonamiId[konamiId]
    }

    /** Any image id (any artwork) to the card's main pass code; a main pass code is its own image id for artwork 1. */
    fun passcodeForImageId(imageId: String): String? {
        return passcodeByImageId[imageId.trim().trimStart('0')]
    }

    /** The image id of artwork N (1-based) of the card, or null. */
    fun imageId(passcode: String, artwork: Int): String? {
        return card(passcode)?.imageIds?.getOrNull(artwork - 1)
    }

    /** The name in the language, then in English, then null (the caller then uses the classifier label). */
    fun displayName(passcode: String, language: String): String? {
        val card = card(passcode) ?: return null
        val languageIndex = languages.indexOf(language.lowercase(Locale.ROOT))
        val wanted = if (languageIndex >= 0) card.names[languageIndex] else null
        if (wanted != null) {
            return wanted
        }
        val englishIndex = languages.indexOf("en")
        return if (englishIndex >= 0) card.names[englishIndex] else null
    }
}

class BuildResult(val index: CardIndex, val report: BuildReport)

/**
 * Builds the card database from cardinfo.json, the name indexes and (when given) the print code table, in phases:
 *
 * 0. the `konami_id` of cardinfo itself when the file has it (`misc=yes`): an ID join, claimed first so that it always wins;
 * 1. exact English name (the Desktop's rule), and **every** Konami ID of the name belongs to the card (the same on the Desktop); a Konami ID
 *    claimed by two cards stays with the first, and IDs `<= 0` are placeholders that nobody claims;
 * 2. name after normalisation (HTML entities, Latin accents, case, punctuation), only when exactly one English name has that form;
 * 3. for a card still alone: its print codes (`card_sets` of cardinfo) through the print code table give a Konami ID;
 * 4. Konami IDs answered earlier by the network (`extraKonamiToPasscode`, kept on disk) are added to their card.
 *
 * What is still unjoined is reported (and, for Konami IDs, listed so that the downloader can ask the network once and keep the answer).
 * The build never touches the network: it is a pure function of the files, so it can be tested and repeated.
 */
object CardIndexBuilder {
    fun build(
        source: CardInfoResult,
        nameIndexes: Map<String, Map<String, List<Int>>>,
        languages: List<String>,
        printCodes: PrintCodeTable? = null,
        extraKonamiToPasscode: Map<Int, String> = emptyMap(),
    ): BuildResult {
        val english = nameIndexes["en"] ?: emptyMap()
        val normalisedEnglish = HashMap<String, String?>()
        for (name in english.keys) {
            val key = normalise(name)
            normalisedEnglish[key] = if (normalisedEnglish.containsKey(key)) null else name
        }
        val reverseNames = HashMap<String, Map<Int, String>>()
        for (language in languages) {
            val reverse = HashMap<Int, String>()
            for ((name, ids) in nameIndexes[language] ?: emptyMap()) {
                for (konamiId in ids) {
                    reverse.putIfAbsent(konamiId, name)
                }
            }
            reverseNames[language] = reverse
        }

        val uniqueCards = LinkedHashMap<String, SourceCard>()
        for (sourceCard in source.cards) {
            uniqueCards.putIfAbsent(sourceCard.passcode, sourceCard)
        }
        val passcodeByKonamiId = HashMap<Int, String>()
        val claims = HashMap<String, MutableList<Int>>()
        val kinds = HashMap<String, JoinKind>()
        var conflicts = 0
        val conflictDetails = ArrayList<String>()
        val disagreements = ArrayList<String>()

        fun claim(passcode: String, konamiId: Int): Boolean {
            // Zero and negative IDs are placeholders of the name indexes: never claimed (the Desktop's rule, `CardIndexBuilder`).
            if (konamiId <= 0) {
                return false
            }
            val owner = passcodeByKonamiId[konamiId]
            if (owner == null) {
                passcodeByKonamiId[konamiId] = passcode
                claims.getOrPut(passcode) { ArrayList() }.add(konamiId)
                return true
            }
            // A card that already has its own Konami ID from the file loses nothing when a shared name gives it an ID that another card owns.
            if (owner != passcode && kinds[passcode] != JoinKind.KONAMI_FIELD) {
                conflicts++
                conflictDetails.add("Konami ID $konamiId: card $owner keeps it, card $passcode refused")
            }
            return false
        }

        for (sourceCard in uniqueCards.values) {
            val fieldId = sourceCard.konamiId
            if (fieldId != null && fieldId > 0 && claim(sourceCard.passcode, fieldId)) {
                kinds[sourceCard.passcode] = JoinKind.KONAMI_FIELD
            }
        }
        for (sourceCard in uniqueCards.values) {
            var candidateIds: List<Int> = english[sourceCard.name] ?: emptyList()
            var kind = JoinKind.EXACT_NAME
            if (candidateIds.isEmpty()) {
                val matchedName = normalisedEnglish[normalise(sourceCard.name)]
                candidateIds = if (matchedName != null) english[matchedName] ?: emptyList() else emptyList()
                kind = JoinKind.NORMALIZED_NAME
            }
            val fieldId = sourceCard.konamiId
            if (fieldId != null && fieldId > 0 && candidateIds.isNotEmpty() && fieldId !in candidateIds) {
                disagreements.add("${sourceCard.passcode} ${sourceCard.name}: konami_id $fieldId, name index ${candidateIds}")
            }
            var claimedAny = false
            for (konamiId in candidateIds) {
                if (claim(sourceCard.passcode, konamiId)) {
                    claimedAny = true
                }
            }
            if (kinds[sourceCard.passcode] != JoinKind.KONAMI_FIELD) {
                kinds[sourceCard.passcode] = if (claimedAny) kind else JoinKind.NONE
            }
        }
        if (printCodes != null) {
            for (sourceCard in uniqueCards.values) {
                if (kinds[sourceCard.passcode] != JoinKind.NONE) {
                    continue
                }
                for (setCode in sourceCard.setCodes) {
                    val konamiId = printCodes.konamiIdFor(setCode) ?: continue
                    if (claim(sourceCard.passcode, konamiId)) {
                        kinds[sourceCard.passcode] = JoinKind.PRINT_CODE
                    }
                }
            }
        }
        for ((konamiId, passcode) in extraKonamiToPasscode) {
            if (!uniqueCards.containsKey(passcode)) {
                continue
            }
            if (claim(passcode, konamiId) && kinds[passcode] == JoinKind.NONE) {
                kinds[passcode] = JoinKind.KONAMI_REQUEST
            }
        }

        val cards = LinkedHashMap<String, BuiltCard>()
        val passcodeByImageId = HashMap<String, String>()
        val unjoined = ArrayList<String>()
        val counts = HashMap<JoinKind, Int>()
        for (sourceCard in uniqueCards.values) {
            val kind = kinds[sourceCard.passcode] ?: JoinKind.NONE
            val claimed = claims[sourceCard.passcode] ?: emptyList<Int>()
            counts[kind] = (counts[kind] ?: 0) + 1
            if (kind == JoinKind.NONE) {
                unjoined.add(sourceCard.passcode)
            }
            val names = arrayOfNulls<String>(languages.size)
            for ((languageIndex, language) in languages.withIndex()) {
                val reverse = reverseNames[language] ?: emptyMap()
                val indexedName = claimed.firstNotNullOfOrNull { reverse[it] }
                // English comes from the card file (`[S4-144]`): the name index can list several names for one Konami ID.
                names[languageIndex] = if (language == "en") sourceCard.name.ifBlank { indexedName } else indexedName
            }
            for (imageId in sourceCard.imageIds) {
                passcodeByImageId.putIfAbsent(imageId.trim().trimStart('0'), sourceCard.passcode)
            }
            cards[sourceCard.passcode] = BuiltCard(sourceCard.passcode, names, sourceCard.imageIds, ArrayList(claimed), kind, sourceCard.setCodes)
        }
        val allEnglishIds = HashSet<Int>()
        for (ids in english.values) {
            allEnglishIds.addAll(ids)
        }
        val placeholders = allEnglishIds.count { it <= 0 }
        val unreached = allEnglishIds.filter { it > 0 && !passcodeByKonamiId.containsKey(it) }.sorted()
        val prices = HashMap<String, String>()
        for (sourceCard in source.cards) {
            val price = sourceCard.facts[FactKeys.CARDMARKET_PRICE]
            if (price != null) {
                prices[sourceCard.passcode.trim().trimStart('0')] = price
            }
        }
        val index = CardIndex(languages, cards, passcodeByKonamiId, passcodeByImageId, prices)
        val report = BuildReport(
            cards.size,
            counts[JoinKind.KONAMI_FIELD] ?: 0,
            counts[JoinKind.EXACT_NAME] ?: 0,
            counts[JoinKind.NORMALIZED_NAME] ?: 0,
            counts[JoinKind.PRINT_CODE] ?: 0,
            counts[JoinKind.KONAMI_REQUEST] ?: 0,
            unjoined,
            unreached,
            conflicts,
            conflictDetails,
            disagreements,
            placeholders,
            source.skipped,
        )
        return BuildResult(index, report)
    }

    /** HTML entities decoded, Latin accents removed, lower case, only letters and digits kept. */
    fun normalise(name: String): String {
        val decoded = decodeEntities(name)
        val decomposed = Normalizer.normalize(decoded, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        val builder = StringBuilder()
        for (character in decomposed) {
            val isAccent = Character.getType(character) == Character.NON_SPACING_MARK.toInt()
            if (isAccent) {
                // Accents of Latin letters are dropped; marks of other scripts (kana voicing, Hangul) are kept.
                val previous = if (builder.isEmpty()) ' ' else builder[builder.length - 1]
                if (previous.code < 128) {
                    continue
                }
            }
            if (Character.isLetterOrDigit(character) || isAccent) {
                builder.append(character)
            }
        }
        return builder.toString()
    }

    private val entityPattern = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")

    private fun decodeEntities(text: String): String {
        if (!text.contains('&')) {
            return text
        }
        return entityPattern.replace(text) { match ->
            val body = match.groupValues[1]
            when {
                body == "amp" -> "&"
                body == "lt" -> "<"
                body == "gt" -> ">"
                body == "quot" -> "\""
                body == "apos" -> "'"
                body.startsWith("#x") -> body.substring(2).toIntOrNull(16)?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: match.value
                else -> body.substring(1).toIntOrNull()?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: match.value
            }
        }
    }
}
