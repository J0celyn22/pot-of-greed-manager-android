package io.github.j0celyn22.potofgreedmanager.carddata.source

import java.io.Reader

/**
 * One card of cardinfo.json (ygoprodeck): passcode = the `id` of the card (its main pass code), imageIds = the `id` of each entry
 * of `card_images`, **in file order** (artwork N = imageIds[N - 1], the rule of the Desktop), setCodes = the distinct `set_code` of `card_sets`.
 * konamiId = `misc_info[0].konami_id` when the file was asked with `misc=yes`. facts = every other scalar worth keeping (see CardInfoReader).
 */
class SourceCard(
    val passcode: String,
    val name: String,
    val imageIds: List<String>,
    val setCodes: List<String>,
    val konamiId: Int? = null,
    val rarityCodes: List<String> = emptyList(),
    val facts: Map<String, String> = emptyMap(),
)

class CardInfoResult(val cards: List<SourceCard>, val skipped: List<String>)

/** Keys of the facts that the phone shares with the Desktop's store (`card-database.md`, `[S4-99]`, names settled by `[S4-121]`). */
object FactKeys {
    /** The distinct `card_sets[].set_rarity_code` of the card, joined by `|`, in file order (an empty code is kept as it is). */
    const val RARITY_CODES = "rarity_codes"

    /** The Cardmarket price of the card as ygoprodeck writes it (`0.00` when it has none), `0.0` when the entry has no such key. */
    const val CARDMARKET_PRICE = "cardmarket_price"
}

/**
 * Reads cardinfo.json as a stream. A card without id, name or image is skipped and reported (the Desktop stops at the first one).
 *
 * facts: the scalar fields of the card (`type`, `race`, `atk`, `desc`, ...; arrays such as `typeline` and `linkmarkers` joined by `|`), those of
 * `banlist_info` (prefix `banlist_info.`) and of the first `misc_info` object (prefix `misc_info.`: `tcg_date`, `ocg_date`, `konami_id`, `formats` (an array,
 * joined by `|`), `md_rarity`, `has_effect`, `beta_name`, and whatever ygoprodeck adds, for example `genesys_points` and `genesys_ocg_points`). Counters that change every day (`views`, `viewsweek`, `upvotes`, `downvotes`) and every price but the Cardmarket one (`cardmarket_price`, `[S4-127]`) are dropped.
 * The keys are kept as ygoprodeck writes them, so a new field needs no code change. `keepFacts = false` skips them (memory).
 */
object CardInfoReader {
    private val noisyKeys = setOf("views", "viewsweek", "upvotes", "downvotes")
    private val skippedTopLevel = setOf("id", "name", "card_images", "card_sets", "card_prices", "misc_info", "banlist_info", "ygoprodeck_url")

    fun read(reader: Reader, keepFacts: Boolean = true): CardInfoResult {
        val source = JsonPullReader(reader)
        val cards = ArrayList<SourceCard>()
        val skipped = ArrayList<String>()
        var dataSeen = false
        source.beginObject()
        while (source.hasNext()) {
            val key = source.nextName()
            if (key != "data") {
                source.skipValue()
                continue
            }
            dataSeen = true
            source.beginArray()
            var position = 0
            while (source.hasNext()) {
                position++
                readCard(source, position, keepFacts, cards, skipped)
            }
            source.endArray()
        }
        source.endObject()
        source.requireEndOfDocument()
        if (!dataSeen) {
            throw JsonFormatException("no \"data\" array in cardinfo")
        }
        return CardInfoResult(cards, skipped)
    }

