package app.openbuien.data

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/** What the nowcast means in words; the UI layer turns this into a localized sentence. */
enum class NowcastOutcome {
    UNAVAILABLE,
    DRY,
    RAIN_STARTS_SOON,
    RAIN_STARTS,
    RAIN_STOPS_SOON,
    RAIN_STOPS,
    RAIN_CONTINUES
}

data class NowcastSummary(
    val outcome: NowcastOutcome,
    val wetNow: Boolean,
    val startsInMin: Int?,
    val stopsInMin: Int?,
    val peakRate: Double
)

/** Turns nowcast points into the structured summary shown above the graph. */
object NowcastSummaryCalculator {
    /** mm/hour from which we call it rain (KNMI radar values can be tiny, e.g. 0.01 mm/h). */
    const val WET_THRESHOLD = 0.1

    fun summarize(points: List<NowcastPoint>, now: Instant): NowcastSummary {
        val sorted = points.sortedBy { it.time }
        if (sorted.isEmpty()) {
            return NowcastSummary(NowcastOutcome.UNAVAILABLE, false, null, null, 0.0)
        }

        // Ignore the past, but keep one slot just before "now" so the current 5/15 minute block is included.
        val relevant = sorted.filter {
            !it.time.isBefore(now.minusSeconds(10 * 60)) && !it.time.isAfter(now.plusSeconds(130 * 60))
        }.ifEmpty { sorted }

        val currentIndex = relevant.indexOfFirst { !it.time.isBefore(now.minusSeconds(450)) }
            .let { if (it < 0) relevant.lastIndex else it }

        val wetNow = relevant[currentIndex].rate >= WET_THRESHOLD
        var starts: Int? = null
        var stops: Int? = null

        if (wetNow) {
            val idx = (currentIndex + 1 until relevant.size).firstOrNull { relevant[it].rate < WET_THRESHOLD }
            if (idx != null) stops = minutesFromNow(now, relevant[idx].time)
        } else {
            val idx = (currentIndex + 1 until relevant.size).firstOrNull { relevant[it].rate >= WET_THRESHOLD }
            if (idx != null) starts = minutesFromNow(now, relevant[idx].time)
        }

        val outcome = if (wetNow) {
            val stop = stops
            when {
                stop == null -> NowcastOutcome.RAIN_CONTINUES
                stop <= 5 -> NowcastOutcome.RAIN_STOPS_SOON
                else -> NowcastOutcome.RAIN_STOPS
            }
        } else {
            val start = starts
            when {
                start == null -> NowcastOutcome.DRY
                start <= 5 -> NowcastOutcome.RAIN_STARTS_SOON
                else -> NowcastOutcome.RAIN_STARTS
            }
        }

        return NowcastSummary(
            outcome = outcome,
            wetNow = wetNow,
            startsInMin = starts,
            stopsInMin = stops,
            peakRate = relevant.maxOf { it.rate }
        )
    }

    private fun minutesFromNow(now: Instant, t: Instant): Int {
        val minutes = Duration.between(now, t).seconds / 60.0
        return (minutes.coerceAtLeast(0.0) / 5.0).roundToInt() * 5
    }
}
