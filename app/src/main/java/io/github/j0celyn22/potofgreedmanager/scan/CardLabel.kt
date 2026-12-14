package io.github.j0celyn22.potofgreedmanager.scan

/**
 * SRC: 7_live_webcam.py label_text: `name, _, cid = label.rpartition("-")`, hyphens of the name shown as spaces.
 * Classifier labels are "Name-<passcode>" (the passcode is the card key, no leading zero).
 */
class CardLabel(val name: String, val passcode: String) {
    companion object {
        fun parse(label: String): CardLabel {
            val separator = label.lastIndexOf('-')
            if (separator < 0) {
                return CardLabel(label, "")
            }
            return CardLabel(label.substring(0, separator).replace('-', ' '), label.substring(separator + 1))
        }
    }
}
