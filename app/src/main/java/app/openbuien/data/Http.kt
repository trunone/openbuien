package app.openbuien.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Tiny HTTP helper on top of HttpURLConnection (no third-party dependencies). */
object Http {
    const val USER_AGENT = "OpenBuien/0.1 (Android; open-source weather app)"

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 18_000
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json, application/xml, text/xml, image/png, */*")
            setRequestProperty("Accept-Encoding", "gzip")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errorBody = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300).orEmpty()
                throw IOException("HTTP $code for $url: $errorBody")
            }
            val encoding = conn.contentEncoding
            val raw = conn.inputStream
            val stream = if (encoding?.contains("gzip", ignoreCase = true) == true) GZIPInputStream(raw) else raw
            return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