    private fun readCard(source: JsonPullReader, position: Int, keepFacts: Boolean, cards: MutableList<SourceCard>, skipped: MutableList<String>) {
        var passcode: String? = null
        var name: String? = null
        val imageIds = ArrayList<String>()
        val setCodes = LinkedHashSet<String>()
        val rarityCodes = LinkedHashSet<String>()
        val facts = LinkedHashMap<String, String>()
        source.beginObject()
        while (source.hasNext()) {
            when (val key = source.nextName()) {
                "id" -> passcode = source.nextString()
                "name" -> name = source.nextString()
                "card_images" -> readArrayOfObjects(source, "id", imageIds)
                "card_sets" -> readCardSets(source, setCodes, rarityCodes)
                "card_prices" -> readPrice(source, keepFacts, facts)
                "banlist_info" -> readScalarObject(source, "banlist_info.", keepFacts, facts)
                "misc_info" -> readFirstScalarObject(source, "misc_info.", keepFacts, facts)
                else -> {
                    if (key in skippedTopLevel || !keepFacts) {
                        source.skipValue()
                    } else {
                        readFact(source, key, facts)
                    }
                }
            }
        }
        source.endObject()
        if (passcode == null || name == null || imageIds.isEmpty()) {
            skipped.add("card number $position (${passcode ?: name ?: "no id"}): id, name or card_images missing")
            return
        }
        if (keepFacts && rarityCodes.isNotEmpty()) {
            facts[FactKeys.RARITY_CODES] = rarityCodes.joinToString("|")
        }
        val konamiId = facts["misc_info.konami_id"]?.toIntOrNull()
        cards.add(SourceCard(passcode.trim().trimStart('0').ifEmpty { "0" }, name, imageIds, setCodes.toList(), konamiId, rarityCodes.toList(), facts))
    }

    private fun readFact(source: JsonPullReader, key: String, into: MutableMap<String, String>) {
        when (source.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> into[key] = source.nextString()
            JsonToken.BOOLEAN -> into[key] = source.nextBoolean().toString()
            JsonToken.BEGIN_ARRAY -> {
                val parts = ArrayList<String>()
                source.beginArray()
                while (source.hasNext()) {
                    if (source.peek() == JsonToken.STRING || source.peek() == JsonToken.NUMBER) {
                        parts.add(source.nextString())
                    } else {
                        source.skipValue()
                    }
                }
                source.endArray()
                into[key] = parts.joinToString("|")
            }
            else -> source.skipValue()
        }
    }

    private fun readScalarObject(source: JsonPullReader, prefix: String, keepFacts: Boolean, into: MutableMap<String, String>) {
        if (source.peek() != JsonToken.BEGIN_OBJECT) {
            source.skipValue()
            return
        }
        source.beginObject()
        while (source.hasNext()) {
            val key = source.nextName()
            if (!keepFacts || key in noisyKeys || (source.peek() != JsonToken.STRING && source.peek() != JsonToken.NUMBER && source.peek() != JsonToken.BOOLEAN)) {
                source.skipValue()
            } else {
                readFact(source, prefix + key, into)
            }
        }
        source.endObject()
    }

    /** misc_info is an array of one object; the konami_id is wanted even when facts are not kept. */
    private fun readFirstScalarObject(source: JsonPullReader, prefix: String, keepFacts: Boolean, into: MutableMap<String, String>) {
        if (source.peek() != JsonToken.BEGIN_ARRAY) {
            source.skipValue()
            return
        }
        source.beginArray()
        var first = true
        while (source.hasNext()) {
            if (first && source.peek() == JsonToken.BEGIN_OBJECT) {
                first = false
                source.beginObject()
                while (source.hasNext()) {
                    val key = source.nextName()
                    val usable = source.peek() == JsonToken.STRING || source.peek() == JsonToken.NUMBER || source.peek() == JsonToken.BOOLEAN || source.peek() == JsonToken.BEGIN_ARRAY
                    if (!usable || key in noisyKeys || (!keepFacts && key != "konami_id")) {
                        source.skipValue()
                    } else {
                        readFact(source, prefix + key, into)
                    }
                }
                source.endObject()
            } else {
                source.skipValue()
            }
        }
        source.endArray()
    }

    private fun isTextOrNumber(token: JsonToken): Boolean {
        return token == JsonToken.STRING || token == JsonToken.NUMBER
    }

