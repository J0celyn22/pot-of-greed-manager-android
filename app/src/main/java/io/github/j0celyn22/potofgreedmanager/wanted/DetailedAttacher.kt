package io.github.j0celyn22.potofgreedmanager.wanted

/**
 * Adds to the lines of the compact list what the detailed file knows: where each card is wanted and which lower quality copies are owned.
 * The counts stay those of the compact file (the Desktop computed them with its validation rules); slots are never counted.
 * Lines and slots match on status, pass code, artwork (absent = 1), condition and rarity. The edition is not part of the key: the detailed file
 * does not carry it.
 */
object DetailedAttacher {
    const val DIFFERENT_SAVES_NOTE = "The two files may not come from the same save"

    private data class Key(val status: WantedStatus, val passcode: String, val artwork: Int, val condition: String?, val rarity: String?)

    /** compactStamp: the `#saved` text of the compact file, null when it has none. */
    fun attach(list: WantedList, detailed: DetailedList, compactStamp: String?, resolver: CodeResolver?): WantedList {
        val slotsByKey = HashMap<Key, MutableList<DetailedSlot>>()
        for (slot in detailed.slots) {
            val status = when (slot.status) {
                SlotStatus.MISSING -> WantedStatus.MISSING
                SlotStatus.SUBSTANDARD -> WantedStatus.SUBSTANDARD
                SlotStatus.OWNED -> continue
            }
            val passcode = CompactListConverter.passcodeOf(slot.code, resolver) ?: continue
            val key = Key(status, passcode, slot.artwork ?: 1, slot.condition, slot.rarity)
            slotsByKey.getOrPut(key) { ArrayList() }.add(slot)
        }
        var unmatchedEntries = 0
        val entries = list.entries.map { entry ->
            val slots = slotsByKey[Key(entry.status, entry.passcode, entry.artwork ?: 1, entry.condition, entry.rarity)] ?: emptyList<DetailedSlot>()
            if (slots.isEmpty()) {
                unmatchedEntries++
            }
            withDetails(entry, slots)
        }
        val notes = ArrayList(list.notes)
        notes.addAll(detailed.warnings)
        val stampsDiffer = compactStamp != null && detailed.savedStamp != null && compactStamp != detailed.savedStamp
        if (stampsDiffer || unmatchedEntries > 0) {
            notes.add(DIFFERENT_SAVES_NOTE)
        }
        if (detailed.problems.isNotEmpty()) {
            notes.add("${detailed.problems.size} lines of the detailed file cannot be read")
        }
        return WantedList(list.exportedAt, entries, list.skippedEntries, list.unresolved, list.problems, notes, hasDetails = true)
    }

    private fun withDetails(entry: WantedEntry, slots: List<DetailedSlot>): WantedEntry {
        val origins = slots.map { it.collection to it.deck }.distinct().map { (collection, deck) -> WantedOrigin(collection, deck) }
        val ownedCopies = if (entry.status == WantedStatus.SUBSTANDARD) {
            slots.map { it.ownedCondition to it.ownedRarity }
                .filter { (condition, rarity) -> condition != null || rarity != null }
                .distinct()
                .map { (condition, rarity) -> WantedOwnedCopy(condition, rarity) }
        } else {
            emptyList()
        }
        return WantedEntry(
            index = entry.index,
            passcode = entry.passcode,
            artwork = entry.artwork,
            count = entry.count,
            condition = entry.condition,
            rarity = entry.rarity,
            printCode = entry.printCode,
            status = entry.status,
            origins = origins,
            ownedCopies = ownedCopies,
        )
    }
}
