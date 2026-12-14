package io.github.j0celyn22.potofgreedmanager.wanted

/**
 * How many copies of each entry the user has validated (bought) on the phone, by entry index.
 * Immutable: every change returns a new state. A new import starts again from an empty state (roadmap, V1 scope).
 */
class ValidationState private constructor(private val validatedByIndex: Map<Int, Int>) {

    fun validated(entry: WantedEntry): Int {
        return validatedByIndex[entry.index] ?: 0
    }

    fun remaining(entry: WantedEntry): Int {
        return entry.count - validated(entry)
    }

    /** The state after validating one more copy of the entry, or null when nothing remains to validate. */
    fun withValidated(entry: WantedEntry): ValidationState? {
        if (remaining(entry) <= 0) {
            return null
        }
        val updated = LinkedHashMap(validatedByIndex)
        updated[entry.index] = validated(entry) + 1
        return ValidationState(updated)
    }

    /** Text to store. The fingerprint ties the state to the exact file it was made for. */
    fun toJson(fingerprint: String): String {
        val counts = validatedByIndex.entries.sortedBy { it.key }.joinToString(",") { "\"${it.key}\":${it.value}" }
        return "{\"fingerprint\":\"$fingerprint\",\"validated\":{$counts}}"
    }

    companion object {
        val EMPTY = ValidationState(emptyMap())

        /** A short value identifying the file text (length + hash). */
        fun fingerprintOf(listText: String): String {
            return "${listText.length}-${listText.hashCode().toUInt().toString(16)}"
        }

        /**
         * Reads a stored state for this list. Anything unusable (other file, damaged text, unknown entry) gives
         * EMPTY or is dropped; counts are clamped to the entry's count.
         */
        fun fromJson(storedText: String, fingerprint: String, list: WantedList): ValidationState {
            val root = try {
                MiniJson.parse(storedText) as? Map<*, *>
            } catch (error: WantedListException) {
                null
            }
            if (root == null || root["fingerprint"] != fingerprint) {
                return EMPTY
            }
            val rawCounts = root["validated"] as? Map<*, *> ?: return EMPTY
            val entriesByIndex = list.entries.associateBy { it.index }
            val restored = LinkedHashMap<Int, Int>()
            for ((rawKey, rawValue) in rawCounts) {
                val index = (rawKey as? String)?.toIntOrNull() ?: continue
                val entry = entriesByIndex[index] ?: continue
                val value = (rawValue as? Long)?.toInt() ?: continue
                if (value > 0) {
                    restored[index] = minOf(value, entry.count)
                }
            }
            return ValidationState(restored)
        }
    }
}
