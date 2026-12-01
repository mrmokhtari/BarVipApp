package ir.ebjame.barvip.location

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import ir.ebjame.barvip.BarVipApp
import ir.ebjame.barvip.data.TrackingState
import ir.ebjame.barvip.data.toAppError
import ir.ebjame.barvip.notify.Notifications
import ir.ebjame.barvip.repository
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * سرویس پیش‌زمینه (foreground) که موقعیت راننده را خودکار به سرور می‌فرستد و
 * تعداد بارهای اطراف را در اعلان دائمی نشان می‌دهد. جای «ارسال لوکیشن» و
 * «ادامه بده ✅» ربات را می‌گیرد؛ تا وقتی روشن است توقف ۸ ساعته لازم نیست.
 */
class LocationTrackingService : LifecycleService() {

    private lateinit var locationManager: LocationManager
    private val providers = mutableListOf<String>()
    private var bestLocation: Location? = null
    private var lastReported: Location? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var loopJob: Job? = null
    private var stopping = false

    private val listener = LocationListenerCompat { loc -> onNewLocation(loc) }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        if (!Permissions.hasLocation(this) || !repository.session.loggedIn.value) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!goForeground()) return START_NOT_STICKY

        if (loopJob == null) {
            TrackingState.update { it.copy(running = true, waitingForGps = true, error = null) }
            startLocationUpdates()
            loopJob = lifecycleScope.launch { reportLoop() }
        }
        return START_STICKY
    }

    private fun goForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(
            this, Notifications.ID_TRACKING,
            Notifications.tracking(this, TrackingState.state.value), type
        )
        true
    } catch (e: Exception) {
        // مثلاً ForegroundServiceStartNotAllowedException یا SecurityException در اندروید ۱۲+
        Log.w(TAG, "startForeground failed", e)
        TrackingState.update { it.copy(running = false, error = "اجازهٔ اجرای پس‌زمینه داده نشد.") }
        stopSelf()
        false
    }

    @SuppressLint("MissingPermission") // در onStartCommand بررسی شده
    private fun startLocationUpdates() {
        val request = LocationRequestCompat.Builder(INTERVAL_GPS_MS)
            .setMinUpdateIntervalMillis(INTERVAL_GPS_MS / 2)
            .setMinUpdateDistanceMeters(MIN_DISTANCE_M)
            .setQuality(LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY)
            .build()
        val executor = ContextCompat.getMainExecutor(this)

        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (!locationManager.allProviders.contains(p)) continue
            if (p == LocationManager.GPS_PROVIDER && !Permissions.hasFineLocation(this)) continue
            runCatching {
                LocationManagerCompat.requestLocationUpdates(locationManager, p, request, executor, listener)
                providers += p
                locationManager.getLastKnownLocation(p)?.let { onNewLocation(it) }
            }.onFailure { Log.w(TAG, "provider $p failed", it) }
        }
    }

    private fun onNewLocation(loc: Location) {
        val cur = bestLocation
        if (cur == null || isBetter(loc, cur)) bestLocation = loc
        val reported = lastReported
        if (reported == null || reported.distanceTo(loc) > REPORT_ON_MOVE_M) wake.trySend(Unit)
    }

    /** موقعیت تازه‌تر را ترجیح می‌دهد مگر خیلی بی‌دقت‌تر باشد. */
    private fun isBetter(new: Location, cur: Location): Boolean {
        val newer = new.time - cur.time
        if (newer > 2 * 60_000) return true
        if (newer < -2 * 60_000) return false
        val accDelta = new.accuracy - cur.accuracy
        return accDelta < 0 || (newer > 0 && accDelta < 200)
    }

    private suspend fun reportLoop() {
        var delayMs = REPORT_INTERVAL_MS
        while (lifecycleScope.isActive && !stopping) {
            withTimeoutOrNull(delayMs) { wake.receive() }
            val loc = bestLocation
            if (loc == null) {
                TrackingState.update { it.copy(waitingForGps = true) }
                refreshNotification()
                delayMs = REPORT_INTERVAL_MS
                continue
            }

            val session = repository.session
            if (!session.loggedIn.value) { stopSelfCleanly(); return }

            repository.reportLocation(loc.latitude, loc.longitude, loc.accuracy.takeIf { loc.hasAccuracy() })
                .onSuccess { r ->
                    lastReported = loc
                    session.saveLastLocation(loc.latitude, loc.longitude)
                    TrackingState.update {
                        it.copy(
                            running = true, waitingForGps = false, error = null,
                            nearbyCount = r.nearbyCount, newCount = r.newCount,
                            lastSyncAt = System.currentTimeMillis(),
                            lat = loc.latitude, lon = loc.longitude,
                            subscriptionActive = r.subscriptionActive,
                        )
                    }
                    refreshNotification()
                    val maxId = r.maxCargoId ?: 0L
                    if (r.newCount > 0 && maxId > session.lastNotifiedCargoId) {
                        session.lastNotifiedCargoId = maxId
                        Notifications.showNewCargo(this, r.newCount, r.nearbyCount)
                    }
                    if (!r.trackingActive) {
                        TrackingState.update { it.copy(error = "سرور دریافت بار را خاموش کرد.") }
                        session.trackingWanted = false
                        stopSelfCleanly(); return
                    }
                    delayMs = (r.nextReportAfter?.times(1000L) ?: REPORT_INTERVAL_MS)
                        .coerceIn(MIN_INTERVAL_MS, MAX_BACKOFF_MS)
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    TrackingState.update { it.copy(error = err.message) }
                    refreshNotification()
                    if (err.httpStatus == 401 && !session.loggedIn.value) { stopSelfCleanly(); return }
                    delayMs = (delayMs * 2).coerceIn(REPORT_INTERVAL_MS / 2, MAX_BACKOFF_MS)
                }
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshNotification() {
        if (stopping) return
        if (Notifications.canPost(this)) {
            NotificationManagerCompat.from(this)
                .notify(Notifications.ID_TRACKING, Notifications.tracking(this, TrackingState.state.value))
        }
    }

    private fun stopSelfCleanly() {
        stopping = true
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        LocationManagerCompat.removeUpdates(locationManager, listener)
        TrackingState.update { it.copy(running = false, waitingForGps = false) }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BarVipTracking"
        private const val INTERVAL_GPS_MS = 30_000L
        private const val MIN_DISTANCE_M = 50f
        private const val REPORT_ON_MOVE_M = 1_000f      // جابه‌جایی بیش از ۱ کیلومتر: گزارش فوری
        private const val REPORT_INTERVAL_MS = 60_000L   // در حالت عادی هر دقیقه
        private const val MIN_INTERVAL_MS = 20_000L
        private const val MAX_BACKOFF_MS = 5 * 60_000L

        /** روشن کردن دریافت بار (از داخل اپ، وقتی اپ در پیش‌زمینه است). */
        fun start(context: Context) {
            context.repository.session.trackingWanted = true
            ContextCompat.startForegroundService(
                context, Intent(context, LocationTrackingService::class.java)
            )
        }

        /** خاموش کردن دریافت بار؛ اگر notifyServer باشد به سرور هم خبر می‌دهد. */
        fun stop(context: Context, notifyServer: Boolean) {
            val app = context.applicationContext as BarVipApp
            app.repository.session.trackingWanted = false
            context.stopService(Intent(context, LocationTrackingService::class.java))
            Notifications.cancelNewCargo(context)
            TrackingState.update { it.copy(running = false, nearbyCount = null, newCount = 0) }
            if (notifyServer) app.appScope.launch { app.repository.stopTracking() }
        }
    }
}
