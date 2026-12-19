package io.github.j0celyn22.potofgreedmanager

import android.content.Context
import android.net.Uri
import io.github.j0celyn22.potofgreedmanager.wanted.CodeResolver
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListConverter
import io.github.j0celyn22.potofgreedmanager.wanted.CompactListParser
import io.github.j0celyn22.potofgreedmanager.wanted.DetailedAttacher
import io.github.j0celyn22.potofgreedmanager.wanted.DetailedListParser
import io.github.j0celyn22.potofgreedmanager.wanted.ImportSelection
import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListException
import java.io.File
import java.io.IOException

/** The imported list with the copies validated so far. */
class StoredWanted(val list: WantedList, val validation: ValidationState)

/**
 * Keeps the imported OuicheList (copies of the compact file and of the detailed one) and the validated counts in the app's private files, so
 * that they survive restarts and work offline. A file that does not parse is never stored: the previous list stays in
 * place. A new import starts again with nothing validated. The validated counts carry a fingerprint of the list file:
 * counts that belong to another file are ignored.
 */
class WantedListStore(private val context: Context, private val resolverProvider: () -> CodeResolver? = { null }) {
    private val storedFile = File(context.filesDir, "wanted_list.json")
    private val validationFile = File(context.filesDir, "wanted_validation.json")
    private val detailedFile = File(context.filesDir, "wanted_list_detailed.txt")
    private var fingerprint = ""

    /** The stored list and counts, or null when none was imported (or the stored copy is unreadable). */
    @Synchronized
    fun load(): StoredWanted? {
        if (!storedFile.isFile) {
            return null
        }
        return try {
            val text = storedFile.readText(Charsets.UTF_8)
            val detailedText = if (detailedFile.isFile) detailedFile.readText(Charsets.UTF_8) else null
            val list = buildList(text, detailedText, java.time.Instant.ofEpochMilli(storedFile.lastModified()).toString())
            fingerprint = ValidationState.fingerprintOf(text)
            val validation = if (validationFile.isFile) {
                ValidationState.fromJson(validationFile.readText(Charsets.UTF_8), fingerprint, list)
            } else {
                ValidationState.EMPTY
            }
            StoredWanted(list, validation)
        } catch (error: Exception) {
            null
        }
    }

    /**
     * Reads the files the user picked, checks them, stores them and returns the current list. A new compact file starts with nothing validated;
     * a detailed file alone keeps the validated counts. Nothing is stored when one of the files is refused.
     */
    @Synchronized
    @Throws(IOException::class, WantedListException::class)
    fun import(uris: List<Uri>): StoredWanted {
        val current = load()
        val plan = ImportSelection.plan(uris.map { read(it) }, current != null)
        val compactText = plan.compactText ?: storedFile.readText(Charsets.UTF_8)
        val date = if (plan.compactText != null) java.time.Instant.now() else java.time.Instant.ofEpochMilli(storedFile.lastModified())
        val list = buildList(compactText, plan.detailedText, date.toString())
        if (plan.compactText != null) {
            // The old details go first: they must never be attached to the new list
            if (detailedFile.isFile && !detailedFile.delete()) {
                throw IOException("cannot remove the previous detailed list")
            }
            store(plan.compactText, storedFile)
            fingerprint = ValidationState.fingerprintOf(plan.compactText)
            writeValidation(ValidationState.EMPTY)
        }
        if (plan.detailedText != null) {
            store(plan.detailedText, detailedFile)
        }
        val validation = if (plan.compactText != null) ValidationState.EMPTY else current?.validation ?: ValidationState.EMPTY
        return StoredWanted(list, validation)
    }

    private fun buildList(compactText: String, detailedText: String?, date: String): WantedList {
        val resolver = resolverProvider()
        val compact = CompactListParser.parse(compactText)
        val list = CompactListConverter.toWantedList(compact, date, resolver)
        if (detailedText == null) {
            return list
        }
        val compactStamp = compact.ignoredDirectives.firstOrNull { it.startsWith("#saved ") }?.removePrefix("#saved ")?.trim()
        return DetailedAttacher.attach(list, DetailedListParser.parse(detailedText), compactStamp, resolver)
    }

    private fun read(uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readNBytes(MAXIMUM_FILE_BYTES + 1)
        } ?: throw IOException("cannot open the selected file")
        if (bytes.size > MAXIMUM_FILE_BYTES) {
            throw WantedListException("file larger than ${MAXIMUM_FILE_BYTES / 1_000_000} MB")
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun store(text: String, target: File) {
        val temporaryFile = File(context.filesDir, "${target.name}.tmp")
        temporaryFile.writeText(text, Charsets.UTF_8)
        if (!temporaryFile.renameTo(target)) {
            throw IOException("cannot store the imported list")
        }
    }

    @Synchronized
    fun saveValidation(validation: ValidationState) {
        writeValidation(validation)
    }

    private fun writeValidation(validation: ValidationState) {
        val temporaryFile = File(context.filesDir, "wanted_validation.json.tmp")
        temporaryFile.writeText(validation.toJson(fingerprint), Charsets.UTF_8)
        temporaryFile.renameTo(validationFile)
    }

    private companion object {
        const val MAXIMUM_FILE_BYTES = 20_000_000
    }
}
