package io.github.j0celyn22.potofgreedmanager.scan

import java.io.File

/**
 * Keeps the last logs instead of overwriting them at each launch: `scene_log.csv` becomes `scene_log_1.csv`, that one `scene_log_2.csv`, and so on; the oldest of `keep`
 * copies is deleted. Call it before opening the new log. Plain java.io, no Android.
 */
object LogRotation {
    fun rotate(file: File, keep: Int) {
        if (keep < 1 || !file.exists()) {
            return
        }
        val base = file.nameWithoutExtension
        val extension = file.extension
        val folder = file.absoluteFile.parentFile ?: return
        fun numbered(number: Int): File {
            return File(folder, "${base}_$number" + if (extension.isEmpty()) "" else ".$extension")
        }
        numbered(keep).delete()
        for (number in keep - 1 downTo 1) {
            val older = numbered(number)
            if (older.exists()) {
                older.renameTo(numbered(number + 1))
            }
        }
        file.renameTo(numbered(1))
    }
}
