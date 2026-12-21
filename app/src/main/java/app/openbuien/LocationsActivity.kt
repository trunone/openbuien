package app.openbuien

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import app.openbuien.data.Format
import app.openbuien.data.LocationStore
import app.openbuien.data.Place
import app.openbuien.data.PlaceSearchClient
import app.openbuien.util.DeviceLocation
import java.util.Locale
import java.util.concurrent.Executors

/** Lets the user pick the current location, search places and manage saved locations. */
class LocationsActivity : Activity() {

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_ADMIN = "admin1"
        const val EXTRA_COUNTRY = "country"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_MY_LOCATION = "is_my_location"
        private const val REQ_LOCATION_PERMISSION = 42
    }

    private lateinit var store: LocationStore
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var listLabel: TextView
    private lateinit var searchInput: EditText
    private lateinit var btnSearch: Button
    private lateinit var btnMyLocation: Button
    private lateinit var locationStatus: TextView
    private lateinit var adapter: PlaceAdapter

    private val executor = Executors.newSingleThreadExecutor()
    private var saved: List<Place> = emptyList()
    private var results: List<Place> = emptyList()
    private var showingResults = false
    private var searching = false
    private var busyMyLocation = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_locations)

        store = LocationStore(this)
        saved = store.getSaved()

        listView = findViewById(R.id.listView)
        emptyView = findViewById(R.id.emptyView)
        listLabel = findViewById(R.id.listLabel)
        searchInput = findViewById(R.id.searchInput)
        btnSearch = findViewById(R.id.btnSearch)
        btnMyLocation = findViewById(R.id.btnMyLocation)
        locationStatus = findViewById(R.id.locationStatus)

        searchInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        adapter = PlaceAdapter()
        listView.adapter = adapter
        listView.emptyView = emptyView

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        btnSearch.setOnClickListener { startSearch() }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                startSearch()
                true
            } else false
        }
        btnMyLocation.setOnClickListener { onMyLocationClicked() }

        listView.setOnItemClickListener { _, _, position, _ ->
            val place = adapter.getItem(position) ?: return@setOnItemClickListener
            if (showingResults) {
                store.add(place)
                returnPlace(place)
            } else {
                returnPlace(place)
            }
        }

        updateListMode()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- search

    private fun startSearch() {
        val query = searchInput.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            showSaved()
            return
        }
        if (searching) return
        searching = true
        showingResults = true
        results = emptyList()
        adapter.notifyDataSetChanged()
        listLabel.text = getString(R.string.searching)
        emptyView.text = getString(R.string.search_empty)
        btnSearch.isEnabled = false
        hideKeyboard()

        val language = Format.appLanguage() // place names follow the device language (nl or en)
        executor.execute {
            val outcome = runCatching { PlaceSearchClient.search(query, language) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                searching = false
                btnSearch.isEnabled = true
                outcome.onSuccess { found ->
                    results = found
                    showingResults = true
                    listLabel.text = getString(R.string.search_results)
                    emptyView.text = getString(R.string.search_empty)
                    adapter.notifyDataSetChanged()
                }.onFailure {
                    showingResults = false
                    updateListMode()
                    Toast.makeText(this, R.string.search_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showSaved() {
        showingResults = false
        results = emptyList()
        searching = false
        hideKeyboard()
        updateListMode()
    }

    private fun updateListMode() {
        if (!showingResults && !searching) {
            listLabel.text = getString(R.string.saved_locations)
        }
        emptyView.text = getString(if (showingResults) R.string.search_empty else R.string.saved_empty)
        adapter.notifyDataSetChanged()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    // ---------------------------------------------------------- my location

    private fun onMyLocationClicked() {
        if (busyMyLocation) return
        if (!DeviceLocation.hasPermission(this)) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQ_LOCATION_PERMISSION
            )
            return
        }
        fetchMyLocation()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_LOCATION_PERMISSION) return
        if (DeviceLocation.hasPermission(this)) {
            fetchMyLocation()
        } else {
            locationStatus.text = getString(R.string.location_permission_denied)
        }
    }

    private fun fetchMyLocation() {
        if (busyMyLocation) return
        busyMyLocation = true
        btnMyLocation.isEnabled = false
        locationStatus.text = getString(R.string.location_fetching)

        DeviceLocation.requestCurrent(this) { location ->
            if (isFinishing || isDestroyed) return@requestCurrent
            if (location == null) {
                busyMyLocation = false
                btnMyLocation.isEnabled = true
                locationStatus.text = getString(R.string.location_failed)
                return@requestCurrent
            }
            val lat = location.latitude
            val lon = location.longitude
            val language = Format.appLanguage() // place names follow the device language (nl or en)
            executor.execute {
                val place = runCatching { PlaceSearchClient.reverse(lat, lon, language) }.getOrNull()
                    ?: Place(
                        name = getString(R.string.my_location),
                        lat = lat,
                        lon = lon,
                        isMyLocation = true
                    )
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    busyMyLocation = false
                    btnMyLocation.isEnabled = true
                    locationStatus.text = ""
                    returnPlace(place.copy(isMyLocation = true))
                }
            }
        }
    }

    // ------------------------------------------------------------- helpers

    private fun confirmDelete(place: Place) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_location_title)
            .setMessage(getString(R.string.delete_location_message, place.name))
            .setPositiveButton(R.string.delete) { _, _ ->
                saved = store.remove(place)
                updateListMode()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun returnPlace(place: Place) {
        val data = Intent()
            .putExtra(EXTRA_NAME, place.name)
            .putExtra(EXTRA_ADMIN, place.admin1)
            .putExtra(EXTRA_COUNTRY, place.country)
            .putExtra(EXTRA_LAT, place.lat)
            .putExtra(EXTRA_LON, place.lon)
            .putExtra(EXTRA_MY_LOCATION, place.isMyLocation)
        setResult(RESULT_OK, data)
        finish()
    }

    private inner class PlaceAdapter : BaseAdapter() {
        override fun getCount(): Int = if (showingResults) results.size else saved.size

        override fun getItem(position: Int): Place? =
            if (showingResults) results.getOrNull(position) else saved.getOrNull(position)

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_place, parent, false)
            val place = getItem(position) ?: return view

            val nameView = view.findViewById<TextView>(R.id.placeName)
            val subView = view.findViewById<TextView>(R.id.placeSub)
            val action = view.findViewById<ImageButton>(R.id.placeAction)

            nameView.text = place.name
            val region = place.regionLabel()
            val coords = place.coordLabel()

            if (showingResults) {
                subView.text = listOf(region, coords).filter { it.isNotBlank() }.joinToString(" · ")
                action.setImageResource(R.drawable.ic_add)
                action.imageTintList = ColorStateList.valueOf(getColor(R.color.primary))
                action.contentDescription = getString(R.string.add)
                action.setOnClickListener {
                    store.add(place)
                    returnPlace(place)
                }
            } else {
                val selectedHere = LocationStore.sameCoords(place, store.getSelected())
                val prefix = if (selectedHere) getString(R.string.selected) + " · " else ""
                subView.text = prefix + listOf(region, coords).filter { it.isNotBlank() }.joinToString(" · ")
                action.setImageResource(R.drawable.ic_close)
                action.imageTintList = ColorStateList.valueOf(getColor(R.color.text_muted))
                action.contentDescription = getString(R.string.delete)
                action.setOnClickListener { confirmDelete(place) }
            }
            return view
        }
    }
}
