package app.openbuien.data

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Non-2xx HTTP response; exposes the status code so callers can tell a rejected API key (401/403). */
class HttpStatusException(val statusCode: Int, url: String, body: String) :
    IOException("HTTP $statusCode for $url: $body")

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

    private fun httpError(conn: HttpURLConnection, url: String): HttpStatusException {
        val body = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300).orEmpty()
        return HttpStatusException(conn.responseCode, url, body)
    }

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 12_000,
        readTimeoutMs: Int = 18_000
    ): String {
        val conn = open(url, headers, "application/json, application/xml, text/xml, */*", connectTimeoutMs, readTimeoutMs)
        try {
            if (conn.responseCode !in 200..299) throw httpError(conn, url)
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
            if (conn.responseCode !in 200..299) throw httpError(conn, url)
            return inputStreamOf(conn).use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
