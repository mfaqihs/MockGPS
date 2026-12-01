package id.uji.mockgps

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var etLat: EditText
    private lateinit var etLng: EditText
    private lateinit var etAccuracy: EditText
    private lateinit var etAltitude: EditText
    private lateinit var cbMove: CheckBox
    private lateinit var etTargetLat: EditText
    private lateinit var etTargetLng: EditText
    private lateinit var etSpeed: EditText
    private lateinit var etDate: EditText
    private lateinit var etTime: EditText
    private lateinit var tvStatus: TextView
    private lateinit var tvTimeStatus: TextView
    private lateinit var rbTarget: RadioButton

    // Peta
    private lateinit var map: MapView
    private lateinit var startMarker: Marker
    private lateinit var targetMarker: Marker
    private lateinit var currentMarker: Marker
    private lateinit var route: Polyline
    private val uiHandler = Handler(Looper.getMainLooper())
    private val liveUpdater = object : Runnable {
        override fun run() {
            updateStatus()
            updateCurrentMarker()
            uiHandler.postDelayed(this, 1000)
        }
    }

    private val prefs by lazy { getSharedPreferences("mockgps", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // osmdroid wajib punya user agent & cache config sebelum MapView dibuat
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = packageName
        setContentView(R.layout.activity_main)

        etLat = findViewById(R.id.etLat)
        etLng = findViewById(R.id.etLng)
        etAccuracy = findViewById(R.id.etAccuracy)
        etAltitude = findViewById(R.id.etAltitude)
        cbMove = findViewById(R.id.cbMove)
        etTargetLat = findViewById(R.id.etTargetLat)
        etTargetLng = findViewById(R.id.etTargetLng)
        etSpeed = findViewById(R.id.etSpeed)
        etDate = findViewById(R.id.etDate)
        etTime = findViewById(R.id.etTime)
        tvStatus = findViewById(R.id.tvStatus)
        tvTimeStatus = findViewById(R.id.tvTimeStatus)
        rbTarget = findViewById(R.id.rbTarget)

        loadPrefs()
        setupMap()

        // Kalau koordinat diketik manual, marker ikut berpindah
        listOf(etLat, etLng, etTargetLat, etTargetLng).forEach {
            it.doAfterTextChanged { refreshMarkers() }
        }
        cbMove.setOnCheckedChangeListener { _, _ -> refreshMarkers() }
        findViewById<Button>(R.id.btnCenter).setOnClickListener {
            startMarker.position?.let { p -> map.controller.animateTo(p) }
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startMock() }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            stopService(Intent(this, MockLocationService::class.java))
            tvStatus.postDelayed({ updateStatus() }, 300)
        }
        findViewById<Button>(R.id.btnDevOptions).setOnClickListener {
            openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        }
        findViewById<Button>(R.id.btnDateSettings).setOnClickListener {
            openSettings(Settings.ACTION_DATE_SETTINGS)
        }
        findViewById<Button>(R.id.btnSetTimeRoot).setOnClickListener { setTimeWithRoot() }
        findViewById<Button>(R.id.btnAutoTime).setOnClickListener {
            runRoot("settings put global auto_time 1; settings put global auto_time_zone 1",
                "Waktu otomatis diaktifkan kembali.")
        }

        requestPermissionsIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        uiHandler.post(liveUpdater)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(liveUpdater)
        map.onPause()
        savePrefs()
        super.onPause()
    }

    // ---------------- Peta ----------------

    @SuppressLint("ClickableViewAccessibility")
    private fun setupMap() {
        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
        map.controller.setZoom(16.0)

        // Agar geser peta tidak ikut menggulir halaman
        map.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

        val tapOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                onMapTap(p); return true
            }
            override fun longPressHelper(p: GeoPoint): Boolean = false
        })

        route = Polyline(map).apply {
            outlinePaint.color = 0xFF1E88E5.toInt()
            outlinePaint.strokeWidth = 8f
        }
        startMarker = Marker(map).apply {
            title = "Titik awal"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }
        targetMarker = Marker(map).apply {
            title = "Titik tujuan"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon?.mutate()?.setTint(0xFFE53935.toInt())
        }
        currentMarker = Marker(map).apply {
            title = "Posisi palsu saat ini"
            icon = ContextCompat.getDrawable(this@MainActivity, android.R.drawable.ic_menu_mylocation)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        }
        map.overlays.add(tapOverlay)

        refreshMarkers()
        parsePoint(etLat, etLng)?.let { map.controller.setCenter(it) }
    }

    private fun onMapTap(p: GeoPoint) {
        val lat = String.format(Locale.US, "%.6f", p.latitude)
        val lng = String.format(Locale.US, "%.6f", p.longitude)
        if (rbTarget.isChecked) {
            etTargetLat.setText(lat)
            etTargetLng.setText(lng)
            cbMove.isChecked = true
        } else {
            etLat.setText(lat)
            etLng.setText(lng)
        }
        refreshMarkers()
    }

    private fun parsePoint(a: EditText, b: EditText): GeoPoint? {
        val lat = a.text.toString().replace(',', '.').toDoubleOrNull() ?: return null
        val lng = b.text.toString().replace(',', '.').toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
        return GeoPoint(lat, lng)
    }

    private fun Overlay.setShown(shown: Boolean) {
        val has = map.overlays.contains(this)
        if (shown && !has) map.overlays.add(this)
        if (!shown && has) map.overlays.remove(this)
    }

    private fun refreshMarkers() {
        if (!::map.isInitialized) return
        val start = parsePoint(etLat, etLng)
        val target = if (cbMove.isChecked) parsePoint(etTargetLat, etTargetLng) else null

        start?.let { startMarker.position = it }
        target?.let { targetMarker.position = it }
        if (start != null && target != null) route.setPoints(listOf(start, target))

        route.setShown(start != null && target != null)
        startMarker.setShown(start != null)
        targetMarker.setShown(target != null)
        map.invalidate()
    }

    private fun updateCurrentMarker() {
        if (MockLocationService.isRunning) {
            currentMarker.position = GeoPoint(
                MockLocationService.currentLat, MockLocationService.currentLng)
            currentMarker.setShown(true)
        } else {
            currentMarker.setShown(false)
        }
        map.invalidate()
    }

    // ---------------- Lokasi palsu ----------------

    private fun startMock() {
        val start = parsePoint(etLat, etLng)
        if (start == null) {
            toast("Latitude/longitude tidak valid"); return
        }
        val lat = start.latitude
        val lng = start.longitude
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissionsIfNeeded()
            toast("Izinkan akses lokasi dulu"); return
        }

        val intent = Intent(this, MockLocationService::class.java).apply {
            putExtra(MockLocationService.EXTRA_LAT, lat)
            putExtra(MockLocationService.EXTRA_LNG, lng)
            putExtra(MockLocationService.EXTRA_ACCURACY,
                etAccuracy.text.toString().toFloatOrNull() ?: 5f)
            putExtra(MockLocationService.EXTRA_ALTITUDE,
                etAltitude.text.toString().toDoubleOrNull() ?: 10.0)
        }

        if (cbMove.isChecked) {
            val target = parsePoint(etTargetLat, etTargetLng)
            val speed = etSpeed.text.toString().replace(',', '.').toFloatOrNull()
            if (target == null || speed == null || speed <= 0f) {
                toast("Isi titik tujuan dan kecepatan (km/jam) dengan benar"); return
            }
            intent.putExtra(MockLocationService.EXTRA_TARGET_LAT, target.latitude)
            intent.putExtra(MockLocationService.EXTRA_TARGET_LNG, target.longitude)
            intent.putExtra(MockLocationService.EXTRA_SPEED_KMH, speed)
        }

        savePrefs()
        ContextCompat.startForegroundService(this, intent)
        tvStatus.postDelayed({ updateStatus() }, 800)
    }

    private fun updateStatus() {
        val err = MockLocationService.lastError
        tvStatus.text = when {
            MockLocationService.isRunning ->
                "Status: AKTIF  (%.6f, %.6f)".format(
                    MockLocationService.currentLat, MockLocationService.currentLng)
            err != null -> "Status: berhenti — $err"
            else -> "Status: tidak aktif"
        }
    }

    // ---------------- Tanggal & waktu ----------------

    /** Ubah jam sistem. Hanya bisa di HP yang sudah di-root. */
    private fun setTimeWithRoot() {
        val input = "${etDate.text.toString().trim()} ${etTime.text.toString().trim()}"
        val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
        val date = try { parser.parse(input) } catch (e: Exception) { null }
        if (date == null) {
            toast("Format: tanggal yyyy-MM-dd dan jam HH:mm"); return
        }
        // Format toybox `date`: MMDDhhmmCCYY.ss
        val arg = SimpleDateFormat("MMddHHmmyyyy.ss", Locale.US).format(date)
        savePrefs()
        runRoot(
            "settings put global auto_time 0; date $arg; " +
                "am broadcast -a android.intent.action.TIME_SET",
            "Waktu sistem diubah ke $input"
        )
    }

    private fun runRoot(cmd: String, okMsg: String) {
        tvTimeStatus.text = "Menjalankan…"
        Thread {
            val result = try {
                val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
                val err = p.errorStream.bufferedReader().readText()
                val code = p.waitFor()
                if (code == 0) okMsg else "Gagal (kode $code): $err"
            } catch (e: Exception) {
                "Root tidak tersedia. Ubah manual lewat tombol Pengaturan Tanggal & Waktu."
            }
            runOnUiThread { tvTimeStatus.text = result }
        }.start()
    }

    // ---------------- Utilitas ----------------

    private fun requestPermissionsIfNeeded() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 1)
        }
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun loadPrefs() {
        etLat.setText(prefs.getString("lat", "-6.175392"))
        etLng.setText(prefs.getString("lng", "106.827153"))
        etAccuracy.setText(prefs.getString("acc", "5"))
        etAltitude.setText(prefs.getString("alt", "10"))
        cbMove.isChecked = prefs.getBoolean("move", false)
        etTargetLat.setText(prefs.getString("tlat", "-6.186486"))
        etTargetLng.setText(prefs.getString("tlng", "106.834091"))
        etSpeed.setText(prefs.getString("speed", "5"))
        etDate.setText(prefs.getString("date", "2026-12-01"))
        etTime.setText(prefs.getString("time", "08:00"))
    }

    private fun savePrefs() {
        prefs.edit()
            .putString("lat", etLat.text.toString())
            .putString("lng", etLng.text.toString())
            .putString("acc", etAccuracy.text.toString())
            .putString("alt", etAltitude.text.toString())
            .putBoolean("move", cbMove.isChecked)
            .putString("tlat", etTargetLat.text.toString())
            .putString("tlng", etTargetLng.text.toString())
            .putString("speed", etSpeed.text.toString())
            .putString("date", etDate.text.toString())
            .putString("time", etTime.text.toString())
            .apply()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