    /** Keeps the Cardmarket price of the first entry of `card_prices` (`0.0` when that entry has none); the other prices are dropped (`[S4-127]`). */
    private fun readPrice(source: JsonPullReader, keepFacts: Boolean, into: MutableMap<String, String>) {
        if (!keepFacts || source.peek() != JsonToken.BEGIN_ARRAY) {
            source.skipValue()
            return
        }
        source.beginArray()
        var first = true
        while (source.hasNext()) {
            if (first && source.peek() == JsonToken.BEGIN_OBJECT) {
                first = false
                var price = "0.0"
                source.beginObject()
                while (source.hasNext()) {
                    if (source.nextName() == "cardmarket_price" && isTextOrNumber(source.peek())) {
                        price = source.nextString()
                    } else {
                        source.skipValue()
                    }
                }
                source.endObject()
                into[FactKeys.CARDMARKET_PRICE] = price
            } else {
                source.skipValue()
            }
        }
        source.endArray()
    }

    private fun readCardSets(source: JsonPullReader, setCodes: MutableCollection<String>, rarityCodes: MutableCollection<String>) {
        if (source.peek() != JsonToken.BEGIN_ARRAY) {
            source.skipValue()
            return
        }
        source.beginArray()
        while (source.hasNext()) {
            if (source.peek() != JsonToken.BEGIN_OBJECT) {
                source.skipValue()
                continue
            }
            source.beginObject()
            while (source.hasNext()) {
                when (source.nextName()) {
                    "set_code" -> if (isTextOrNumber(source.peek())) setCodes.add(source.nextString()) else source.skipValue()
                    "set_rarity_code" -> if (isTextOrNumber(source.peek())) {
                        val rarityCode = source.nextString()
                        if (rarityCode.isNotBlank()) {
                            rarityCodes.add(rarityCode)
                        }
                    } else {
                        source.skipValue()
                    }
                    else -> source.skipValue()
                }
            }
            source.endObject()
        }
        source.endArray()
    }

    private fun readArrayOfObjects(source: JsonPullReader, field: String, into: MutableCollection<String>) {
        if (source.peek() != JsonToken.BEGIN_ARRAY) {
            source.skipValue()
            return
        }
        source.beginArray()
        while (source.hasNext()) {
            if (source.peek() != JsonToken.BEGIN_OBJECT) {
                source.skipValue()
                continue
            }
            source.beginObject()
            while (source.hasNext()) {
                if (source.nextName() == field && (source.peek() == JsonToken.STRING || source.peek() == JsonToken.NUMBER)) {
                    into.add(source.nextString())
                } else {
                    source.skipValue()
                }
            }
            source.endObject()
        }
        source.endArray()
    }
}

/** ygoresources name index (one language): card name -> Konami IDs. Same file format for `en`, `fr`, `ja`, ... */
object NameIndexReader {
    fun read(reader: Reader): Map<String, List<Int>> {
        val source = JsonPullReader(reader)
        val names = LinkedHashMap<String, List<Int>>()
        source.beginObject()
        while (source.hasNext()) {
            val name = source.nextName()
            val ids = ArrayList<Int>()
            if (source.peek() != JsonToken.BEGIN_ARRAY) {
                source.skipValue()
                continue
            }
            source.beginArray()
            while (source.hasNext()) {
                ids.add(source.nextLong().toInt())
            }
            source.endArray()
            names[name] = ids
        }
        source.endObject()
        source.requireEndOfDocument()
        return names
    }
}

/** A print code set file of ygoresources (`LOB-EN`): suffix -> Konami ID; print code = set code + suffix. */
object SetFileReader {
    fun read(reader: Reader): Map<String, Int> {
        val source = JsonPullReader(reader)
        val suffixes = LinkedHashMap<String, Int>()
        source.beginObject()
        while (source.hasNext()) {
            val suffix = source.nextName()
            suffixes[suffix] = source.nextLong().toInt()
        }
        source.endObject()
        source.requireEndOfDocument()
        return suffixes
    }

    /** `_sets` of ygoresources: a JSON array of set codes (the Desktop reads it as text and strips the brackets and quotes). */
    fun readSetList(reader: Reader): List<String> {
        val source = JsonPullReader(reader)
        val codes = ArrayList<String>()
        source.beginArray()
        while (source.hasNext()) {
            codes.add(source.nextString().trim())
        }
        source.endArray()
        source.requireEndOfDocument()
        return codes.filter { it.isNotEmpty() }.distinct()
    }
}
