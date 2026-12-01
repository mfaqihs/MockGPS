package id.uji.mockgps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices

/**
 * Foreground service yang mengirim lokasi palsu (mock) ke provider GPS dan NETWORK
 * setiap 1 detik. Opsional: bergerak lurus dari titik awal ke titik tujuan
 * dengan kecepatan tertentu (untuk menguji tracking/geofence).
 */
class MockLocationService : Service() {

    companion object {
        const val EXTRA_LAT = "lat"
        const val EXTRA_LNG = "lng"
        const val EXTRA_ACCURACY = "accuracy"
        const val EXTRA_ALTITUDE = "altitude"
        const val EXTRA_TARGET_LAT = "target_lat"
        const val EXTRA_TARGET_LNG = "target_lng"
        const val EXTRA_SPEED_KMH = "speed_kmh"

        private const val CHANNEL_ID = "mock_gps"
        private const val NOTIF_ID = 1001
        private const val INTERVAL_MS = 1000L

        @Volatile var isRunning = false
        @Volatile var lastError: String? = null
        @Volatile var currentLat = 0.0
        @Volatile var currentLng = 0.0
    }

    private val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var lm: LocationManager
    private var fused: FusedLocationProviderClient? = null

    private var lat = 0.0
    private var lng = 0.0
    private var accuracy = 5f
    private var altitude = 10.0
    private var targetLat: Double? = null
    private var targetLng: Double? = null
    private var speedMps = 0f
    private var bearing = 0f

    private val tick = object : Runnable {
        override fun run() {
            step()
            pushLocation()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        lm = getSystemService(LOCATION_SERVICE) as LocationManager

        lat = intent.getDoubleExtra(EXTRA_LAT, 0.0)
        lng = intent.getDoubleExtra(EXTRA_LNG, 0.0)
        accuracy = intent.getFloatExtra(EXTRA_ACCURACY, 5f)
        altitude = intent.getDoubleExtra(EXTRA_ALTITUDE, 10.0)
        targetLat = if (intent.hasExtra(EXTRA_TARGET_LAT)) intent.getDoubleExtra(EXTRA_TARGET_LAT, 0.0) else null
        targetLng = if (intent.hasExtra(EXTRA_TARGET_LNG)) intent.getDoubleExtra(EXTRA_TARGET_LNG, 0.0) else null
        speedMps = intent.getFloatExtra(EXTRA_SPEED_KMH, 0f) / 3.6f

        startInForeground()

        if (!setupProviders()) {
            stopSelf()
            return START_NOT_STICKY
        }

        setupFused()

        lastError = null
        isRunning = true
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Mock GPS", NotificationManager.IMPORTANCE_LOW)
            )
        }
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        )
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Mock GPS aktif")
            .setContentText(String.format("%.6f, %.6f", lat, lng))
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    /** Daftarkan test provider. Gagal jika app belum dipilih sebagai Mock location app. */
    private fun setupProviders(): Boolean {
        for (p in providers) {
            try {
                try { lm.removeTestProvider(p) } catch (_: Exception) { }
                // Nilai 1 = POWER_USAGE_LOW / ACCURACY_FINE (sama di Criteria & ProviderProperties)
                @Suppress("DEPRECATION")
                lm.addTestProvider(
                    p, false, false, false, false,
                    true, true, true, 1, 1
                )
                lm.setTestProviderEnabled(p, true)
            } catch (e: SecurityException) {
                fail("Pilih app ini sebagai \"Select mock location app\" di Developer Options.")
                return false
            } catch (e: Exception) {
                fail("Gagal menyiapkan provider $p: ${e.message}")
                return false
            }
        }
        return true
    }

    /** Mock juga Fused Location (Google Play Services), dipakai kebanyakan aplikasi modern. */
    @SuppressLint("MissingPermission")
    private fun setupFused() {
        try {
            val client = LocationServices.getFusedLocationProviderClient(this)
            client.setMockMode(true)
                .addOnFailureListener { e ->
                    lastError = "Fused mock gagal: ${e.message}"
                    fused = null
                }
            fused = client
        } catch (e: Exception) {
            fused = null   // HP tanpa Google Play Services: tetap jalan via GPS/Network
        }
    }

    private fun makeLocation(provider: String): Location {
        val moving = targetLat != null && speedMps > 0f
        return Location(provider).apply {
            latitude = lat
            longitude = lng
            this.accuracy = this@MockLocationService.accuracy
            this.altitude = this@MockLocationService.altitude
            speed = if (moving) speedMps else 0f
            bearing = this@MockLocationService.bearing
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                verticalAccuracyMeters = 3f
                speedAccuracyMetersPerSecond = 0.5f
                bearingAccuracyDegrees = 5f
            }
        }
    }

    /** Gerakkan posisi menuju target (jika ada) sejauh kecepatan x interval. */
    private fun step() {
        val tLat = targetLat ?: return
        val tLng = targetLng ?: return
        if (speedMps <= 0f) return

        val res = FloatArray(2)
        Location.distanceBetween(lat, lng, tLat, tLng, res)
        val remaining = res[0]
        bearing = (res[1] + 360f) % 360f
        val stepM = speedMps * (INTERVAL_MS / 1000f)

        if (remaining <= stepM) {
            lat = tLat; lng = tLng
            targetLat = null; targetLng = null   // sampai tujuan, berhenti di sana
        } else {
            val f = stepM / remaining
            lat += (tLat - lat) * f
            lng += (tLng - lng) * f
        }
    }

    @SuppressLint("MissingPermission")
    private fun pushLocation() {
        for (p in providers) {
            try {
                lm.setTestProviderLocation(p, makeLocation(p))
            } catch (e: Exception) {
                fail("Gagal mengirim lokasi: ${e.message}")
                stopSelf()
                return
            }
        }
        fused?.let { client ->
            try { client.setMockLocation(makeLocation("fused")) } catch (_: Exception) { }
        }
        currentLat = lat
        currentLng = lng
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun fail(msg: String) {
        lastError = msg
        Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        try { fused?.setMockMode(false) } catch (_: Exception) { }
        if (::lm.isInitialized) {
            for (p in providers) {
                try { lm.setTestProviderEnabled(p, false) } catch (_: Exception) { }
                try { lm.removeTestProvider(p) } catch (_: Exception) { }
            }
        }
        isRunning = false
        super.onDestroy()
    }
}
