package app.openbuien.data

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

data class NowcastSummary(
    val wetNow: Boolean,
    val startsInMin: Int?,
    val stopsInMin: Int?,
    val peakRate: Double,
    val text: String
)

/** Turns nowcast points into the short human readable sentence shown above the graph. */
object NowcastSummaryCalculator {
    /** mm/hour from which we call it rain (KNMI radar values can be tiny, e.g. 0.01 mm/h). */
    const val WET_THRESHOLD = 0.1

    fun summarize(points: List<NowcastPoint>, now: Instant): NowcastSummary {
        val sorted = points.sortedBy { it.time }
        if (sorted.isEmpty()) {
            return NowcastSummary(false, null, null, 0.0, "Geen neerslagverwachting beschikbaar")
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

        return NowcastSummary(
            wetNow = wetNow,
            startsInMin = starts,
            stopsInMin = stops,
            peakRate = relevant.maxOf { it.rate },
            text = summaryText(wetNow, starts, stops)
        )
    }

    private fun minutesFromNow(now: Instant, t: Instant): Int {
        val minutes = Duration.between(now, t).seconds / 60.0
        return (minutes.coerceAtLeast(0.0) / 5.0).roundToInt() * 5
    }

    private fun summaryText(wet: Boolean, starts: Int?, stops: Int?): String = if (wet) {
        when {
            stops == null -> "Regen houdt de komende 2 uur aan"
            stops <= 5 -> "Regen stopt elk moment"
            else -> "Regen stopt over ±$stops min"
        }
    } else {
        when {
            starts == null -> "Het blijft de komende 2 uur droog"
            starts <= 5 -> "Regen begint elk moment"
            else -> "Regen begint over ±$starts min"
        }
    }

    fun intensityLabel(rate: Double): String = when {
        rate < WET_THRESHOLD -> "droog"
        rate < 0.5 -> "licht"
        rate < 2.5 -> "matig"
        else -> "zwaar"
    }
}
