package app.openbuien

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import app.openbuien.data.KnmiRadarClient
import app.openbuien.data.LocationStore

class AboutActivity : Activity() {

    private lateinit var store: LocationStore
    private lateinit var knmiKeyInput: EditText
    private lateinit var knmiKeyStatus: TextView
    private lateinit var knmiKeyTestResult: TextView
    private lateinit var btnTestKnmiKey: Button
    private var testingKey = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        store = LocationStore(this)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val intro = findViewById<TextView>(R.id.aboutIntro)
        intro.text = Html.fromHtml(getString(R.string.about_intro), Html.FROM_HTML_MODE_LEGACY)

        // The HTML snippets live (XML-escaped) in strings.xml / values-nl/strings.xml so both
        // languages can have their own formatted sources text with clickable links.
        val linkColor = ColorStateList.valueOf(getColor(R.color.primary))
        val sourceViews = listOf(
            R.id.aboutKnmi to R.string.about_knmi_html,
            R.id.aboutOpenMeteo to R.string.about_openmeteo_html,
            R.id.aboutGeocoding to R.string.about_geocoding_html
        )
        for ((viewId, stringId) in sourceViews) {
            val tv = findViewById<TextView>(viewId)
            tv.text = Html.fromHtml(getString(stringId), Html.FROM_HTML_MODE_LEGACY)
            tv.movementMethod = LinkMovementMethod.getInstance()
            tv.setLinkTextColor(linkColor)
        }

        knmiKeyInput = findViewById(R.id.knmiKeyInput)
        knmiKeyStatus = findViewById(R.id.knmiKeyStatus)
        knmiKeyTestResult = findViewById(R.id.knmiKeyTestResult)
        btnTestKnmiKey = findViewById(R.id.btnTestKnmiKey)
        knmiKeyInput.setText(store.knmiApiKey.orEmpty())
        updateKeyStatus()

        findViewById<Button>(R.id.btnSaveKnmiKey).setOnClickListener { saveKey() }
        btnTestKnmiKey.setOnClickListener { testKey() }
    }

    private fun saveKey() {
        if (testingKey) return
        val key = knmiKeyInput.text?.toString()?.trim().orEmpty()
        store.knmiApiKey = key.ifEmpty { null }
        knmiKeyInput.setText(key)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(knmiKeyInput.windowToken, 0)
        knmiKeyInput.clearFocus()
        knmiKeyTestResult.visibility = View.GONE
        updateKeyStatus()
        Toast.makeText(
            this,
            if (key.isEmpty()) R.string.knmi_key_removed else R.string.knmi_key_saved,
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Tests the key currently in the field against the authenticated KNMI WMS endpoint. */
    private fun testKey() {
        if (testingKey) return
        val key = knmiKeyInput.text?.toString()?.trim().orEmpty()
        if (key.isEmpty()) {
            showTestResult(getString(R.string.knmi_key_test_empty), ok = false)
            return
        }
        testingKey = true
        btnTestKnmiKey.isEnabled = false
        knmiKeyStatus.text = getString(R.string.knmi_key_testing)

        Thread {
            val result = KnmiRadarClient.testWmsKey(key)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                testingKey = false
                btnTestKnmiKey.isEnabled = true
                updateKeyStatus()
                when (result) {
                    KnmiRadarClient.KeyTestResult.OK ->
                        showTestResult(getString(R.string.knmi_key_test_ok), ok = true)
                    KnmiRadarClient.KeyTestResult.REJECTED ->
                        showTestResult(getString(R.string.knmi_key_test_rejected), ok = false)
                    KnmiRadarClient.KeyTestResult.INVALID ->
                        showTestResult(getString(R.string.knmi_key_test_invalid), ok = false)
                    KnmiRadarClient.KeyTestResult.UNREACHABLE ->
                        showTestResult(getString(R.string.knmi_key_test_unreachable), ok = false)
                    KnmiRadarClient.KeyTestResult.EMPTY ->
                        showTestResult(getString(R.string.knmi_key_test_empty), ok = false)
                }
            }
        }.start()
    }

    private fun showTestResult(message: String, ok: Boolean) {
        knmiKeyTestResult.text = message
        knmiKeyTestResult.setTextColor(getColor(if (ok) R.color.primary else R.color.error))
        knmiKeyTestResult.visibility = View.VISIBLE
    }

    private fun updateKeyStatus() {
        knmiKeyStatus.text = getString(
            if (store.knmiApiKey == null) R.string.knmi_key_status_none
            else R.string.knmi_key_status_set
        )
    }
}
