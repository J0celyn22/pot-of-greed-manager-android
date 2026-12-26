package io.github.j0celyn22.potofgreedmanager.carddata.source

import java.io.File
import java.util.zip.ZipFile

/**
 * The print code files filled in by hand (`[S4-147]`, same files as the Desktop's `Database/printcode_manual/`): one JSON object per file, full
 * print code to a Konami ID, to a list of Konami IDs (several cards under one code), or to null (not filled in yet). They win over the set files.
 */
object ManualPrintCodes {
    fun isHeld(folder: File): Boolean {
        return jsonFiles(folder).isNotEmpty()
    }

    /** Adds every readable file to the table; an unreadable one is reported and skipped. */
    fun addTo(table: PrintCodeTable, folder: File, onProblem: (String) -> Unit = {}) {
        for (file in jsonFiles(folder)) {
            try {
                val codes = file.bufferedReader(Charsets.UTF_8).use { read(JsonPullReader(it)) }
                codes.forEach { (printCode, konamiIds) -> table.addManual(printCode, konamiIds) }
            } catch (error: Exception) {
                onProblem("manual print code file ${file.name} not readable: ${error.message}")
            }
        }
    }

    /**
     * Unpacks the JSON files found directly under the top folder of the archive, then puts them in place in one move. Only the file name of an
     * entry is used, so nothing can be written outside `staging`. Throws when the archive holds no such file.
     */
    fun install(archive: File, staging: File, target: File) {
        staging.deleteRecursively()
        staging.mkdirs()
        ZipFile(archive).use { zip ->
            for (entry in zip.entries()) {
                val parts = entry.name.split('/')
                if (!entry.isDirectory && parts.size == 2 && parts[1].endsWith(".json")) {
                    zip.getInputStream(entry).use { input -> File(staging, parts[1]).outputStream().use { input.copyTo(it) } }
                }
            }
        }
        check(isHeld(staging)) { "no print code file in the archive" }
        target.deleteRecursively()
        check(staging.renameTo(target)) { "the files could not be put in place" }
    }

    private fun jsonFiles(folder: File): List<File> {
        return folder.listFiles { file -> file.isFile && file.name.endsWith(".json") }?.sortedBy { it.name } ?: emptyList()
    }

    private fun read(source: JsonPullReader): Map<String, List<Int>> {
        val codes = LinkedHashMap<String, List<Int>>()
        source.beginObject()
        while (source.hasNext()) {
            val printCode = source.nextName()
            val konamiIds = ArrayList<Int>()
            when (source.peek()) {
                JsonToken.NUMBER -> konamiIds.add(source.nextLong().toInt())
                JsonToken.BEGIN_ARRAY -> {
                    source.beginArray()
                    while (source.hasNext()) {
                        if (source.peek() == JsonToken.NUMBER) {
                            konamiIds.add(source.nextLong().toInt())
                        } else {
                            source.skipValue()
                        }
                    }
                    source.endArray()
                }
                else -> source.skipValue()
            }
            val usableIds = konamiIds.filter { it > 0 }
            if (usableIds.isNotEmpty()) {
                codes[printCode] = usableIds
            }
        }
        source.endObject()
        source.requireEndOfDocument()
        return codes
    }
}
