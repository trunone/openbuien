package app.openbuien.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.openbuien.data.LocationStore

/** Re-schedules the rain check after a reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val store = LocationStore(context)
        if (store.alertsEnabled) {
            AlertScheduler.schedule(context)
        }
    }
}
