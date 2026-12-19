package io.github.j0celyn22.potofgreedmanager.wanted

/** What the files picked by the person replace: compactText == null keeps the current list, detailedText == null brings no details. */
class ImportPlan(val compactText: String?, val detailedText: String?)

/**
 * Recognises the picked files by their first line: a compact file, a detailed file, or one of each. A new compact file replaces the list and
 * drops the old details; a detailed file alone attaches to the current list.
 */
object ImportSelection {
    fun plan(texts: List<String>, hasCurrentList: Boolean): ImportPlan {
        if (texts.isEmpty() || texts.size > 2) {
            throw WantedListException("pick one or two files: the compact OuicheList and / or the detailed one")
        }
        var compactText: String? = null
        var detailedText: String? = null
        for (text in texts) {
            if (WantedListReader.isCompact(text)) {
                if (compactText != null) {
                    throw WantedListException("two compact files were picked")
                }
                compactText = text
            } else if (text.removePrefix("\uFEFF").trimStart().startsWith(DetailedListParser.FORMAT_PREFIX)) {
                if (detailedText != null) {
                    throw WantedListException("two detailed files were picked")
                }
                detailedText = text
            } else {
                throw WantedListException("not an OuicheList file")
            }
        }
        if (compactText == null && !hasCurrentList) {
            throw WantedListException("import the compact OuicheList first (or together with the detailed one)")
        }
        return ImportPlan(compactText, detailedText)
    }
}
