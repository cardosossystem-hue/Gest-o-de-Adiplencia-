package br.com.cardosossystem.apipax.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Handler
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CollectorLocationService : Service(), LocationListener {
    companion object {
        const val ACTION_START = "br.com.cardosossystem.apipax.tracking.START"
        const val ACTION_STOP = "br.com.cardosossystem.apipax.tracking.STOP"
        const val EXTRA_URL = "url"
        const val EXTRA_KEY = "key"
        const val EXTRA_ORG = "org"
        const val EXTRA_USER = "user"
        const val EXTRA_ACCESS = "access"
        const val EXTRA_REFRESH = "refresh"
        const val EXTRA_EXPIRY = "expiry"
        private const val CHANNEL_ID = "apipax_location_tracking"
        private const val NOTIFICATION_ID = 7314
        private const val PREFS = "apipax_tracking_secure"
        private const val QUEUE_PREFS = "apipax_location_queue"
        private const val QUEUE_KEY = "pending"
    }

    private val io = Executors.newSingleThreadExecutor()
    private val uploading = AtomicBoolean(false)
    private lateinit var locations: LocationManager
    private val securePrefs by lazy { securePreferences() }
    private val queuePrefs by lazy { getSharedPreferences(QUEUE_PREFS, Context.MODE_PRIVATE) }
    private var started = false
    private val handler = Handler(Looper.getMainLooper())
    private val retryQueue = object : Runnable {
        override fun run() {
            if (started) {
                flushQueue()
                handler.postDelayed(this, 60_000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        locations = getSystemService(LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START) saveConfig(intent)
        if (!hasConfig()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val backgroundAllowed = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        val notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if ((!fine && !coarse) || !backgroundAllowed || !notificationsAllowed) {
            stopTracking()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        startLocationUpdates()
        handler.removeCallbacks(retryQueue)
        handler.postDelayed(retryQueue, 60_000L)
        return START_STICKY
    }

    private fun securePreferences() = EncryptedSharedPreferences.create(
        this,
        PREFS,
        MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private fun saveConfig(intent: Intent) {
        securePrefs.edit()
            .putString(EXTRA_URL, intent.getStringExtra(EXTRA_URL))
            .putString(EXTRA_KEY, intent.getStringExtra(EXTRA_KEY))
            .putString(EXTRA_ORG, intent.getStringExtra(EXTRA_ORG))
            .putString(EXTRA_USER, intent.getStringExtra(EXTRA_USER))
            .putString(EXTRA_ACCESS, intent.getStringExtra(EXTRA_ACCESS))
            .putString(EXTRA_REFRESH, intent.getStringExtra(EXTRA_REFRESH))
            .putLong(EXTRA_EXPIRY, intent.getLongExtra(EXTRA_EXPIRY, 0L))
            .apply()
    }

    private fun hasConfig(): Boolean =
        !securePrefs.getString(EXTRA_URL, null).isNullOrBlank() &&
        !securePrefs.getString(EXTRA_KEY, null).isNullOrBlank() &&
        !securePrefs.getString(EXTRA_ORG, null).isNullOrBlank() &&
        !securePrefs.getString(EXTRA_USER, null).isNullOrBlank() &&
        !securePrefs.getString(EXTRA_REFRESH, null).isNullOrBlank()

    private fun notification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 7315,
            Intent(this, CollectorLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("APIPAX · Localização corporativa ativa")
            .setContentText("Este aparelho está compartilhando a localização com a empresa.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Parar", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Localização corporativa APIPAX",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Informa quando o rastreamento corporativo está ativo."
                setShowBadge(false)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun startLocationUpdates() {
        if (started) return
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val backgroundAllowed = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        if ((!fine && !coarse) || !backgroundAllowed) {
            stopTracking()
            return
        }
        started = true
        try {
            if (locations.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 60_000L, 0f, this, Looper.getMainLooper())
            }
            if (locations.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locations.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 60_000L, 0f, this, Looper.getMainLooper())
            }
            val provider = if (fine && locations.isProviderEnabled(LocationManager.GPS_PROVIDER))
                LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
            val last = locations.getLastKnownLocation(provider)
            if (last != null && System.currentTimeMillis() - last.time < 120_000L) enqueue(last)
        } catch (_: SecurityException) {
            stopTracking()
        } catch (_: Exception) {
            // Falha temporária do provedor: o serviço permanece ativo e tenta novamente.
        }
    }

    override fun onLocationChanged(location: Location) {
        enqueue(location)
    }

    @Deprecated("Compatibilidade com versões Android anteriores")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    private fun enqueue(location: Location) {
        val point = JSONObject()
            .put("organization_id", securePrefs.getString(EXTRA_ORG, ""))
            .put("collector_user_id", securePrefs.getString(EXTRA_USER, ""))
            .put("latitude", location.latitude)
            .put("longitude", location.longitude)
            .put("accuracy_m", if (location.hasAccuracy()) location.accuracy.toDouble() else JSONObject.NULL)
            .put("recorded_at", Instant.ofEpochMilli(location.time).toString())
            .put("source", "background")
        synchronized(queuePrefs) {
            val old = try { JSONArray(queuePrefs.getString(QUEUE_KEY, "[]")) } catch (_: Exception) { JSONArray() }
            old.put(point)
            val trimmed = JSONArray()
            val start = maxOf(0, old.length() - 500)
            for (i in start until old.length()) trimmed.put(old.getJSONObject(i))
            queuePrefs.edit().putString(QUEUE_KEY, trimmed.toString()).apply()
        }
        flushQueue()
    }

    private fun flushQueue() {
        if (!uploading.compareAndSet(false, true)) return
        io.execute {
            try {
                while (true) {
                    val item = synchronized(queuePrefs) {
                        val arr = try { JSONArray(queuePrefs.getString(QUEUE_KEY, "[]")) } catch (_: Exception) { JSONArray() }
                        if (arr.length() == 0) null else arr.getJSONObject(0)
                    } ?: break
                    val success = try { upload(item) } catch (_: Exception) { false }
                    if (!success) break
                    synchronized(queuePrefs) {
                        val arr = try { JSONArray(queuePrefs.getString(QUEUE_KEY, "[]")) } catch (_: Exception) { JSONArray() }
                        val next = JSONArray()
                        for (i in 1 until arr.length()) next.put(arr.getJSONObject(i))
                        queuePrefs.edit().putString(QUEUE_KEY, next.toString()).apply()
                    }
                }
            } finally {
                uploading.set(false)
            }
        }
    }

    private fun upload(point: JSONObject): Boolean {
        val url = securePrefs.getString(EXTRA_URL, "") ?: return false
        val key = securePrefs.getString(EXTRA_KEY, "") ?: return false
        var access = securePrefs.getString(EXTRA_ACCESS, "") ?: return false
        val expiry = securePrefs.getLong(EXTRA_EXPIRY, 0L)
        if (expiry <= System.currentTimeMillis() / 1000L + 90L) {
            access = refreshSession(url, key) ?: return false
        }
        var status = requestInsert(url, key, access, point)
        if (status == 401) {
            access = refreshSession(url, key) ?: return false
            status = requestInsert(url, key, access, point)
        }
        return status in 200..299
    }

    private fun refreshSession(url: String, key: String): String? {
        val refresh = securePrefs.getString(EXTRA_REFRESH, null) ?: return null
        val conn = URL("$url/auth/v1/token?grant_type=refresh_token").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", key)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use {
                it.write(JSONObject().put("refresh_token", refresh).toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) return null
            val json = JSONObject(body)
            val token = json.optString("access_token").takeIf { it.isNotBlank() } ?: return null
            securePrefs.edit()
                .putString(EXTRA_ACCESS, token)
                .putString(EXTRA_REFRESH, json.optString("refresh_token", refresh))
                .putLong(EXTRA_EXPIRY, System.currentTimeMillis() / 1000L + json.optLong("expires_in", 3600L))
                .apply()
            token
        } finally {
            conn.disconnect()
        }
    }

    private fun requestInsert(url: String, key: String, token: String, point: JSONObject): Int {
        val conn = URL("$url/rest/v1/collector_locations").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", key)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Prefer", "return=minimal")
            conn.outputStream.use { it.write(JSONArray().put(point).toString().toByteArray(Charsets.UTF_8)) }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    private fun stopTracking() {
        handler.removeCallbacks(retryQueue)
        try { locations.removeUpdates(this) } catch (_: Exception) {}
        started = false
        securePrefs.edit().clear().apply()
        queuePrefs.edit().clear().apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(retryQueue)
        try { locations.removeUpdates(this) } catch (_: Exception) {}
        io.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
