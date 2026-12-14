package io.github.j0celyn22.potofgreedmanager

import android.content.Context
import android.net.Uri
import io.github.j0celyn22.potofgreedmanager.wanted.CodeResolver
import io.github.j0celyn22.potofgreedmanager.wanted.ValidationState
import io.github.j0celyn22.potofgreedmanager.wanted.WantedList
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListException
import io.github.j0celyn22.potofgreedmanager.wanted.WantedListReader
import java.io.File
import java.io.IOException

/** The imported list with the copies validated so far. */
class StoredWanted(val list: WantedList, val validation: ValidationState)

/**
 * Keeps the imported OuicheList (a copy of the exported file) and the validated counts in the app's private files, so
 * that they survive restarts and work offline. A file that does not parse is never stored: the previous list stays in
 * place. A new import starts again with nothing validated. The validated counts carry a fingerprint of the list file:
 * counts that belong to another file are ignored.
 */
class WantedListStore(private val context: Context, private val resolverProvider: () -> CodeResolver? = { null }) {
    private val storedFile = File(context.filesDir, "wanted_list.json")
    private val validationFile = File(context.filesDir, "wanted_validation.json")
    private var fingerprint = ""

    /** The stored list and counts, or null when none was imported (or the stored copy is unreadable). */
    @Synchronized
    fun load(): StoredWanted? {
        if (!storedFile.isFile) {
            return null
        }
        return try {
            val text = storedFile.readText(Charsets.UTF_8)
            val list = WantedListReader.parse(text, resolverProvider(), java.time.Instant.ofEpochMilli(storedFile.lastModified()).toString())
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

    /** Reads the file the user picked, checks it, stores it as the current list (nothing validated) and returns it. */
    @Synchronized
    @Throws(IOException::class, WantedListException::class)
    fun import(uri: Uri): StoredWanted {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readNBytes(MAXIMUM_FILE_BYTES + 1)
        } ?: throw IOException("cannot open the selected file")
        if (bytes.size > MAXIMUM_FILE_BYTES) {
            throw WantedListException("file larger than ${MAXIMUM_FILE_BYTES / 1_000_000} MB")
        }
        val text = String(bytes, Charsets.UTF_8)
        val list = WantedListReader.parse(text, resolverProvider(), java.time.Instant.now().toString())
        val temporaryFile = File(context.filesDir, "wanted_list.json.tmp")
        temporaryFile.writeText(text, Charsets.UTF_8)
        if (!temporaryFile.renameTo(storedFile)) {
            throw IOException("cannot store the imported list")
        }
        fingerprint = ValidationState.fingerprintOf(text)
        writeValidation(ValidationState.EMPTY)
        return StoredWanted(list, ValidationState.EMPTY)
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
