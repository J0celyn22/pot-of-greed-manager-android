package io.github.j0celyn22.potofgreedmanager.display

import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedStatus

/** How the card of a box stands against the list. NEEDED beats SUBSTANDARD when both kinds of line still have copies to validate. */
enum class MarkKind { NEEDED, SUBSTANDARD, DONE, NOT_NEEDED, NO_LIST }

/** remaining = copies still to validate over all lines of the card. */
class CardMark(val kind: MarkKind, val remaining: Int) {
    /** Short text drawn on the box; always given, so the colour is never the only signal. NO_LIST has none. */
    val text: String
        get() = when (kind) {
            MarkKind.NEEDED -> "x$remaining"
            MarkKind.SUBSTANDARD -> "sub"
            MarkKind.DONE -> "done"
            MarkKind.NOT_NEEDED -> "no"
            MarkKind.NO_LIST -> ""
        }
}

class BinderSummary(val total: Int, val needed: Int, val substandard: Int, val done: Int, val notNeeded: Int) {
    /** For example "9 cards: 3 needed, 1 substandard, 1 done, 4 not needed" (zero counts left out). */
    fun text(): String {
        if (total == 0) {
            return "no card identified"
        }
        val parts = ArrayList<String>()
        if (needed > 0) {
            parts.add("$needed needed")
        }
        if (substandard > 0) {
            parts.add("$substandard substandard")
        }
        if (done > 0) {
            parts.add("$done done")
        }
        if (notNeeded > 0) {
            parts.add("$notNeeded not needed")
        }
        val title = if (total == 1) "1 card" else "$total cards"
        return if (parts.isEmpty()) title else "$title: ${parts.joinToString(", ")}"
    }
}

object BoxMarks {

    fun markFor(passcode: String, wantedList: WantedList?, validation: ValidationState): CardMark {
        if (wantedList == null) {
            return CardMark(MarkKind.NO_LIST, 0)
        }
        val entries = wantedList.entriesForPasscode(passcode)
        if (entries.isEmpty()) {
            return CardMark(MarkKind.NOT_NEEDED, 0)
        }
        val open = entries.filter { validation.remaining(it) > 0 }
        if (open.isEmpty()) {
            return CardMark(MarkKind.DONE, 0)
        }
        val remaining = open.sumOf { validation.remaining(it) }
        val anyMissing = open.any { it.status == WantedStatus.MISSING }
        return CardMark(if (anyMissing) MarkKind.NEEDED else MarkKind.SUBSTANDARD, remaining)
    }

    /** One mark per identified card (by track id). */
    fun marksFor(identified: List<IdentifiedCard>, wantedList: WantedList?, validation: ValidationState): Map<Int, CardMark> {
        val marks = LinkedHashMap<Int, CardMark>()
        for (card in identified) {
            marks[card.trackId] = markFor(card.passcode, wantedList, validation)
        }
        return marks
    }

    fun summarize(marks: Collection<CardMark>): BinderSummary {
        return BinderSummary(
            total = marks.size,
            needed = marks.count { it.kind == MarkKind.NEEDED },
            substandard = marks.count { it.kind == MarkKind.SUBSTANDARD },
            done = marks.count { it.kind == MarkKind.DONE },
            notNeeded = marks.count { it.kind == MarkKind.NOT_NEEDED },
        )
    }
}

object BoxHitTest {

    /** Whether the point is inside the quadrilateral x0,y0,...,x3,y3 (ray casting). */
    fun contains(corners: FloatArray, pointX: Float, pointY: Float): Boolean {
        var inside = false
        var previous = 3
        for (current in 0 until 4) {
            val currentX = corners[2 * current]
            val currentY = corners[2 * current + 1]
            val previousX = corners[2 * previous]
            val previousY = corners[2 * previous + 1]
            if ((currentY > pointY) != (previousY > pointY)) {
                val crossingX = (previousX - currentX) * (pointY - currentY) / (previousY - currentY) + currentX
                if (pointX < crossingX) {
                    inside = !inside
                }
            }
            previous = current
        }
        return inside
    }

    /** The identified card under the point (frame pixels), the nearest centre first when boxes overlap; null when none. */
    fun trackAt(identified: List<IdentifiedCard>, pointX: Float, pointY: Float): Int? {
        val hits = identified.filter { contains(it.corners, pointX, pointY) }
        val nearest = hits.minByOrNull { card ->
            val deltaX = card.centerX - pointX
            val deltaY = card.centerY - pointY
            deltaX * deltaX + deltaY * deltaY
        }
        return nearest?.trackId
    }
}
