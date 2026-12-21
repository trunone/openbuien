package app.openbuien

import app.openbuien.data.Format
import app.openbuien.data.KnmiRadarClient
import app.openbuien.data.NowcastOutcome
import app.openbuien.data.NowcastPoint
import app.openbuien.data.NowcastSummaryCalculator
import app.openbuien.data.OpenMeteoClient
import app.openbuien.data.PlaceSearchClient
import app.openbuien.data.WmoCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DataParsingTest {

    private val sampleForecast = """
    {
      "latitude": 52.1, "longitude": 5.12, "timezone": "GMT", "utc_offset_seconds": 0,
      "current": {
        "time": "2026-12-21T16:30", "interval": 900,
        "temperature_2m": 8.0, "relative_humidity_2m": 86, "apparent_temperature": 5.4,
        "is_day": 0, "precipitation": 0.2, "rain": 0.2, "weather_code": 61,
        "cloud_cover": 89, "wind_speed_10m": 10.1, "wind_direction_10m": 197, "wind_gusts_10m": 19.1
      },
      "minutely_15": {
        "time": ["2026-12-21T16:30", "2026-12-21T16:45", "2026-12-21T17:00", "2026-12-21T17:15"],
        "precipitation": [0.0, 0.5, 0.0, 1.25],
        "weather_code": [3, 61, 3, 63]
      },
      "hourly": {
        "time": ["2026-12-21T16:00", "2026-12-21T17:00", "2026-12-21T18:00"],
        "temperature_2m": [8.0, 8.2, 7.9],
        "precipitation_probability": [35, 60, 20],
        "precipitation": [0.0, 1.4, 0.0],
        "weather_code": [61, 63, 3],
        "wind_speed_10m": [10.1, 14.0, 9.0]
      },
      "daily": {
        "time": ["2026-12-21", "2026-12-22"],
        "weather_code": [61, 3],
        "temperature_2m_max": [9.7, 7.1],
        "temperature_2m_min": [3.0, 5.5],
        "precipitation_sum": [3.2, 1.4],
        "precipitation_probability_max": [70, 43]
      }
    }
    """.trimIndent()

    @Test
    fun parseOpenMeteoForecast() {
        val f = OpenMeteoClient.parseForecast(sampleForecast)
        assertEquals(Instant.parse("2026-12-21T16:30:00Z"), f.current.time)
        assertEquals(8.0, f.current.temperature, 1e-9)
        assertEquals(5.4, f.current.feelsLike, 1e-9)
        assertEquals(61, f.current.weatherCode)
        assertEquals(89, f.current.cloudCover)
        assertEquals(19.1, f.current.windGustsKmh!!, 1e-9)
        assertFalse(f.current.isDay)

        assertEquals(4, f.minutely15.size)
        assertEquals(2.0, f.minutely15[1].rateMmPerHour, 1e-9) // 0.5 mm / 15 min = 2 mm/h
        assertEquals(5.0, f.minutely15[3].rateMmPerHour, 1e-9)

        assertEquals(3, f.hourly.size)
        assertEquals(60, f.hourly[1].precipitationProbability)
        assertEquals(1.4, f.hourly[1].precipitationMm, 1e-9)

        assertEquals(2, f.daily.size)
        assertEquals(9.7, f.daily[0].tempMax, 1e-9)
        assertEquals(70, f.daily[0].precipitationProbabilityMax)
    }

    @Test
    fun fallbackNowcastUsesQuarterHoursAroundNow() {
        val f = OpenMeteoClient.parseForecast(sampleForecast)
        val now = Instant.parse("2026-12-21T16:33:00Z")
        val points = OpenMeteoClient.fallbackNowcast(f, now)
        assertEquals(4, points.size)
        assertEquals(Instant.parse("2026-12-21T16:30:00Z"), points.first().time)
        assertEquals(2.0, points[1].rate, 1e-9)
        assertEquals(5.0, points[3].rate, 1e-9)
    }

    // ------------------------------------------------------------------ KNMI

    private val sampleCapabilities = """
        <WMS_Capabilities version="1.3.0">
          <Layer>
            <Name>precipitation_nowcast</Name>
            <Dimension name="time" units="ISO8601" default="2026-12-21T18:30:00Z" multipleValues="1" nearestValue="0" current="1">2026-12-14T16:35:00Z/2026-12-21T18:30:00Z/PT5M</Dimension>
            <Dimension name="reference_time" units="ISO8601" default="2026-12-21T16:30:00Z" multipleValues="1" nearestValue="0" current="1">2026-12-14T16:35:00Z/2026-12-21T16:30:00Z/PT5M</Dimension>
          </Layer>
        </WMS_Capabilities>
    """.trimIndent()

    private val sampleFeatureInfo = """
        [{"name":"precipitation_nowcast","layername":"precipitation_nowcast","variablename":"forecast",
          "standard_name":"forecast","units":"mm/hr",
          "point":{"SRS":"EPSG:4326","coords":"6.296720,52.316459"},
          "dims":["reference_time","time"],
          "data":{"":{"2026-12-21T16:30:00Z":"0.010000","2026-12-21T16:35:00Z":"0.000000","2026-12-21T16:40:00Z":"0.600000"}}}]
    """.trimIndent()

    @Test
    fun parseKnmiReferenceTimeAndNowcast() {
        val ref = KnmiRadarClient.parseReferenceTime(sampleCapabilities)
        assertEquals(Instant.parse("2026-12-21T16:30:00Z"), ref)

        val points = KnmiRadarClient.parseNowcast(sampleFeatureInfo)
        assertEquals(3, points.size)
        assertEquals(Instant.parse("2026-12-21T16:30:00Z"), points[0].time)
        assertEquals(0.01, points[0].rate, 1e-9)
        assertEquals(0.6, points[2].rate, 1e-9)
    }

    @Test
    fun knmiUrlsAreWellFormed() {
        val ref = Instant.parse("2026-12-21T16:30:00Z")
        assertTrue(KnmiRadarClient.contains(52.37, 4.89))
        assertTrue(KnmiRadarClient.contains(50.85, 4.35))
        assertFalse(KnmiRadarClient.contains(40.71, -74.0))

        val url = KnmiRadarClient.nowcastUrl(52.37, 4.89, ref)
        assertTrue(url.contains("REQUEST=GetFeatureInfo"))
        assertTrue(url.contains("QUERY_LAYERS=precipitation_nowcast"))
        assertTrue(url.contains("reference_time=2026-12-21T16:30:00Z"))
        assertTrue(url.contains("TIME=2026-12-21T16:30:00Z/2026-12-21T18:30:00Z"))
        assertTrue(url.contains("I=450")) // 4.89 / 10.856413 * 1000
        assertTrue(url.contains("J=305")) // (55.973562-52.37)/7.078264 * 600

        val frame = KnmiRadarClient.frameUrl(Instant.parse("2026-12-21T17:40:00Z"), ref)
        assertTrue(frame.contains("REQUEST=GetMap"))
        assertTrue(frame.contains("CRS=CRS:84"))
        assertTrue(frame.contains("WIDTH=1024"))
        assertTrue(frame.contains("TIME=2026-12-21T17:40:00Z"))
        assertTrue(frame.contains("STYLES=rainrate-blue-to-purple/shaded"))

        val radar = KnmiRadarClient.buildRadarData(ref, java.time.ZoneOffset.UTC)
        assertEquals(25, radar.frames.size)
        assertEquals("16:30  +0 min", radar.frames.first().label)
        assertEquals("18:30  +120 min", radar.frames.last().label)

        // Anonymous endpoint by default, authenticated endpoint when an API key is supplied.
        assertTrue(url.startsWith("https://anonymous.api.dataplatform.knmi.nl/wms/adaguc-server"))
        assertTrue(frame.startsWith("https://anonymous.api.dataplatform.knmi.nl/wms/adaguc-server"))
        val keyedUrl = KnmiRadarClient.nowcastUrl(52.37, 4.89, ref, "my-key")
        assertTrue(keyedUrl.startsWith("https://api.dataplatform.knmi.nl/wms/adaguc-server"))
        assertTrue(KnmiRadarClient.capabilitiesUrl("my-key").startsWith("https://api.dataplatform.knmi.nl/wms/adaguc-server"))
        assertTrue(KnmiRadarClient.frameUrl(Instant.parse("2026-12-21T17:40:00Z"), ref, "my-key")
            .startsWith("https://api.dataplatform.knmi.nl/wms/adaguc-server"))
    }

    // ------------------------------------------------------ summary logic

    private fun points(now: Instant, stepMin: Long, rates: List<Double>): List<NowcastPoint> =
        rates.mapIndexed { i, r -> NowcastPoint(now.plusSeconds(stepMin * 60 * i), r) }

    @Test
    fun summaryWhenDryAndRainStartsLater() {
        val now = Instant.parse("2026-12-21T16:33:00Z")
        // slots 16:30, 16:45, 17:00 ... ; rain starts at 17:00 => ±25 min from 16:33.
        val pts = points(Instant.parse("2026-12-21T16:30:00Z"), 15, listOf(0.0, 0.0, 0.4, 0.8, 0.2, 0.0, 0.0, 0.0, 0.0))
        val s = NowcastSummaryCalculator.summarize(pts, now)
        assertFalse(s.wetNow)
        assertEquals(NowcastOutcome.RAIN_STARTS, s.outcome)
        assertEquals(25, s.startsInMin)
        assertNull(s.stopsInMin)
        assertEquals(0.8, s.peakRate, 1e-9)
    }

    @Test
    fun summaryWhenWetAndStopsLater() {
        val now = Instant.parse("2026-12-21T16:33:00Z")
        val pts = points(Instant.parse("2026-12-21T16:30:00Z"), 15, listOf(0.6, 0.8, 0.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))
        val s = NowcastSummaryCalculator.summarize(pts, now)
        assertTrue(s.wetNow)
        assertEquals(NowcastOutcome.RAIN_STOPS, s.outcome)
        assertNull(s.startsInMin)
        assertEquals(40, s.stopsInMin) // slots 16:30/45/17:00 are wet, 17:15 is dry -> 42 min -> rounded to 40
    }

    @Test
    fun summaryDryAllTheTime() {
        val now = Instant.parse("2026-12-21T16:33:00Z")
        val pts = points(Instant.parse("2026-12-21T16:30:00Z"), 15, List(9) { 0.0 })
        val s = NowcastSummaryCalculator.summarize(pts, now)
        assertFalse(s.wetNow)
        assertEquals(NowcastOutcome.DRY, s.outcome)
        assertNull(s.startsInMin)
    }

    @Test
    fun summaryWetAllTheTime() {
        val now = Instant.parse("2026-12-21T16:33:00Z")
        val pts = points(Instant.parse("2026-12-21T16:30:00Z"), 15, List(9) { 0.5 })
        val s = NowcastSummaryCalculator.summarize(pts, now)
        assertTrue(s.wetNow)
        assertEquals(NowcastOutcome.RAIN_CONTINUES, s.outcome)
        assertNull(s.stopsInMin)
    }

    @Test
    fun summarySoonTransitionsWithFiveMinuteSteps() {
        // KNMI steps: 16:30 dry, 16:35 wet -> rain starts within ±5 min ("any moment").
        val now = Instant.parse("2026-12-21T16:32:00Z")
        val startsSoon = NowcastSummaryCalculator.summarize(
            points(Instant.parse("2026-12-21T16:30:00Z"), 5, listOf(0.0, 0.6, 0.6, 0.6, 0.6)),
            now
        )
        assertEquals(NowcastOutcome.RAIN_STARTS_SOON, startsSoon.outcome)
        assertEquals(5, startsSoon.startsInMin)

        // 16:30 wet, 16:35 dry -> rain stops within ±5 min.
        val stopsSoon = NowcastSummaryCalculator.summarize(
            points(Instant.parse("2026-12-21T16:30:00Z"), 5, listOf(0.6, 0.0, 0.0, 0.0, 0.0)),
            now
        )
        assertEquals(NowcastOutcome.RAIN_STOPS_SOON, stopsSoon.outcome)
        assertEquals(5, stopsSoon.stopsInMin)
    }

    @Test
    fun summaryEmpty() {
        val s = NowcastSummaryCalculator.summarize(emptyList(), Instant.now())
        assertFalse(s.wetNow)
        assertEquals(NowcastOutcome.UNAVAILABLE, s.outcome)
    }

    // ------------------------------------------------------------ places

    @Test
    fun parsePlaceSearchAndReverse() {
        val search = """
            {"results":[
              {"id":2745912,"name":"Utrecht","latitude":52.09083,"longitude":5.12222,
               "country_code":"NL","country":"Nederland","admin1":"Utrecht"},
              {"id":1,"name":"Zonder coordinaten"}
            ]}
        """.trimIndent()
        val places = PlaceSearchClient.parseSearch(search)
        assertEquals(1, places.size)
        assertEquals("Utrecht", places[0].name)
        assertEquals(52.09083, places[0].lat, 1e-9)
        assertEquals("Nederland", places[0].country)
        assertEquals("Nederland", places[0].regionLabel())

        val reverse = """
            {"place_id":1,"name":"Utrecht","display_name":"Utrecht, Nederland",
             "address":{"city":"Utrecht","state":"Utrecht","country":"Nederland","country_code":"nl"}}
        """.trimIndent()
        val place = PlaceSearchClient.parseReverse(reverse, 52.09, 5.12)
        assertNotNull(place)
        assertEquals("Utrecht", place!!.name)
        assertEquals("Nederland", place.country)
        assertTrue(place.isMyLocation)
        assertNull(PlaceSearchClient.parseReverse("""{"error":"Unable to geocode"}""", 0.0, 0.0))
    }

    @Test
    fun wmoCodesAreLocalizedWithEnglishDefault() {
        for (code in listOf(0, 1, 2, 3, 45, 51, 61, 65, 71, 80, 82, 95, 99)) {
            assertTrue(WmoCodes.description(code, "en").isNotBlank())
            assertTrue(WmoCodes.description(code, "nl").isNotBlank())
            assertTrue(WmoCodes.emoji(code).isNotBlank())
        }
        assertEquals("Heavy rain", WmoCodes.description(65, "en"))
        assertEquals("Zware regen", WmoCodes.description(65, "nl"))
        assertEquals("Overcast", WmoCodes.description(3, "en"))
        assertEquals("Bewolkt", WmoCodes.description(3, "nl"))
        // Any non-Dutch language falls back to English.
        assertEquals("Partly cloudy", WmoCodes.description(2, "de"))
    }

    @Test
    fun formattingFollowsLanguage() {
        val t = Instant.parse("2026-12-21T17:00:00Z")
        assertEquals("17:00", Format.hourLabel(t, java.time.ZoneOffset.UTC, "en"))
        assertEquals("17u", Format.hourLabel(t, java.time.ZoneOffset.UTC, "nl"))
        assertEquals("S", Format.windDirection(197, "en"))
        assertEquals("Z", Format.windDirection(197, "nl"))
        assertEquals("SW", Format.windDirection(225, "en"))
        assertEquals("ZW", Format.windDirection(225, "nl"))
    }
}
