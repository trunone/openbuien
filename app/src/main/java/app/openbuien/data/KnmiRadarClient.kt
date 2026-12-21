package app.openbuien.data

import org.json.JSONArray
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

/**
 * KNMI Data Platform, dataset radar_forecast 2.0 (CC BY 4.0).
 *
 * - Point values come from WMS GetFeatureInfo on layer "precipitation_nowcast".
 *   One request with a TIME range returns all 5-minute steps for the next 2 hours.
 * - Radar images come from WMS GetMap with the same reference_time/time pair.
 */
object KnmiRadarClient {
    private const val WMS = "https://anonymous.api.dataplatform.knmi.nl/wms/adaguc-server"
    private const val DATASET = "radar_forecast_2.0a"

    // Domain of the Dutch radar composite (also used for the GetMap bounding box).
    const val WEST = 0.0
    const val EAST = 10.856413
    const val SOUTH = 48.895298
    const val NORTH = 55.973562

    private const val GRID_W = 1000
    private const val GRID_H = 600
    private const val OVERLAY_W = 1024
    private const val OVERLAY_H = 1024
    private const val STYLE = "rainrate-blue-to-purple/shaded"

    private val WMS_TIME: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)

    fun contains(lat: Double, lon: Double): Boolean =
        lat in SOUTH..NORTH && lon in WEST..EAST

    fun capabilitiesUrl(): String =
        "$WMS?DATASET=$DATASET&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetCapabilities"

    /** Default reference_time (start of the nowcast run) from GetCapabilities. */
    fun parseReferenceTime(capabilitiesXml: String): Instant? {
        val tag = Regex("""<Dimension\s+name="reference_time"[^>]*>""").find(capabilitiesXml)?.value
            ?: return null
        val value = Regex("""default="([^"]+)"""").find(tag)?.groupValues?.getOrNull(1) ?: return null
        return runCatching { Instant.parse(value) }.getOrNull()
    }

    /** One WMS GetFeatureInfo request covering the whole 2 hour nowcast range. */
    fun nowcastUrl(lat: Double, lon: Double, referenceTime: Instant): String {
        val i = floor((lon - WEST) / (EAST - WEST) * GRID_W).toInt().coerceIn(0, GRID_W - 1)
        val j = floor((NORTH - lat) / (NORTH - SOUTH) * GRID_H).toInt().coerceIn(0, GRID_H - 1)
        val ref = WMS_TIME.format(referenceTime)
        val end = WMS_TIME.format(referenceTime.plus(Duration.ofHours(2)))
        return "$WMS?DATASET=$DATASET&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetFeatureInfo" +
            "&LAYERS=precipitation_nowcast&QUERY_LAYERS=precipitation_nowcast&STYLES=" +
            "&CRS=EPSG:4326&BBOX=$SOUTH,$WEST,$NORTH,$EAST&WIDTH=$GRID_W&HEIGHT=$GRID_H" +
            "&I=$i&J=$j&INFO_FORMAT=application/json&reference_time=$ref&TIME=$ref/$end"
    }

    fun parseNowcast(json: String): List<NowcastPoint> {
        val result = mutableListOf<NowcastPoint>()
        val arr = JSONArray(json)
        for (a in 0 until arr.length()) {
            val obj = arr.optJSONObject(a) ?: continue
            val data = obj.optJSONObject("data") ?: continue
            val outer = data.keys()
            while (outer.hasNext()) {
                // Key is the reference_time (or "" when a TIME range is used); values are time -> mm/h.
                val inner = data.optJSONObject(outer.next()) ?: continue
                val times = inner.keys()
                while (times.hasNext()) {
                    val t = times.next()
                    val value = inner.optString(t).toDoubleOrNull() ?: continue
                    val instant = runCatching { Instant.parse(t) }.getOrNull() ?: continue
                    result += NowcastPoint(instant, value)
                }
            }
        }
        // Deduplicate and sort chronologically.
        return result.associateBy { it.time }.values.sortedBy { it.time }
    }

    fun fetchReferenceTime(): Instant {
        val xml = Http.get(capabilitiesUrl())
        return parseReferenceTime(xml) ?: error("Geen reference_time in KNMI-capabilities")
    }

    fun fetchNowcast(lat: Double, lon: Double, referenceTime: Instant): List<NowcastPoint> =
        parseNowcast(Http.get(nowcastUrl(lat, lon, referenceTime)))

    fun frameUrl(time: Instant, referenceTime: Instant): String =
        "$WMS?DATASET=$DATASET&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=precipitation_nowcast&STYLES=$STYLE&CRS=CRS:84" +
            "&BBOX=$WEST,$SOUTH,$EAST,$NORTH&WIDTH=$OVERLAY_W&HEIGHT=$OVERLAY_H" +
            "&FORMAT=image/png&TRANSPARENT=TRUE&reference_time=${WMS_TIME.format(referenceTime)}" +
            "&TIME=${WMS_TIME.format(time)}"

    fun buildRadarData(referenceTime: Instant, zone: ZoneId): RadarData {
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).withZone(zone)
        val frames = (0..24).map { step ->
            val t = referenceTime.plus(Duration.ofMinutes(step * 5L))
            val label = timeFmt.format(t) + if (step == 0) "  +0 min" else "  +${step * 5} min"
            RadarFrame(t, label, frameUrl(t, referenceTime))
        }
        return RadarData(referenceTime, frames)
    }
}
