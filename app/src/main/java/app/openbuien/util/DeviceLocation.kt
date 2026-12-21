package app.openbuien.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/** Small helper around platform LocationManager (no Google Play Services dependency). */
object DeviceLocation {

    fun hasPermission(context: Context): Boolean {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun bestLastKnown(context: Context): Location? {
        if (!hasPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        return providers.mapNotNull { provider ->
            runCatching {
                if (provider == LocationManager.PASSIVE_PROVIDER || lm.isProviderEnabled(provider)) {
                    lm.getLastKnownLocation(provider)
                } else null
            }.getOrNull()
        }.maxByOrNull { it.time }
    }

    /**
     * Asks for one fresh fix on Android 11+ and falls back to the best last-known fix
     * (also used on older versions). Callback is always invoked on the main thread.
     */
    @SuppressLint("MissingPermission")
    fun requestCurrent(context: Context, callback: (Location?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        if (!hasPermission(context)) {
            main.post { callback(null) }
            return
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val fallback = bestLastKnown(context)
        if (lm == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            main.post { callback(fallback) }
            return
        }
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) {
            main.post { callback(fallback) }
            return
        }

        val done = AtomicBoolean(false)
        val signal = CancellationSignal()
        val timeout = Runnable {
            if (done.compareAndSet(false, true)) {
                runCatching { signal.cancel() }
                callback(fallback)
            }
        }
        main.postDelayed(timeout, 9_000L)
        try {
            lm.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
                main.post {
                    main.removeCallbacks(timeout)
                    if (done.compareAndSet(false, true)) callback(location ?: fallback)
                }
            }
        } catch (_: Throwable) {
            main.removeCallbacks(timeout)
            if (done.compareAndSet(false, true)) main.post { callback(fallback) }
        }
    }
}
