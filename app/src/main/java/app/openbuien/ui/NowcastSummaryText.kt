package app.openbuien.ui

import android.content.Context
import app.openbuien.R
import app.openbuien.data.NowcastOutcome
import app.openbuien.data.NowcastSummary

/** Localized sentence above the rain graph. */
fun NowcastSummary.localizedText(context: Context): String = when (outcome) {
    NowcastOutcome.UNAVAILABLE -> context.getString(R.string.summary_unavailable)
    NowcastOutcome.DRY -> context.getString(R.string.summary_dry)
    NowcastOutcome.RAIN_STARTS_SOON -> context.getString(R.string.summary_rain_starts_soon)
    NowcastOutcome.RAIN_STARTS -> context.getString(R.string.summary_rain_starts, startsInMin ?: 0)
    NowcastOutcome.RAIN_STOPS_SOON -> context.getString(R.string.summary_rain_stops_soon)
    NowcastOutcome.RAIN_STOPS -> context.getString(R.string.summary_rain_stops, stopsInMin ?: 0)
    NowcastOutcome.RAIN_CONTINUES -> context.getString(R.string.summary_rain_continues)
}
