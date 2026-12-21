package app.openbuien.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** WMO weather interpretation codes as used by Open-Meteo. English is the default, Dutch on nl devices. */
object WmoCodes {
    fun description(code: Int, language: String = Format.appLanguage()): String =
        if (language == "nl") dutch(code) else english(code)

    private fun english(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mainly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51 -> "Light drizzle"
        53 -> "Drizzle"
        55 -> "Dense drizzle"
        56, 57 -> "Freezing drizzle"
        61 -> "Light rain"
        63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71 -> "Light snow"
        73 -> "Snow"
        75 -> "Heavy snow"
        77 -> "Snow grains"
        80 -> "Light rain showers"
        81 -> "Rain showers"
        82 -> "Violent rain showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm with hail"
        else -> "Partly cloudy"
    }

    private fun dutch(code: Int): String = when (code) {
        0 -> "Helder"
        1 -> "Overwegend helder"
        2 -> "Gedeeltelijk bewolkt"
        3 -> "Bewolkt"
        45, 48 -> "Mist"
        51 -> "Lichte motregen"
        53 -> "Motregen"
        55 -> "Dichte motregen"
        56, 57 -> "Bevriezende motregen"
        61 -> "Lichte regen"
        63 -> "Regen"
        65 -> "Zware regen"
        66, 67 -> "Bevriezende regen"
        71 -> "Lichte sneeuwval"
        73 -> "Sneeuwval"
        75 -> "Zware sneeuwval"
        77 -> "Sneeuwkorrels"
        80 -> "Lichte regenbuien"
        81 -> "Regenbuien"
        82 -> "Zware regenbuien"
        85, 86 -> "Sneeuwbuien"
        95 -> "Onweer"
        96, 99 -> "Onweer met hagel"
        else -> "Wisselend bewolkt"
    }

    fun emoji(code: Int, isDay: Boolean = true): String = when (code) {
        0 -> if (isDay) "☀️" else "🌙"
        1 -> if (isDay) "🌤️" else "🌙"
        2 -> "⛅"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 56, 57 -> "🌦️"
        61, 63, 66, 67 -> "🌧️"
        65 -> "🌧️"
        71, 73, 75, 77, 85, 86 -> "🌨️"
        80, 81 -> "🌦️"
        82 -> "⛈️"
        95, 96, 99 -> "⛈️"
        else -> "⛅"
    }
}

object Format {
    /** Language used for in-code choices that are not Android string resources: "en" (default) or "nl". */
    fun appLanguage(): String = if (Locale.getDefault().language == "nl") "nl" else "en"

    fun temp(value: Double): String =
        if (value.isNaN()) "–" else "${value.roundToInt()}°"

    fun tempOne(value: Double): String =
        if (value.isNaN()) "–" else String.format(Locale.getDefault(), "%.1f°", value)

    fun mm(value: Double): String = String.format(Locale.getDefault(), "%.1f", value)

    private val compassEn = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    private val compassNl = listOf("N", "NO", "O", "ZO", "Z", "ZW", "W", "NW")

    fun windDirection(degrees: Int, language: String = appLanguage()): String {
        val normalized = ((degrees % 360) + 360) % 360
        val directions = if (language == "nl") compassNl else compassEn
        return directions[((normalized + 22) / 45) % 8]
    }

    fun hourLabel(instant: Instant, zone: ZoneId, language: String = appLanguage()): String {
        val pattern = if (language == "nl") "H'u'" else "HH:mm"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).withZone(zone).format(instant)
    }

    fun timeLabel(instant: Instant, zone: ZoneId): String =
        DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).withZone(zone).format(instant)
}
