package app.openbuien.data

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Tiny HTTP helper on top of HttpURLConnection (no third-party dependencies). */
object Http {
    const val USER_AGENT = "OpenBuien/0.1 (Android; open-source weather app)"

    private fun open(
        url: String,
        headers: Map<String, String>,
        accept: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", accept)
            setRequestProperty("Accept-Encoding", "gzip")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

    private fun inputStreamOf(conn: HttpURLConnection): InputStream {
        val raw = conn.inputStream
        val encoding = conn.contentEncoding
        return if (encoding?.contains("gzip", ignoreCase = true) == true) GZIPInputStream(raw) else raw
    }

    private fun errorMessage(conn: HttpURLConnection, url: String): String {
        val body = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300).orEmpty()
        return "HTTP ${conn.responseCode} for $url: $body"
    }

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 18_000
    ): String {
        val conn = open(url, headers, "application/json, application/xml, text/xml, */*", connectTimeoutMs, readTimeoutMs)
        try {
            if (conn.responseCode !in 200..299) throw IOException(errorMessage(conn, url))
            return inputStreamOf(conn).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads raw bytes (used for KNMI radar frames, which may need an Authorization header). */
    fun getBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 22_000
    ): ByteArray {
        val conn = open(url, headers, "image/png, image/*, */*", connectTimeoutMs, readTimeoutMs)
        try {
            if (conn.responseCode !in 200..299) throw IOException(errorMessage(conn, url))
            return inputStreamOf(conn).use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
