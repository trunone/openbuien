package app.openbuien.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

data class Place(
    val name: String,
    val admin1: String? = null,
    val country: String? = null,
    val lat: Double,
    val lon: Double,
    val isMyLocation: Boolean = false
) {
    /** Subtitle shown under the location name in the list/header. */
    fun regionLabel(): String {
        val parts = listOfNotNull(admin1, country)
            .filter { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
            .distinct()
        return parts.joinToString(", ")
    }

    fun coordLabel(): String =
        String.format(Locale.getDefault(), "%.4f, %.4f", lat, lon)

    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .putOpt("admin1", admin1)
        .putOpt("country", country)
        .put("lat", lat)
        .put("lon", lon)
        .put("isMyLocation", isMyLocation)

    companion object {
        fun fromJson(o: JSONObject): Place = Place(
            name = o.optString("name", "Locatie"),
            admin1 = if (o.has("admin1") && !o.isNull("admin1")) o.getString("admin1") else null,
            country = if (o.has("country") && !o.isNull("country")) o.getString("country") else null,
            lat = o.getDouble("lat"),
            lon = o.getDouble("lon"),
            isMyLocation = o.optBoolean("isMyLocation", false)
        )
    }
}

data class CurrentWeather(
    val time: Instant,
    val temperature: Double,
    val feelsLike: Double,
    val humidity: Int?,
    val precipitation: Double,
    val weatherCode: Int,
    val cloudCover: Int?,
    val windSpeedKmh: Double,
    val windDirectionDeg: Int,
    val windGustsKmh: Double?,
    val isDay: Boolean
)

data class MinutelyPoint(
    val time: Instant,
    /** Precipitation sum for the 15 minute interval, in mm. */
    val precipitationMm: Double,
    val weatherCode: Int?
) {
    val rateMmPerHour: Double get() = precipitationMm * 4.0
}

data class HourlyPoint(
    val time: Instant,
    val temperature: Double,
    val precipitationProbability: Int?,
    val precipitationMm: Double,
    val weatherCode: Int,
    val windSpeedKmh: Double
)

data class DailyPoint(
    val date: LocalDate,
    val weatherCode: Int,
    val tempMax: Double,
    val tempMin: Double,
    val precipitationSumMm: Double,
    val precipitationProbabilityMax: Int?
)

data class Forecast(
    val current: CurrentWeather,
    val minutely15: List<MinutelyPoint>,
    val hourly: List<HourlyPoint>,
    val daily: List<DailyPoint>
)

/** One step of a precipitation nowcast. Rate is always in mm/hour. */
data class NowcastPoint(
    val time: Instant,
    val rate: Double
)

data class Nowcast(
    val points: List<NowcastPoint>,
    /** Short label shown under the graph. */
    val sourceLabel: String,
    /** True when this is the 5-minute KNMI radar nowcast. */
    val isRadar: Boolean
)

data class RadarFrame(
    val time: Instant,
    val label: String,
    val url: String
)

data class RadarData(
    val referenceTime: Instant,
    val frames: List<RadarFrame>
)
