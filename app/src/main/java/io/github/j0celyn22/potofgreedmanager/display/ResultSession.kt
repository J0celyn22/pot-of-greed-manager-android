package io.github.j0celyn22.potofgreedmanager.display

import io.github.j0celyn22.potofgreedmanager.carddata.CardCatalog
import io.github.j0celyn22.potofgreedmanager.scan.CardLabel
import io.github.j0celyn22.potofgreedmanager.scan.FrameOutcome
import kotlin.math.roundToInt

/** A card in view whose identification was accepted. corners = x0,y0,...,x3,y3 in frame pixels. */
class IdentifiedCard(
    val trackId: Int,
    val passcode: String,
    val labelName: String,
    val score: Float,
    val corners: FloatArray,
) {
    val centerX: Float
        get() = (corners[0] + corners[2] + corners[4] + corners[6]) / 4f

    val centerY: Float
        get() = (corners[1] + corners[3] + corners[5] + corners[7]) / 4f
}

/** Best guess of a card in view whose identification was not accepted (shown dimmed, only when no card was identified yet). */
data class UnsureCandidate(val name: String, val scorePercent: Int)

/** The card the sheet keeps showing after it left the view. */
data class LastCard(val passcode: String, val labelName: String)

/**
 * What the result sheet is about. currentTrackId != null: that identified card is in view; null: the sheet shows lastCard
 * (the last identified card, kept until another one is identified). selectedTrackId = a card the user tapped (kept while its track
 * lives). selectedEntryIndex = the wanted line chosen with the arrows or the swipe (null: the first line).
 */
data class SessionState(
    val currentTrackId: Int? = null,
    val selectedTrackId: Int? = null,
    val lastCard: LastCard? = null,
    val unsure: UnsureCandidate? = null,
    val selectedEntryIndex: Int? = null,
)

/** Reads the identified cards of a frame (the only place where the display code touches the scan types). */
object IdentifiedCards {
    /** A scanned label's code as the card's main pass code (the code of the wanted list and of the database); unchanged when the catalog does not know it. */
    fun mainPasscode(code: String, catalog: CardCatalog?): String {
        return catalog?.mainPasscode(code) ?: code
    }

    fun from(outcome: FrameOutcome?, labels: List<String>, catalog: CardCatalog? = null): List<IdentifiedCard> {
        if (outcome == null) {
            return emptyList()
        }
        val cards = ArrayList<IdentifiedCard>()
        for (track in outcome.tracks) {
            val identification = track.identification ?: continue
            if (!identification.accepted) {
                continue
            }
            val label = labels.getOrNull(identification.top[0].labelIndex) ?: continue
            val parsed = CardLabel.parse(label)
            cards.add(IdentifiedCard(track.id, mainPasscode(parsed.passcode, catalog), parsed.name, identification.top[0].score, track.card.corners))
        }
        return cards
    }

    /** The best guess of the first card in view whose identification was not accepted, or null. */
    fun unsureCandidate(outcome: FrameOutcome?, labels: List<String>): UnsureCandidate? {
        if (outcome == null) {
            return null
        }
        for (track in outcome.tracks) {
            val identification = track.identification ?: continue
            if (identification.accepted) {
                continue
            }
            val best = identification.top[0]
            val label = labels.getOrNull(best.labelIndex) ?: continue
            return UnsureCandidate(CardLabel.parse(label).name, (best.score * 100).roundToInt())
        }
        return null
    }
}

object ResultSession {

    /**
     * New state after a frame. The shown card is the tapped one if it is still in view, else the identified card nearest to the
     * frame centre. With no identified card in view the last one stays (the sheet then shows it as "last seen").
     */
    fun onFrame(
        previous: SessionState,
        identified: List<IdentifiedCard>,
        unsure: UnsureCandidate?,
        frameWidth: Int,
        frameHeight: Int,
    ): SessionState {
        if (identified.isEmpty()) {
            return previous.copy(currentTrackId = null, selectedTrackId = null, unsure = unsure)
        }
        val tapped = identified.firstOrNull { it.trackId == previous.selectedTrackId }
        val chosen = tapped ?: nearestToCentre(identified, frameWidth / 2f, frameHeight / 2f)
        return show(previous, chosen).copy(
            selectedTrackId = tapped?.trackId,
            unsure = unsure,
        )
    }

    /** The user tapped the box of a track: the sheet shows that card. A tap on a card that is not identified changes nothing. */
    fun selectTrack(previous: SessionState, trackId: Int, identified: List<IdentifiedCard>): SessionState {
        val card = identified.firstOrNull { it.trackId == trackId } ?: return previous
        return show(previous, card).copy(selectedTrackId = trackId)
    }

    fun selectEntry(previous: SessionState, entryIndex: Int): SessionState {
        return previous.copy(selectedEntryIndex = entryIndex)
    }

    private fun show(previous: SessionState, card: IdentifiedCard): SessionState {
        val sameCard = previous.lastCard?.passcode == card.passcode
        return previous.copy(
            currentTrackId = card.trackId,
            lastCard = LastCard(card.passcode, card.labelName),
            selectedEntryIndex = if (sameCard) previous.selectedEntryIndex else null,
        )
    }

    private fun nearestToCentre(identified: List<IdentifiedCard>, centreX: Float, centreY: Float): IdentifiedCard {
        return identified.minByOrNull { card ->
            val deltaX = card.centerX - centreX
            val deltaY = card.centerY - centreY
            deltaX * deltaX + deltaY * deltaY
        } ?: identified[0]
    }
}
