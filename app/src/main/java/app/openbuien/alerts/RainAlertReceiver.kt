package app.openbuien.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.openbuien.R
import app.openbuien.data.KnmiRadarClient
import app.openbuien.data.LocationStore
import app.openbuien.data.NowcastPoint
import app.openbuien.data.NowcastSummaryCalculator
import app.openbuien.data.OpenMeteoClient
import java.time.Instant

/**
 * Runs about every 15 minutes via AlarmManager (inexact, so Doze may delay it).
 * It fetches the current nowcast for the selected location and posts a notification
 * when rain starts, stops, or is about to start.
 */
class RainAlertReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val store = LocationStore(app)
        if (!store.alertsEnabled) return

        val pendingResult = goAsync()
        Thread {
            try {
                check(app, store)
            } catch (_: Throwable) {
                // Keep silent in the background; the next alarm will try again.
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private fun check(context: Context, store: LocationStore) {
        val place = store.getSelected()
        val now = Instant.now()

        val points: List<NowcastPoint> = fetchPoints(place.lat, place.lon, now, store.knmiApiKey)
        if (points.isEmpty()) return

        val summary = NowcastSummaryCalculator.summarize(points, now)
        val previousWet = store.lastKnownWet()
        store.setLastKnownWet(summary.wetNow)

        val placeName = place.name
        val message: String? = when {
            previousWet == false && summary.wetNow -> {
                val stops = summary.stopsInMin
                if (stops != null) context.getString(R.string.alert_rain_stops, placeName, stops)
                else context.getString(R.string.alert_rain_now, placeName)
            }
            previousWet == true && !summary.wetNow -> {
                val nextStarts = summary.startsInMin
                if (nextStarts != null && nextStarts <= 120) {
                    context.getString(R.string.alert_dry_next, placeName, nextStarts)
                } else {
                    context.getString(R.string.alert_dry_now, placeName)
                }
            }
            else -> null
        }

        if (message != null) {
            AlertScheduler.notifyRain(context, context.getString(R.string.app_name) + " · " + placeName, message)
            return
        }

        // Proactive heads-up: dry now, rain expected within 90 minutes. Throttled to once per 2 hours.
        val starts = summary.startsInMin
        if (!summary.wetNow && starts != null && starts <= 90) {
            val nowMs = System.currentTimeMillis()
            if (nowMs - store.lastProactiveAlertAt > 2 * 60 * 60 * 1000L) {
                store.lastProactiveAlertAt = nowMs
                AlertScheduler.notifyRain(
                    context,
                    context.getString(R.string.app_name) + " · " + placeName,
                    context.getString(R.string.alert_rain_soon, starts, placeName)
                )
            }
        }
    }

    private fun fetchPoints(lat: Double, lon: Double, now: Instant, apiKey: String?): List<NowcastPoint> {
        if (KnmiRadarClient.contains(lat, lon)) {
            val reference = runCatching { KnmiRadarClient.fetchReferenceTime(apiKey) }.getOrNull()
            if (reference != null) {
                val points = runCatching { KnmiRadarClient.fetchNowcast(lat, lon, reference, apiKey) }.getOrNull()
                if (!points.isNullOrEmpty()) return points
            }
        }
        val forecast = OpenMeteoClient.fetchForecast(lat, lon)
        return OpenMeteoClient.fallbackNowcast(forecast, now)
    }
}
