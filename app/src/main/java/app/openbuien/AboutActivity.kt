package app.openbuien

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import app.openbuien.data.LocationStore

class AboutActivity : Activity() {

    // Kept here (instead of in strings.xml) so aapt does not strip the <br> and <a href> tags.
    private val knmiHtml =
        "<b>KNMI radarnowcast</b> (<i>radar_forecast</i> 2.0) — 5-minuten-neerslagverwachting " +
            "tot 2 uur vooruit voor Nederland en omstreken, opgehaald via de WMS van de KNMI Data Platform. " +
            "Licentie: CC BY 4.0.<br>" +
            "<a href=\"https://dataplatform.knmi.nl/dataset/radar-forecast-2-0\">" +
            "dataplatform.knmi.nl/dataset/radar-forecast-2-0</a>"

    private val openMeteoHtml =
        "<b>Open-Meteo</b> — actueel weer, 24-uursverwachting en (buiten het KNMI-radargebied) " +
            "15-minutenneerslag. Open-Meteo combineert open weermodellen (o.a. DWD ICON, ECMWF, NOAA GFS). " +
            "Licentie data: CC BY 4.0; de API is gratis voor niet-commercieel gebruik.<br>" +
            "<a href=\"https://open-meteo.com/\">open-meteo.com</a>"

    private val geocodingHtml =
        "<b>Open-Meteo Geocoding</b> (GeoNames) — plaatsen zoeken.<br>" +
            "<b>OpenStreetMap &amp; Nominatim</b> — kaarttegels en omgekeerd geocoderen. " +
            "© OpenStreetMap-bijdragers, ODbL.<br>" +
            "<b>Leaflet</b> — kaartbibliotheek (BSD-2-Clause)."

    private lateinit var store: LocationStore
    private lateinit var knmiKeyInput: EditText
    private lateinit var knmiKeyStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        store = LocationStore(this)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val intro = findViewById<TextView>(R.id.aboutIntro)
        intro.text = Html.fromHtml(getString(R.string.about_intro), Html.FROM_HTML_MODE_LEGACY)

        val linkColor = ColorStateList.valueOf(getColor(R.color.primary))
        val linkedViews = listOf(
            R.id.aboutKnmi to knmiHtml,
            R.id.aboutOpenMeteo to openMeteoHtml,
            R.id.aboutGeocoding to geocodingHtml
        )
        for ((viewId, html) in linkedViews) {
            val tv = findViewById<TextView>(viewId)
            tv.text = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
            tv.movementMethod = LinkMovementMethod.getInstance()
            tv.setLinkTextColor(linkColor)
        }

        knmiKeyInput = findViewById(R.id.knmiKeyInput)
        knmiKeyStatus = findViewById(R.id.knmiKeyStatus)
        knmiKeyInput.setText(store.knmiApiKey.orEmpty())
        updateKeyStatus()

        findViewById<Button>(R.id.btnSaveKnmiKey).setOnClickListener { saveKey() }
    }

    private fun saveKey() {
        val key = knmiKeyInput.text?.toString()?.trim().orEmpty()
        store.knmiApiKey = key.ifEmpty { null }
        knmiKeyInput.setText(key)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(knmiKeyInput.windowToken, 0)
        knmiKeyInput.clearFocus()
        updateKeyStatus()
        Toast.makeText(
            this,
            if (key.isEmpty()) R.string.knmi_key_removed else R.string.knmi_key_saved,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun updateKeyStatus() {
        knmiKeyStatus.text = getString(
            if (store.knmiApiKey == null) R.string.knmi_key_status_none
            else R.string.knmi_key_status_set
        )
    }
}
