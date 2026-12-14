package br.com.cardosossystem.apipaxcollector

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class LocationTrackingService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var callback: LocationCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        startVisibleNotification()
        val session = loadSession()
        if (session == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (callback == null) beginLocationUpdates()
        if (intent?.action == ACTION_CAPTURE_PAYMENT) capturePaymentLocation()
        return START_STICKY
    }

    private fun startVisibleNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Rastreamento corporativo", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Informa quando a localização do aparelho corporativo está sendo compartilhada." }
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 10, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 11, Intent(this, LocationTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("APIPAX — rastreamento ativo")
            .setContentText("A localização deste aparelho corporativo está sendo compartilhada com a empresa.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Rastreamento de jornada ativo. A empresa autorizada pode consultar a última posição e o histórico operacional."))
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(android.R.drawable.ic_media_pause, "Encerrar", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginLocationUpdates() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 60_000L)
            .setMinUpdateIntervalMillis(30_000L)
            .setMinUpdateDistanceMeters(35f)
            .setMaxUpdateDelayMillis(120_000L)
            .build()
        callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { enqueueAndSync(it) }
            }
        }
        try {
            fused.requestLocationUpdates(request, callback!!, mainLooper)
        } catch (e: SecurityException) {
            Log.e(TAG, "Permissão de localização indisponível", e)
            stopSelf()
        }
    }

    private fun enqueueAndSync(location: Location) = queueLocation(location, "background")

    private fun capturePaymentLocation() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        try {
            val token = com.google.android.gms.tasks.CancellationTokenSource()
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, token.token)
                .addOnSuccessListener { location -> if (location != null) queueLocation(location, "payment") }
                .addOnFailureListener { error -> Log.w(TAG, "Não foi possível capturar a posição no momento da baixa", error) }
        } catch (e: SecurityException) {
            Log.w(TAG, "Permissão de localização indisponível para a baixa", e)
        }
    }

    private fun queueLocation(location: Location, source: String) {
        executor.execute {
            try {
                val owner = loadSession() ?: return@execute
                val deviceId = SecureStore.deviceId(this)
                val battery = (getSystemService(BATTERY_SERVICE) as BatteryManager)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
                val item = JSONObject()
                    .put("event_id", java.util.UUID.randomUUID().toString())
                    .put("owner_user_id", owner.userId)
                    .put("owner_organization_id", owner.organizationId)
                    .put("source", source)
                    .put("lat", location.latitude)
                    .put("lng", location.longitude)
                    .put("accuracy", if (location.hasAccuracy()) location.accuracy.toDouble() else JSONObject.NULL)
                    .put("time", location.time)
                    .put("mocked", if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider)
                    .put("battery", battery)
                val queue = readQueue()
                if (queue.length() >= 500) queue.remove(0)
                queue.put(item)
                SecureStore.put(this, QUEUE_KEY, queue.toString())
                flushQueue()
            } catch (e: Exception) {
                Log.e(TAG, "Falha ao guardar/sincronizar localização", e)
            }
        }
    }

    private fun flushQueue() {
        val sessionRaw = SecureStore.get(this, SESSION_KEY) ?: return
        var session = sessionFromJson(sessionRaw) ?: return
        try {
            session = SupabaseApi.refreshIfNeeded(session)
            SecureStore.put(this, SESSION_KEY, sessionToJson(session))
            val pending = readQueue()
            val remaining = JSONArray()
            for (i in 0 until pending.length()) {
                val item = pending.getJSONObject(i)
                if (item.optString("owner_user_id") != session.userId ||
                    item.optString("owner_organization_id") != session.organizationId) {
                    Log.w(TAG, "Registro pendente de outra conta descartado para evitar mistura entre cobradores.")
                    continue
                }
                try {
                    val location = Location("apipax").apply {
                        latitude = item.getDouble("lat")
                        longitude = item.getDouble("lng")
                        time = item.getLong("time")
                        if (!item.isNull("accuracy")) accuracy = item.getDouble("accuracy").toFloat()
                    }
                    SupabaseApi.insertLocation(
                        session, location, SecureStore.deviceId(this), item.optInt("battery", 0),
                        item.getString("event_id"), item.optBoolean("mocked", false),
                        item.optString("source", "background")
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Localização ficará na fila para nova tentativa", e)
                    remaining.put(item)
                }
            }
            SecureStore.put(this, QUEUE_KEY, remaining.toString())
        } catch (e: Exception) {
            Log.w(TAG, "Sincronização temporariamente indisponível; fila mantida", e)
        }
    }

    private fun readQueue(): JSONArray = try {
        JSONArray(SecureStore.get(this, QUEUE_KEY) ?: "[]")
    } catch (_: Exception) { JSONArray() }

    private fun loadSession(): CollectorSession? =
        SecureStore.get(this, SESSION_KEY)?.let(::sessionFromJson)

    private fun sessionFromJson(raw: String): CollectorSession? = try {
        val j = JSONObject(raw)
        CollectorSession(j.getString("access"), j.getString("refresh"), j.getLong("expires"), j.getString("user"), j.getString("org"))
    } catch (_: Exception) { null }

    private fun sessionToJson(s: CollectorSession) = JSONObject()
        .put("access", s.accessToken).put("refresh", s.refreshToken).put("expires", s.expiresAt)
        .put("user", s.userId).put("org", s.organizationId).toString()

    private fun stopTracking() {
        callback?.let { fused.removeLocationUpdates(it) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        callback?.let { fused.removeLocationUpdates(it) }
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        const val SESSION_KEY = "session"
        const val QUEUE_KEY = "location_queue"
        const val ACTION_STOP = "br.com.cardosossystem.apipaxcollector.STOP_TRACKING"
        const val ACTION_CAPTURE_PAYMENT = "br.com.cardosossystem.apipaxcollector.CAPTURE_PAYMENT_LOCATION"
        private const val CHANNEL_ID = "apipax_location_tracking"
        private const val NOTIFICATION_ID = 8301
        private const val TAG = "APIPAX-GPS"

        fun start(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun capturePaymentLocation(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).setAction(ACTION_CAPTURE_PAYMENT)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }
    }
}
