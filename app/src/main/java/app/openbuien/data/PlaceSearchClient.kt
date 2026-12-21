package app.openbuien.data

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * Place search via Open-Meteo Geocoding (GeoNames) and reverse geocoding via
 * OpenStreetMap Nominatim (ODbL). Both are called only after an explicit user action.
 */
object PlaceSearchClient {
    private const val GEOCODING = "https://geocoding-api.open-meteo.com/v1/search"
    private const val NOMINATIM_REVERSE = "https://nominatim.openstreetmap.org/reverse"

    fun searchUrl(query: String, language: String): String =
        "$GEOCODING?name=${enc(query)}&count=8&language=${enc(language)}&format=json"

    fun search(query: String, language: String): List<Place> =
        parseSearch(Http.get(searchUrl(query, language), mapOf("User-Agent" to Http.USER_AGENT)))

    fun parseSearch(json: String): List<Place> {
        val out = mutableListOf<Place>()
        val results = JSONObject(json).optJSONArray("results") ?: return out
        for (i in 0 until results.length()) {
            val r = results.optJSONObject(i) ?: continue
            if (!r.has("latitude") || !r.has("longitude") || r.isNull("latitude") || r.isNull("longitude")) continue
            out += Place(
                name = r.optString("name"),
                admin1 = r.optString("admin1").takeIf { it.isNotBlank() },
                country = r.optString("country").takeIf { it.isNotBlank() },
                lat = r.optDouble("latitude"),
                lon = r.optDouble("longitude")
            )
        }
        return out
    }

    fun reverseUrl(lat: Double, lon: Double, language: String): String {
        val la = String.format(Locale.US, "%.5f", lat)
        val lo = String.format(Locale.US, "%.5f", lon)
        return "$NOMINATIM_REVERSE?format=jsonv2&lat=$la&lon=$lo&zoom=10&addressdetails=1&accept-language=${enc(language)}"
    }

    fun reverse(lat: Double, lon: Double, language: String): Place? =
        parseReverse(Http.get(reverseUrl(lat, lon, language), mapOf("User-Agent" to Http.USER_AGENT)), lat, lon)

    fun parseReverse(json: String, lat: Double, lon: Double): Place? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.has("error")) return null
        val address = root.optJSONObject("address")
        val locality = listOf("city", "town", "village", "municipality", "hamlet", "suburb", "county")
            .firstNotNullOfOrNull { key -> address?.optString(key)?.takeIf { it.isNotBlank() } }
        val rootName = root.optString("name").takeIf { it.isNotBlank() }
        val name = locality ?: rootName ?: return null
        val admin1 = address?.optString("state")?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
        val country = address?.optString("country")?.takeIf { it.isNotBlank() }
        return Place(name = name, admin1 = admin1, country = country, lat = lat, lon = lon, isMyLocation = true)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
