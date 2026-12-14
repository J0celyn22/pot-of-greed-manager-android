package io.github.j0celyn22.potofgreedmanager.carddata.source

import java.io.File
import java.net.HttpURLConnection

/**
 * HttpSource over java.net.HttpURLConnection (JVM and Android, no library). The body is written to `<destination>.part` and renamed only when
 * it was received completely with a 2xx status, so an interrupted download never leaves a half file. A network error gives status null.
 */
class HttpUrlConnectionSource(
    private val userAgent: String = "PotOfGreedManager-Mobile/1.0",
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 60_000,
) : HttpSource {
    override fun fetch(url: String, destination: File): HttpResponse {
        destination.parentFile?.mkdirs()
        val partial = File(destination.path + ".part")
        partial.delete()
        destination.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = java.net.URI(url).toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            val status = connection.responseCode
            val headers = HashMap<String, String>()
            for ((name, values) in connection.headerFields) {
                if (name != null && values.isNotEmpty()) {
                    headers[name.lowercase()] = values[0]
                }
            }
            if (status !in 200..299) {
                return HttpResponse(status, headers)
            }
            val expected = connection.contentLengthLong
            var received = 0L
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) {
                            break
                        }
                        output.write(buffer, 0, count)
                        received += count
                    }
                }
            }
            if (expected >= 0 && received != expected) {
                partial.delete()
                return HttpResponse(null)
            }
            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
                partial.delete()
            }
            return HttpResponse(status, headers)
        } catch (error: java.io.IOException) {
            partial.delete()
            return HttpResponse(null)
        } finally {
            connection?.disconnect()
        }
    }
}
