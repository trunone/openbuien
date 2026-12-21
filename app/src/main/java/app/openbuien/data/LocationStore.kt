package app.openbuien.data

import android.content.Context
import org.json.JSONArray
import kotlin.math.abs

/** Local storage in SharedPreferences. Nothing leaves the device except the API requests. */
class LocationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getSaved(): List<Place> {
        val raw = prefs.getString(KEY_SAVED, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Place.fromJson(it) } }
        }.getOrDefault(emptyList()).filter { !it.isMyLocation }
    }

    fun saveAll(places: List<Place>) {
        val arr = JSONArray()
        places.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_SAVED, arr.toString()).apply()
    }

    fun add(place: Place): List<Place> {
        val list = getSaved().filterNot { sameCoords(it, place) }.toMutableList()
        list.add(0, place.copy(isMyLocation = false))
        saveAll(list)
        return list
    }

    fun remove(place: Place): List<Place> {
        val list = getSaved().filterNot { sameCoords(it, place) }
        saveAll(list)
        return list
    }

    fun getSelected(): Place {
        val raw = prefs.getString(KEY_SELECTED, null) ?: return DEFAULT_PLACE
        return runCatching { Place.fromJson(org.json.JSONObject(raw)) }.getOrDefault(DEFAULT_PLACE)
    }

    fun setSelected(place: Place) {
        prefs.edit().putString(KEY_SELECTED, place.toJson().toString()).apply()
    }

    /** Persists updated coordinates of the "my location" entry without touching the saved list. */
    fun updateSelectedCoordinates(lat: Double, lon: Double) {
        val cur = getSelected()
        if (abs(cur.lat - lat) > 1e-4 || abs(cur.lon - lon) > 1e-4) {
            setSelected(cur.copy(lat = lat, lon = lon))
        }
    }

    var alertsEnabled: Boolean
        get() = prefs.getBoolean(KEY_ALERTS, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ALERTS, value).apply()
        }

    /** Last observed precipitation state, used to detect transitions for rain alerts. */
    fun lastKnownWet(): Boolean? = when {
        !prefs.contains(KEY_LAST_WET) -> null
        else -> prefs.getBoolean(KEY_LAST_WET, false)
    }

    fun setLastKnownWet(wet: Boolean?) {
        val e = prefs.edit()
        if (wet == null) e.remove(KEY_LAST_WET) else e.putBoolean(KEY_LAST_WET, wet)
        e.apply()
    }

    var lastProactiveAlertAt: Long
        get() = prefs.getLong(KEY_LAST_PROACTIVE_AT, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_PROACTIVE_AT, value).apply()
        }

    /** Optional free KNMI Data Platform API key. When empty the anonymous WMS is used. */
    var knmiApiKey: String?
        get() = prefs.getString(KEY_KNMI_KEY, null)?.takeIf { it.isNotBlank() }
        set(value) {
            val trimmed = value?.trim().orEmpty()
            val editor = prefs.edit()
            if (trimmed.isEmpty()) editor.remove(KEY_KNMI_KEY) else editor.putString(KEY_KNMI_KEY, trimmed)
            editor.apply()
        }

    companion object {
        const val PREFS = "openbuien"
        const val KEY_KNMI_KEY = "knmi_api_key"
        const val KEY_SAVED = "saved_locations"
        const val KEY_SELECTED = "selected_location"
        const val KEY_ALERTS = "alerts_enabled"
        const val KEY_LAST_WET = "last_known_wet"
        const val KEY_LAST_PROACTIVE_AT = "last_proactive_alert_at"

        val DEFAULT_PLACE = Place("Utrecht", "Utrecht", "Nederland", 52.0907, 5.1214)

        fun sameCoords(a: Place, b: Place): Boolean =
            abs(a.lat - b.lat) < 1e-4 && abs(a.lon - b.lon) < 1e-4
    }
}
