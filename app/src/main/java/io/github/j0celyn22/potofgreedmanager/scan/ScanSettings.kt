package io.github.j0celyn22.potofgreedmanager.scan

/**
 * All thresholds of the scan engine. Every default is a first GUESS to be tuned on the phone, except
 * retryMillis / matchDistanceFraction / reclassifyMoveFraction, which come from the live preview 7_live_webcam.py
 * (0.3 s, 0.6, 0.25).
 */
class ScanSettings(
    /** A track is classified only after it was seen in this many detector runs (detection must be stable). */
    val minSeenFrames: Int = 2,
    /** A detection matches the nearest free track closer than this fraction of the track's size. */
    val matchDistanceFraction: Float = 0.6f,
    /**
     * Tracks of identified cards also compare what the card looks like (CardFingerprint). A detection near the track (matchDistanceFraction) is the same card when
     * the similarity is at least fingerprintKeepSimilarity; a detection up to jumpDistanceFraction away (the card moved to the next slot of a binder) when it is at least
     * fingerprintJumpSimilarity. Otherwise it is another card: a new track, identified again.
     */
    val fingerprintKeepSimilarity: Float = 0.55f,
    val fingerprintJumpSimilarity: Float = 0.70f,
    val jumpDistanceFraction: Float = 1.4f,
    /**
     * Something changed in front of the camera, so every identified card is read again (and the app starts its artwork evidence over): a card was replaced where
     * another stood, a card moved to another slot (a jump), or a card at its place looks less like itself than this (changedSimilarity) while another identified
     * card has the same label (cards that are different artworks of the same card look alike, and the tracks could be swapped without notice).
     */
    val changedSimilarity: Float = 0.80f,
    /** An accepted identification below this score is tried again (new crops, up to maxAttempts) and the best one is kept: a card hidden in part, or blurred, is often misread first. */
    val recheckBelowScore: Float = 0.5f,
    /** "Stable" = the centre moved less than this fraction of the size since the previous detector run. */
    val stableMoveFraction: Float = 0.08f,
    /** A card is classified again after moving more than this fraction of its size. */
    val reclassifyMoveFraction: Float = 0.25f,
    /** A card whose top-1 is below the threshold is classified again after this delay... */
    val retryMillis: Long = 300,
    /** ...at most this many times; then it counts as "no match" until it moves (battery: no endless retries). */
    val maxAttempts: Int = 5,
    /** A track is forgotten after this many detector runs without a match. */
    val maxMissedDetections: Int = 2,
    /**
     * Mean luma (0..255) below which the scene counts as dark: no detection, screen may sleep. Measured on the phone
     * (scene logs, 03/12/2026): a lit room seen by the camera reads 52..87, below about 50 the card is no longer usable.
     */
    val darkLuma: Float = 50f,
    /** Hysteresis: once dark, the scene counts as light again only above this luma (no flapping around darkLuma). */
    val darkExitLuma: Float = 55f,
    /** A block of the scene thumbnail counts as changed when its brightness (lighting-normalised) moved by more than this. */
    val blockChangeThreshold: Float = 30f,
    /** The scene counts as changed when at least this many blocks (of 72) changed. */
    val minChangedBlocks: Int = 6,
    /** LIVE: after this long without scene change, with every card settled, the detector slows down. */
    val calmAfterMillis: Long = 2000,
    /** An empty scene (no card in view) waits this much longer before slowing down: a card may be about to arrive. */
    val emptySceneExtraDelayMillis: Long = 1000,
    /** Slowed-down rate: one detector run per this interval (a new card is noticed within this time at worst). */
    val calmDetectionIntervalMillis: Long = 2000,
    /**
     * RETRIES: while the scene is still (no change for this long) and every card in view was classified at least once, the retries of the cards
     * not identified yet reuse the card positions of the last detection instead of running the detector again...
     */
    val reuseAfterStillMillis: Long = 500,
    /** ...but the detector runs again at least this often (a moved or new card is noticed within this time at worst). */
    val reuseMaximumMillis: Long = 2000,
    /**
     * An identified card whose artwork is still being refined (ScanEngine.recropTrackIds) is cropped again at most this often while the scene is still:
     * no detector run, no classifier call, only a frame conversion and a warp.
     */
    val recropIntervalMillis: Long = 600,
    /** Without scene change and without a new card for this long, the app stops keeping the screen on. */
    val idleScreenTimeoutMillis: Long = 30_000,
    /**
     * Classification budget of one detector run: the due cards are classified one after the other (the one waiting longest first) and no
     * new classification starts once this much time was spent; at least one is always done. A page of cards in view is identified in a
     * few runs instead of one run per card. A slow phone does one per run, as before.
     */
    val classifyBudgetMillis: Long = 300,
    /** SCAN mode: one scan gives up after this long without an accepted identification. */
    val scanTimeoutMillis: Long = 10_000,
)
