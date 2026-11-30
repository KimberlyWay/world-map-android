package com.example.worldmap

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var mapView: WebView
    private lateinit var mapStatus: TextView
    private lateinit var searchInput: EditText
    private lateinit var progress: ProgressBar
    private lateinit var infoCard: View
    private lateinit var infoTitle: TextView
    private lateinit var infoAddress: TextView
    private lateinit var infoCoordinates: TextView
    private lateinit var tracker: LocationTracker

    private var mapReady = false
    private var selected: Place? = null
    private var typeIndex = 0

    /** Следует ли карта за пользователем: до тех пор, пока он сам не уйдёт в другое место. */
    private var follow = true

    /** При следующих координатах не только передвинуть карту, но и приблизить её. */
    private var needZoom = true

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Номер последнего запроса: ответы на более старые запросы игнорируются. */
    @Volatile
    private var latestRequest = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        mapView = findViewById(R.id.mapView)
        mapStatus = findViewById(R.id.mapStatus)
        searchInput = findViewById(R.id.searchInput)
        progress = findViewById(R.id.progress)
        infoCard = findViewById(R.id.infoCard)
        infoTitle = findViewById(R.id.infoTitle)
        infoAddress = findViewById(R.id.infoAddress)
        infoCoordinates = findViewById(R.id.infoCoordinates)

        typeIndex = getPreferences(Context.MODE_PRIVATE)
            .getInt(KEY_TYPE, 0)
            .coerceIn(0, MAP_TYPES.lastIndex)

        tracker = LocationTracker(this) { showMyLocation(it) }

        setUpMap()
        setUpButtons()

        if (savedInstanceState == null && !tracker.hasPermission()) askLocationPermission()
    }

    // ---------- Карта ----------

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUpMap() {
        mapView.settings.javaScriptEnabled = true
        mapView.settings.domStorageEnabled = true
        // Карта управляется касаниями. Без этого страница перехватывает ввод у строки поиска.
        mapView.isFocusable = false
        mapView.isFocusableInTouchMode = false
        mapView.setBackgroundColor(0xFF111113.toInt())
        // Через этот объект страница карты вызывает код приложения.
        mapView.addJavascriptInterface(MapBridge(), "Android")
        mapView.webViewClient = object : WebViewClient() {
            // Внешние ссылки (условия Google и т. п.) открываются в браузере, а не внутри карты.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                openOutside(Intent(Intent.ACTION_VIEW, request.url))
                return true
            }
        }
        mapView.webChromeClient = object : WebChromeClient() {
            // Сообщения и ошибки страницы видны в Logcat под тегом MapJS.
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                Log.d("MapJS", "${message.messageLevel()}: ${message.message()}")
                return true
            }
        }
        loadMap()
    }

    private fun loadMap() {
        mapReady = false
        mapStatus.setText(R.string.map_loading)
        mapStatus.visibility = View.VISIBLE
        val html = assets.open("map.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
            .replace("__API_KEY__", ApiKeys.GOOGLE_MAPS)
        // Базовый адрес даёт странице защищённое происхождение (https).
        mapView.loadDataWithBaseURL(PAGE_URL, html, "text/html", "UTF-8", null)
    }

    /** Выполнить функцию на странице карты. Передаются только числа и фиксированные строки. */
    private fun runOnMap(script: String) {
        if (mapReady) mapView.evaluateJavascript(script, null)
    }

    /** Методы вызываются из JavaScript в фоновом потоке, поэтому переходим в главный. */
    private inner class MapBridge {
        @JavascriptInterface
        fun onMapReady() {
            mainHandler.post {
                mapReady = true
                mapStatus.visibility = View.GONE
                runOnMap("setMapType('${MAP_TYPES[typeIndex].id}')")
                selected?.let { runOnMap("showPin(${it.lat}, ${it.lon})") }
                tracker.last?.let { showMyLocation(it) }
            }
        }

        @JavascriptInterface
        fun onMapClick(lat: Double, lon: Double, zoom: Double) {
            mainHandler.post { describePoint(lat, lon, zoom) }
        }

        @JavascriptInterface
        fun onMapDragged() {
            mainHandler.post { follow = false }
        }

        @JavascriptInterface
        fun onMapError(reason: String) {
            mainHandler.post {
                mapReady = false
                mapStatus.setText(
                    if (reason == "auth") R.string.error_key else R.string.error_map
                )
                mapStatus.visibility = View.VISIBLE
            }
        }
    }

    // ---------- Моё местоположение ----------

    private fun showMyLocation(fix: LocationFix) {
        if (!mapReady) return
        runOnMap("setMyLocation(${fix.lat}, ${fix.lon}, ${fix.accuracy})")
        if (!follow) return
        if (needZoom) {
            needZoom = false
            runOnMap("centerOn(${fix.lat}, ${fix.lon}, $MY_ZOOM)")
        } else {
            runOnMap("moveTo(${fix.lat}, ${fix.lon})")
        }
    }

    /** Кнопка «Где я»: проверяет разрешение и настройки, затем показывает пользователя. */
    private fun goToMyLocation() {
        follow = true
        needZoom = true
        when {
            !tracker.hasPermission() -> askLocationPermission()
            !tracker.isEnabled() -> {
                Toast.makeText(this, R.string.location_off, Toast.LENGTH_LONG).show()
                openOutside(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            else -> {
                tracker.start()
                val fix = tracker.last
                if (fix == null) {
                    Toast.makeText(this, R.string.location_waiting, Toast.LENGTH_SHORT).show()
                } else {
                    showMyLocation(fix)
                }
            }
        }
    }

    private fun askLocationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                REQUEST_LOCATION
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_LOCATION || grantResults.isEmpty()) return
        if (tracker.hasPermission()) {
            tracker.start()
        } else {
            showPermissionHelp()
        }
    }

    /** После отказа Android может больше не показывать запрос — предлагаем настройки. */
    private fun showPermissionHelp() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setMessage(R.string.permission_needed)
            .setPositiveButton(R.string.action_settings) { _, _ ->
                openOutside(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    )
                )
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    // ---------- Кнопки, поиск, карточка ----------

    private fun setUpButtons() {
        findViewById<ImageButton>(R.id.searchButton).setOnClickListener { search() }
        searchInput.setOnEditorActionListener { _, actionId, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                search()
                true
            } else {
                false
            }
        }
        findViewById<ImageButton>(R.id.zoomInButton).setOnClickListener { runOnMap("zoomBy(1)") }
        findViewById<ImageButton>(R.id.zoomOutButton).setOnClickListener { runOnMap("zoomBy(-1)") }
        findViewById<ImageButton>(R.id.myLocationButton).setOnClickListener { goToMyLocation() }
        findViewById<ImageButton>(R.id.worldButton).setOnClickListener {
            follow = false
            runOnMap("showWorld()")
        }
        findViewById<ImageButton>(R.id.styleButton).setOnClickListener { chooseMapType() }
        findViewById<ImageButton>(R.id.closeCardButton).setOnClickListener { select(null) }
        infoCoordinates.setOnClickListener { copyCoordinates() }
        mapStatus.setOnClickListener { loadMap() }
    }

    private fun chooseMapType() {
        val titles = MAP_TYPES.map { getString(it.titleRes) }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.style_dialog_title)
            .setSingleChoiceItems(titles, typeIndex) { dialog, which ->
                dialog.dismiss()
                typeIndex = which
                getPreferences(Context.MODE_PRIVATE).edit().putInt(KEY_TYPE, which).apply()
                runOnMap("setMapType('${MAP_TYPES[which].id}')")
            }
            .show()
    }

    /** Поиск по названию: запрос к Places API, затем список найденных мест. */
    private fun search() {
        val query = searchInput.text.toString().trim()
        if (query.isEmpty()) return
        hideKeyboard()
        val me = tracker.last
        val body = GoogleApi.searchBody(query, me?.lat, me?.lon)
        request(GoogleApi.SEARCH_URL, body, GoogleApi.SEARCH_FIELDS) { answer ->
            val places = GoogleApi.parseSearch(answer)
            when (places.size) {
                0 -> Toast.makeText(this, R.string.nothing_found, Toast.LENGTH_SHORT).show()
                1 -> showFound(places[0])
                else -> showResults(places)
            }
        }
    }

    private fun showResults(places: List<Place>) {
        val titles = places.map { "${it.name}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.results_title)
            .setItems(titles) { _, which -> showFound(places[which]) }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showFound(place: Place) {
        follow = false
        select(place)
        val box = place.bounds
        runOnMap(
            "showPlace(${place.lat}, ${place.lon}, " +
                "${box?.south}, ${box?.west}, ${box?.north}, ${box?.east})"
        )
    }

    /** Нажатие на карту: ставим метку и спрашиваем у Geocoding API, что находится в этой точке. */
    private fun describePoint(lat: Double, lon: Double, zoom: Double) {
        follow = false
        val pending = Place(getString(R.string.loading_place), "", lat, lon)
        select(pending)
        request(GoogleApi.reverseUrl(lat, lon)) { answer ->
            select(
                GoogleApi.parseReverse(answer, lat, lon, zoom)
                    ?: pending.copy(name = getString(R.string.unknown_place))
            )
        }
    }

    private fun request(
        url: String,
        body: String? = null,
        fieldMask: String? = null,
        onSuccess: (String) -> Unit
    ) {
        val number = ++latestRequest
        progress.visibility = View.VISIBLE
        executor.execute {
            // Пока ждали очереди, пользователь мог нажать ещё раз: старый запрос не отправляем.
            if (number != latestRequest) return@execute
            val result = try {
                Result.success(GoogleClient.request(url, body, fieldMask))
            } catch (e: IOException) {
                Result.failure(e)
            }
            mainHandler.post {
                if (isFinishing || number != latestRequest) return@post
                progress.visibility = View.GONE
                result.onSuccess(onSuccess).onFailure { showRequestError(it) }
            }
        }
    }

    private fun showRequestError(error: Throwable) {
        if (selected?.name == getString(R.string.loading_place)) {
            select(selected?.copy(name = getString(R.string.unknown_place)))
        }
        val message = when ((error as? ApiException)?.code) {
            429 -> R.string.error_limit
            401, 403 -> R.string.error_key
            null -> R.string.error_network
            else -> R.string.error_service
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** Показывает карточку и метку выбранного места; null — скрывает их. */
    private fun select(place: Place?) {
        selected = place
        if (place == null) {
            // Крестик на карточке отменяет и ещё не пришедший ответ.
            latestRequest++
            progress.visibility = View.GONE
            infoCard.visibility = View.GONE
            runOnMap("clearPin()")
            return
        }
        runOnMap("showPin(${place.lat}, ${place.lon})")
        infoCard.visibility = View.VISIBLE
        infoTitle.text = place.name
        infoAddress.text = place.address
        val showAddress = place.address.isNotEmpty() && place.address != place.name
        infoAddress.visibility = if (showAddress) View.VISIBLE else View.GONE
        infoCoordinates.text = GoogleApi.formatCoordinates(place.lat, place.lon)
    }

    private fun copyCoordinates() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("coordinates", infoCoordinates.text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun hideKeyboard() {
        val keyboard = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(searchInput.windowToken, 0)
        searchInput.clearFocus()
    }

    private fun openOutside(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.error_no_app, Toast.LENGTH_SHORT).show()
        }
    }

    // Геолокация работает только пока экран виден: так не тратится батарея.
    override fun onStart() {
        super.onStart()
        tracker.start()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        tracker.stop()
        super.onStop()
    }

    override fun onDestroy() {
        executor.shutdown()
        mapView.destroy()
        super.onDestroy()
    }

    /** Вид карты: id понимает функция setMapType на странице. */
    private class MapType(val id: String, val titleRes: Int)

    private companion object {
        const val PAGE_URL = "https://appassets.androidplatform.net/"
        const val KEY_TYPE = "map_type"
        const val REQUEST_LOCATION = 1
        const val MY_ZOOM = 15

        val MAP_TYPES = listOf(
            MapType("roadmap", R.string.style_roadmap),
            MapType("satellite", R.string.style_satellite),
            MapType("hybrid", R.string.style_hybrid),
            MapType("terrain", R.string.style_terrain),
            MapType("dark", R.string.style_dark)
        )
    }
}
