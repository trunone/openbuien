package app.openbuien.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** Client and parsers for Open-Meteo (open weather models + 15 minute precipitation). */
object OpenMeteoClient {
    private const val BASE = "https://api.open-meteo.com/v1/forecast"
    private const val CURRENT =
        "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,rain," +
            "weather_code,cloud_cover,wind_speed_10m,wind_direction_10m,wind_gusts_10m"
    private const val HOURLY =
        "temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m"
    private const val DAILY =
        "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max"

    fun forecastUrl(lat: Double, lon: Double): String {
        val la = String.format(Locale.US, "%.4f", lat)
        val lo = String.format(Locale.US, "%.4f", lon)
        return "$BASE?latitude=$la&longitude=$lo" +
            "&current=$CURRENT&hourly=$HOURLY&daily=$DAILY" +
            "&minutely_15=precipitation,weather_code&forecast_minutely_15=12" +
            "&forecast_days=2&timezone=GMT&wind_speed_unit=kmh&precipitation_unit=mm"
    }

    fun fetchForecast(lat: Double, lon: Double): Forecast =
        parseForecast(Http.get(forecastUrl(lat, lon)))

    fun parseForecast(json: String): Forecast {
        val root = JSONObject(json)

        val cur = root.getJSONObject("current")
        val current = CurrentWeather(
            time = parseGmt(cur.getString("time")),
            temperature = cur.getDouble("temperature_2m"),
            feelsLike = cur.getDouble("apparent_temperature"),
            humidity = cur.nullableInt("relative_humidity_2m"),
            precipitation = cur.optDouble("precipitation", 0.0),
            weatherCode = cur.optInt("weather_code", 0),
            cloudCover = cur.nullableInt("cloud_cover"),
            windSpeedKmh = cur.optDouble("wind_speed_10m", 0.0),
            windDirectionDeg = cur.optInt("wind_direction_10m", 0),
            windGustsKmh = cur.nullableDouble("wind_gusts_10m"),
            isDay = cur.optInt("is_day", 1) == 1
        )

        val minutely = mutableListOf<MinutelyPoint>()
        root.optJSONObject("minutely_15")?.let { m ->
            val times = m.getJSONArray("time")
            val precs = m.getJSONArray("precipitation")
            val codes = m.optJSONArray("weather_code")
            for (i in 0 until times.length()) {
                minutely += MinutelyPoint(
                    time = parseGmt(times.getString(i)),
                    precipitationMm = precs.doubleOr(0.0, i),
                    weatherCode = codes?.intOrNull(i)
                )
            }
        }

        val hourly = mutableListOf<HourlyPoint>()
        root.optJSONObject("hourly")?.let { h ->
            val times = h.getJSONArray("time")
            val temps = h.getJSONArray("temperature_2m")
            val probs = h.optJSONArray("precipitation_probability")
            val precs = h.optJSONArray("precipitation")
            val codes = h.optJSONArray("weather_code")
            val winds = h.optJSONArray("wind_speed_10m")
            for (i in 0 until times.length()) {
                hourly += HourlyPoint(
                    time = parseGmt(times.getString(i)),
                    temperature = temps.optDouble(i, Double.NaN),
                    precipitationProbability = probs?.intOrNull(i),
                    precipitationMm = precs?.doubleOr(0.0, i) ?: 0.0,
                    weatherCode = codes?.intOrNull(i) ?: 0,
                    windSpeedKmh = winds?.doubleOr(0.0, i) ?: 0.0
                )
            }
        }

        val daily = mutableListOf<DailyPoint>()
        root.optJSONObject("daily")?.let { d ->
            val dates = d.getJSONArray("time")
            val codes = d.optJSONArray("weather_code")
            val maxs = d.optJSONArray("temperature_2m_max")
            val mins = d.optJSONArray("temperature_2m_min")
            val sums = d.optJSONArray("precipitation_sum")
            val probs = d.optJSONArray("precipitation_probability_max")
            for (i in 0 until dates.length()) {
                daily += DailyPoint(
                    date = LocalDate.parse(dates.getString(i)),
                    weatherCode = codes?.intOrNull(i) ?: 0,
                    tempMax = maxs?.optDouble(i, Double.NaN) ?: Double.NaN,
                    tempMin = mins?.optDouble(i, Double.NaN) ?: Double.NaN,
                    precipitationSumMm = sums?.doubleOr(0.0, i) ?: 0.0,
                    precipitationProbabilityMax = probs?.intOrNull(i)
                )
            }
        }

        return Forecast(current, minutely, hourly, daily)
    }

    /**
     * Fallback nowcast derived from Open-Meteo's 15-minute precipitation sums
     * (mm per 15 minutes -> mm per hour). Used outside the KNMI radar domain.
     */
    fun fallbackNowcast(forecast: Forecast, now: Instant): List<NowcastPoint> =
        forecast.minutely15
            .filter { !it.time.isBefore(now.minusSeconds(8 * 60)) && !it.time.isAfter(now.plusSeconds(135 * 60)) }
            .take(9)
            .map { NowcastPoint(it.time, it.rateMmPerHour) }

    private fun parseGmt(s: String): Instant =
        LocalDateTime.parse(s).toInstant(ZoneOffset.UTC)

    private fun JSONObject.nullableInt(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null

    private fun JSONObject.nullableDouble(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key) else null

    private fun JSONArray.doubleOr(fallback: Double, index: Int): Double =
        if (index in 0 until length() && !isNull(index)) optDouble(index, fallback) else fallback

    private fun JSONArray.intOrNull(index: Int): Int? =
        if (index in 0 until length() && !isNull(index)) optInt(index) else null
}
