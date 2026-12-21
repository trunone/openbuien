package app.openbuien

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Html
import android.text.method.LinkMovementMethod
import android.widget.ImageButton
import android.widget.TextView

class AboutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        val linkColor = ColorStateList.valueOf(getColor(R.color.primary))
        val htmlViews = listOf(
            R.id.aboutIntro to R.string.about_intro,
            R.id.aboutKnmi to R.string.about_knmi,
            R.id.aboutOpenMeteo to R.string.about_openmeteo,
            R.id.aboutGeocoding to R.string.about_geocoding
        )
        for ((viewId, stringId) in htmlViews) {
            val tv = findViewById<TextView>(viewId)
            tv.text = Html.fromHtml(getString(stringId), Html.FROM_HTML_MODE_LEGACY)
            tv.movementMethod = LinkMovementMethod.getInstance()
            tv.setLinkTextColor(linkColor)
        }
    }
}
