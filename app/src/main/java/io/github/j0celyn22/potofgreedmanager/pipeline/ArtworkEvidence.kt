package io.github.j0celyn22.potofgreedmanager.pipeline

/**
 * The artwork matcher's evidence for one card on the table, built from several crops of it (one crop is often misled by glare or a blur). Each attempt adds the
 * scores of one crop; the guess is made from the average. The card is looked at again until the evidence is "sure" or MAX_ATTEMPTS crops were used, so the battery
 * is only spent while the answer is still uncertain (`[S4-M132]`). Pure Kotlin.
 */
class ArtworkEvidence(private val artworkCount: Int) {
    private val sums = FloatArray(artworkCount)
    private var lastWinner = -1
    private var winnerRun = 0

    var attempts = 0
        private set

    /** Adds the scores of one more crop (one score per artwork); a wrong size is ignored. */
    fun add(scores: FloatArray) {
        if (scores.size != artworkCount) {
            return
        }
        for (index in scores.indices) {
            sums[index] += scores[index]
        }
        attempts++
        var winner = 0
        for (index in scores.indices) {
            if (scores[index] > scores[winner]) {
                winner = index
            }
        }
        winnerRun = if (winner == lastWinner) winnerRun + 1 else 1
        lastWinner = winner
    }

    /** The guess from the average of all the crops so far; null before the first one. */
    fun guess(): ArtworkGuess? {
        if (attempts == 0) {
            return null
        }
        return ArtworkMatcher.guessFrom(FloatArray(artworkCount) { sums[it] / attempts })
    }

    /**
     * Enough looking: the average is confident and the last MIN_AGREEING crops, each alone, pointed to the same artwork as the average; or MAX_ATTEMPTS crops were used.
     */
    fun isSure(): Boolean {
        if (attempts >= MAX_ATTEMPTS) {
            return true
        }
        val guess = guess() ?: return false
        return guess.confident && winnerRun >= MIN_AGREEING && guess.index == lastWinner
    }

    companion object {
        const val MIN_AGREEING = 2
        const val MAX_ATTEMPTS = 6
    }
}
