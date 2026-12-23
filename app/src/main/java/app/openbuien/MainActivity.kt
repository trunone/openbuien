package app.openbuien

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import app.openbuien.alerts.AlertScheduler
import app.openbuien.data.Forecast
import app.openbuien.data.Format
import app.openbuien.data.HourlyPoint
import app.openbuien.data.KnmiRadarClient
import app.openbuien.data.LocationStore
import app.openbuien.data.Nowcast
import app.openbuien.data.NowcastSummaryCalculator
import app.openbuien.data.OpenMeteoClient
import app.openbuien.data.Place
import app.openbuien.data.PlaceSearchClient
import app.openbuien.data.RadarData
import app.openbuien.data.WmoCodes
import app.openbuien.ui.HourlyPrecipChartView
import app.openbuien.ui.RainGraphView
import app.openbuien.ui.localizedText
import app.openbuien.util.DeviceLocation
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity() {

    companion object {
        private const val REQ_LOCATIONS = 100
        private const val REQ_NOTIFICATIONS = 101
        private const val AUTO_REFRESH_CHECK_MS = 30_000L
        private const val STALE_AFTER_MS = 5 * 60_000L

        /**
         * Radar frame images in the WebView use this dummy URL. WebViewClient.shouldInterceptRequest
         * downloads the real KNMI image in Kotlin, so an optional KNMI API key can be sent as header.
         */
        private const val FRAME_PROXY_BASE = "https://radar.openbuien.invalid/frame/"
    }

    private lateinit var store: LocationStore

    // Header
    private lateinit var locationName: TextView
    private lateinit var locationSub: TextView
    private lateinit var btnRefresh: ImageButton

    // Cards
    private lateinit var currentTemp: TextView
    private lateinit var currentDesc: TextView
    private lateinit var currentRange: TextView
    private lateinit var currentIcon: TextView
    private lateinit var currentFeels: TextView
    private lateinit var currentWind: TextView
    private lateinit var currentPrecip: TextView
    private lateinit var currentCloud: TextView
    private lateinit var nowcastSummary: TextView
    private lateinit var nowcastSource: TextView
    private lateinit var rainGraph: RainGraphView
    private lateinit var radarWeb: WebView
    private lateinit var hourlyChart: HourlyPrecipChartView
    private lateinit var hourlyStrip: LinearLayout
    private lateinit var alertSwitch: Switch
    private lateinit var alertStatus: TextView
    private lateinit var updatedText: TextView

    // Multiple requests may overlap briefly after a location change; only the newest generation is rendered.
    private val executor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var selected: Place = LocationStore.DEFAULT_PLACE
    private var loading = false

    @Volatile
    private var loadGeneration = 0
    private var lastLoadedAt = 0L
    private var lastFixAt = 0L
    private var lastLabelAt = 0L
    private var locating = false

    private var radarReady = false
    private var lastRadarJson: String? = null
    @Volatile
    private var frameUrls: List<String> = emptyList()
    private val frameCache = ConcurrentHashMap<Int, ByteArray>()

    private var updatingSwitch = false

    private val autoRefresh = object : Runnable {
        override fun run() {
            val nowMs = System.currentTimeMillis()
            if (!loading && (lastLoadedAt == 0L || nowMs - lastLoadedAt > STALE_AFTER_MS)) {
                requestRefresh(showSpinner = false)
            }
            mainHandler.postDelayed(this, AUTO_REFRESH_CHECK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = LocationStore(this)
        selected = store.getSelected()

        locationName = findViewById(R.id.locationName)
        locationSub = findViewById(R.id.locationSub)
        btnRefresh = findViewById(R.id.btnRefresh)

        currentTemp = findViewById(R.id.currentTemp)
        currentDesc = findViewById(R.id.currentDesc)
        currentRange = findViewById(R.id.currentRange)
        currentIcon = findViewById(R.id.currentIcon)
        currentFeels = findViewById(R.id.currentFeels)
        currentWind = findViewById(R.id.currentWind)
        currentPrecip = findViewById(R.id.currentPrecip)
        currentCloud = findViewById(R.id.currentCloud)
        nowcastSummary = findViewById(R.id.nowcastSummary)
        nowcastSource = findViewById(R.id.nowcastSource)
        rainGraph = findViewById(R.id.rainGraph)
        radarWeb = findViewById(R.id.radarWeb)
        hourlyChart = findViewById(R.id.hourlyChart)
        hourlyStrip = findViewById(R.id.hourlyStrip)
        alertSwitch = findViewById(R.id.alertSwitch)
        alertStatus = findViewById(R.id.alertStatus)
        updatedText = findViewById(R.id.updatedText)

        findViewById<View>(R.id.locationBox).setOnClickListener {
            startActivityForResult(Intent(this, LocationsActivity::class.java), REQ_LOCATIONS)
        }
        btnRefresh.setOnClickListener { requestRefresh(showSpinner = true) }
        findViewById<ImageButton>(R.id.btnAbout).setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }
        findViewById<View>(R.id.footerAbout).setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }
        alertSwitch.setOnCheckedChangeListener { _, checked ->
            if (!updatingSwitch) onAlertSwitchChanged(checked)
        }

        setupWebView()
        updateLocationHeader()
        updateAlertUi()
        requestRefresh(showSpinner = true)
    }

    // ------------------------------------------------------------ lifecycle

    override fun onResume() {
        super.onResume()
        radarWeb.onResume()
        refreshMyLocationOnResume()
        mainHandler.removeCallbacks(autoRefresh)
        mainHandler.postDelayed(autoRefresh, AUTO_REFRESH_CHECK_MS)
        if (!loading && (lastLoadedAt == 0L || System.currentTimeMillis() - lastLoadedAt > STALE_AFTER_MS)) {
            requestRefresh(showSpinner = lastLoadedAt == 0L)
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(autoRefresh)
        radarWeb.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        radarWeb.destroy()
        super.onDestroy()
    }

    // ---------------------------------------------------------- location UI

    private fun updateLocationHeader() {
        locationName.text = selected.name
        val parts = mutableListOf<String>()
        if (selected.isMyLocation) parts += getString(R.string.my_location)
        val region = selected.regionLabel()
        if (region.isNotBlank()) parts += region
        parts += selected.coordLabel()
        locationSub.text = parts.joinToString(" · ")
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_LOCATIONS || resultCode != RESULT_OK || data == null) return

        val place = Place(
            name = data.getStringExtra(LocationsActivity.EXTRA_NAME) ?: "Locatie",
            admin1 = data.getStringExtra(LocationsActivity.EXTRA_ADMIN),
            country = data.getStringExtra(LocationsActivity.EXTRA_COUNTRY),
            lat = data.getDoubleExtra(LocationsActivity.EXTRA_LAT, 0.0),
            lon = data.getDoubleExtra(LocationsActivity.EXTRA_LON, 0.0),
            isMyLocation = data.getBooleanExtra(LocationsActivity.EXTRA_MY_LOCATION, false)
        )
        val changed = !LocationStore.sameCoords(place, selected) ||
            place.isMyLocation != selected.isMyLocation || place.name != selected.name
        selected = place
        store.setSelected(place)
        store.setLastKnownWet(null)
        store.lastProactiveAlertAt = 0L
        if (place.isMyLocation) {
            lastFixAt = System.currentTimeMillis()
            lastLabelAt = System.currentTimeMillis()
        }
        updateLocationHeader()
        if (changed) {
            lastLoadedAt = 0L
            // Supersedes any request that is still running for the previous location.
            requestRefresh(showSpinner = true)
        }
    }

    /** When "my location" is selected, follow the device and refresh the place label occasionally. */
    private fun refreshMyLocationOnResume() {
        if (!selected.isMyLocation) return
        if (!DeviceLocation.hasPermission(this)) return
        if (locating || System.currentTimeMillis() - lastFixAt < 30_000L) return

        locating = true
        val requestedFor = selected
        DeviceLocation.requestCurrent(this) { location ->
            locating = false
            lastFixAt = System.currentTimeMillis()
            if (location == null || isFinishing || isDestroyed) return@requestCurrent
            // Ignore a late GPS fix if the user switched to another location in the meantime.
            if (!selected.isMyLocation ||
                abs(selected.lat - requestedFor.lat) > 1e-6 || abs(selected.lon - requestedFor.lon) > 1e-6
            ) return@requestCurrent

            val moved = abs(location.latitude - selected.lat) > 0.001 || abs(location.longitude - selected.lon) > 0.001
            if (moved) {
                selected = selected.copy(lat = location.latitude, lon = location.longitude)
                store.setSelected(selected)
                updateLocationHeader()
                lastLoadedAt = 0L
                requestRefresh(showSpinner = true)
            }
            if (moved || System.currentTimeMillis() - lastLabelAt > 15 * 60_000L) {
                updateMyLocationLabel(location.latitude, location.longitude)
            }
        }
    }

    private fun updateMyLocationLabel(lat: Double, lon: Double) {
        lastLabelAt = System.currentTimeMillis()
        val language = Format.appLanguage()
        executor.execute {
            val place = runCatching { PlaceSearchClient.reverse(lat, lon, language) }.getOrNull() ?: return@execute
            runOnUiThread {
                if (isFinishing || isDestroyed || !selected.isMyLocation) return@runOnUiThread
                if (abs(selected.lat - lat) < 1e-6 && abs(selected.lon - lon) < 1e-6) {
                    val updated = place.copy(isMyLocation = true)
                    selected = updated
                    store.setSelected(updated)
                    updateLocationHeader()
                }
            }
        }
    }

    // ------------------------------------------------------------- refresh

    /**
     * Starts a load for the currently selected place. If another load is still in flight, it is
     * superseded: the generation counter invalidates its result and the new request starts
     * immediately on the thread pool, so the newest location always wins.
     */
    private fun requestRefresh(showSpinner: Boolean) {
        val generation = ++loadGeneration
        loading = true
        val place = selected
        val apiKey = store.knmiApiKey
        val knmiSourceLabel = getString(R.string.nowcast_source_knmi)
        val openMeteoSourceLabel = getString(R.string.nowcast_source_openmeteo)

        btnRefresh.isEnabled = false
        if (showSpinner) updatedText.text = getString(R.string.loading)

        executor.execute {
            // A newer request was queued before this one even started: skip it.
            if (generation != loadGeneration) return@execute

            val now = Instant.now()
            val zone = ZoneId.systemDefault()

            var forecast: Forecast? = null
            try {
                forecast = OpenMeteoClient.fetchForecast(place.lat, place.lon)
            } catch (_: Throwable) {
                forecast = null
            }
            // A newer location was selected while the forecast was in flight; skip the radar calls.
            if (generation != loadGeneration) return@execute

            var nowcast: Nowcast? = null
            var radarData: RadarData? = null

            if (forecast != null) {
                // KNMI radar nowcast + radar frames. Base URLs and times come from the open KNMI WMS.
                val referenceTime = runCatching { KnmiRadarClient.fetchReferenceTime(apiKey) }.getOrNull()
                if (generation != loadGeneration) return@execute
                if (referenceTime != null) {
                    radarData = runCatching { KnmiRadarClient.buildRadarData(referenceTime, zone, apiKey) }.getOrNull()
                    if (generation != loadGeneration) return@execute
                    if (KnmiRadarClient.contains(place.lat, place.lon)) {
                        val radarPoints = runCatching {
                            KnmiRadarClient.fetchNowcast(place.lat, place.lon, referenceTime, apiKey)
                        }.getOrNull()
                        if (generation != loadGeneration) return@execute
                        if (!radarPoints.isNullOrEmpty()) {
                            nowcast = Nowcast(
                                points = radarPoints,
                                sourceLabel = knmiSourceLabel,
                                isRadar = true
                            )
                        }
                    }
                }
                if (nowcast == null) {
                    val points = OpenMeteoClient.fallbackNowcast(forecast, now)
                    if (points.isNotEmpty()) {
                        nowcast = Nowcast(
                            points = points,
                            sourceLabel = openMeteoSourceLabel,
                            isRadar = false
                        )
                    }
                }
            }

            runOnUiThread {
                // Stale results (previous location / superseded refresh) are discarded without
                // touching the UI state; the newest generation owns the loading flag and button.
                if (generation != loadGeneration) return@runOnUiThread
                if (isFinishing || isDestroyed) return@runOnUiThread
                loading = false
                btnRefresh.isEnabled = true
                lastLoadedAt = System.currentTimeMillis()

                val fc = forecast
                if (fc != null) {
                    renderForecast(fc, nowcast, now)
                    renderRadar(radarData, place)
                    updatedText.text = getString(R.string.updated_at, Format.timeLabel(Instant.now(), zone))
                } else {
                    updatedText.text = getString(R.string.load_error)
                    Toast.makeText(this, R.string.load_error, Toast.LENGTH_LONG).show()
                    if (radarData != null) renderRadar(radarData, place)
                }
            }
        }
    }

    private fun renderForecast(forecast: Forecast, nowcast: Nowcast?, now: Instant) {
        val zone = ZoneId.systemDefault()
        val c = forecast.current

        currentTemp.text = Format.temp(c.temperature)
        currentDesc.text = WmoCodes.description(c.weatherCode)
        currentIcon.text = WmoCodes.emoji(c.weatherCode, c.isDay)
        currentFeels.text = getString(R.string.feels_like, Format.temp(c.feelsLike))
        val today = forecast.daily.firstOrNull()
        currentRange.text = if (today != null) {
            getString(R.string.range_max_min, Format.temp(today.tempMax), Format.temp(today.tempMin))
        } else ""
        currentWind.text = getString(
            R.string.wind_value,
            Format.windDirection(c.windDirectionDeg),
            c.windSpeedKmh.roundToInt()
        )
        currentPrecip.text = getString(R.string.precip_mm, Format.mm(c.precipitation))
        currentCloud.text = c.cloudCover?.let { getString(R.string.cloud_percent, it) } ?: "–"

        if (nowcast != null && nowcast.points.isNotEmpty()) {
            val summary = NowcastSummaryCalculator.summarize(nowcast.points, now)
            nowcastSummary.text = summary.localizedText(this)
            rainGraph.setData(nowcast.points, now)
            nowcastSource.text = nowcast.sourceLabel
        } else {
            nowcastSummary.text = getString(R.string.nowcast_unavailable)
            rainGraph.setData(emptyList(), now)
            nowcastSource.text = ""
        }

        // Next 24 hours from the current hour.
        val hourStart = now.truncatedTo(ChronoUnit.HOURS)
        val hours = forecast.hourly.filter { !it.time.isBefore(hourStart) }.take(24)
        hourlyChart.setData(hours)
        populateHourlyStrip(hours, zone)
    }

    private fun populateHourlyStrip(hours: List<HourlyPoint>, zone: ZoneId) {
        hourlyStrip.removeAllViews()
        for (h in hours) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(dp(58), LinearLayout.LayoutParams.WRAP_CONTENT)
                setPadding(dp(2), dp(4), dp(2), dp(4))
            }
            val localHour = h.time.atZone(zone).hour
            val isDay = localHour in 7..20
            cell.addView(cellText(Format.hourLabel(h.time, zone), 12f, R.color.text_muted, false))
            cell.addView(cellText(WmoCodes.emoji(h.weatherCode, isDay), 21f, R.color.text, false))
            cell.addView(cellText(Format.temp(h.temperature), 14f, R.color.text, true))
            cell.addView(cellText("${h.precipitationProbability ?: 0}%", 11f, R.color.text_muted, false))
            val mmColor = if (h.precipitationMm >= 0.05) R.color.primary else R.color.text_muted
            val mmBold = h.precipitationMm >= 0.05
            cell.addView(cellText("${Format.mm(h.precipitationMm)} mm", 11f, mmColor, mmBold))
            hourlyStrip.addView(cell)
        }
    }

    private fun cellText(text: String, sizeSp: Float, colorRes: Int, bold: Boolean): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(getColor(colorRes))
            gravity = Gravity.CENTER
            includeFontPadding = false
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(1) }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // -------------------------------------------------------------- radar

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        radarWeb.settings.javaScriptEnabled = true
        radarWeb.settings.domStorageEnabled = true
        radarWeb.settings.allowFileAccess = true
        radarWeb.settings.builtInZoomControls = false
        radarWeb.settings.displayZoomControls = false
        radarWeb.setBackgroundColor(Color.parseColor("#E7EEF7"))
        radarWeb.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                radarReady = true
                lastRadarJson?.let { json ->
                    view?.evaluateJavascript("window.renderRadar($json);", null)
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (!url.startsWith(FRAME_PROXY_BASE)) return null
                val index = url.substring(FRAME_PROXY_BASE.length).toIntOrNull() ?: return null
                val realUrl = frameUrls.getOrNull(index) ?: return emptyResponse(404, "Not Found")
                return try {
                    val bytes = frameCache[index] ?: KnmiRadarClient.fetchFrameBytes(realUrl, store.knmiApiKey).also {
                        frameCache[index] = it
                    }
                    WebResourceResponse(
                        "image/png", null, 200, "OK",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(bytes)
                    )
                } catch (_: Throwable) {
                    emptyResponse(502, "Bad Gateway")
                }
            }
        }
        radarWeb.loadUrl("file:///android_asset/radar/index.html")
    }

    private fun emptyResponse(status: Int, reason: String): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", status, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun renderRadar(radar: RadarData?, place: Place) {
        val root = JSONObject()
        val frames = JSONArray()
        val sourceFrames = radar?.frames ?: emptyList()
        // WebView requests the dummy URLs; shouldInterceptRequest supplies the real images.
        frameUrls = sourceFrames.map { it.url }
        frameCache.clear()
        sourceFrames.forEachIndexed { index, frame ->
            frames.put(JSONObject().put("label", frame.label).put("url", FRAME_PROXY_BASE + index))
        }
        root.put("frames", frames)
        root.put(
            "bounds",
            JSONArray()
                .put(JSONArray().put(KnmiRadarClient.SOUTH).put(KnmiRadarClient.WEST))
                .put(JSONArray().put(KnmiRadarClient.NORTH).put(KnmiRadarClient.EAST))
        )
        if (KnmiRadarClient.contains(place.lat, place.lon)) {
            root.put(
                "marker",
                JSONObject().put("lat", place.lat).put("lon", place.lon).put("label", place.name)
            )
        }
        root.put("message", if (frames.length() == 0) getString(R.string.radar_unavailable) else "")
        root.put(
            "labels",
            JSONObject()
                .put("play", getString(R.string.radar_play_pause))
                .put("time", getString(R.string.radar_time_slider))
                .put("osm", getString(R.string.map_osm_attribution))
        )

        val json = root.toString()
        lastRadarJson = json
        if (radarReady) {
            radarWeb.evaluateJavascript("window.renderRadar($json);", null)
        }
    }

    // ------------------------------------------------------------- alerts

    private fun updateAlertUi() {
        updatingSwitch = true
        alertSwitch.isChecked = store.alertsEnabled
        updatingSwitch = false
        alertStatus.text = getString(if (store.alertsEnabled) R.string.alerts_on else R.string.alerts_off)
    }

    private fun onAlertSwitchChanged(checked: Boolean) {
        if (checked) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
                return
            }
            enableAlerts()
        } else {
            disableAlerts()
        }
    }

    private fun enableAlerts() {
        store.alertsEnabled = true
        store.setLastKnownWet(null)
        store.lastProactiveAlertAt = 0L
        AlertScheduler.ensureChannel(this)
        AlertScheduler.schedule(this)
        updateAlertUi()
    }

    private fun disableAlerts() {
        store.alertsEnabled = false
        store.setLastKnownWet(null)
        AlertScheduler.cancel(this)
        AlertScheduler.cancelNotification(this)
        updateAlertUi()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_NOTIFICATIONS) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (granted) {
            enableAlerts()
        } else {
            updateAlertUi()
            Toast.makeText(this, R.string.alerts_no_permission, Toast.LENGTH_LONG).show()
        }
    }
}
