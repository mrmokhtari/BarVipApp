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
import ir.ebjame.barvip.support.supportReplyDecision
import ir.ebjame.barvip.ui.AppVisibility
import ir.ebjame.barvip.repository
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
    private var reportedOnce = false
    @Volatile private var pendingStart = false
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

        val forcedUpdate = (application as BarVipApp).updates.isForced()
        if (!Permissions.hasLocation(this) || !repository.session.loggedIn.value || forcedUpdate) {
            stopSelf()
            return START_NOT_STICKY
        }
        // فقط دکمهٔ «شروع» start=true می‌فرستد؛ ادامهٔ خودکار (بازگشت به اپ، ری‌استارت گوشی) false
        if (intent?.getBooleanExtra(EXTRA_USER_START, false) == true) pendingStart = true
        if (!goForeground()) return START_NOT_STICKY

        if (loopJob == null) {
            TrackingState.update { it.copy(running = true, waitingForGps = true, error = null, stoppedReason = null) }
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
        // فقط اولین گزارش فوری است؛ جابه‌جایی دلیل گزارش زودتر از next_report_after نیست
        if (!reportedOnce) wake.trySend(Unit)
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
        var waitMs = 0L
        var intervalMs = DEFAULT_INTERVAL_S * 1000L     // تا اولین پاسخ سرور
        var failures = 0
        while (lifecycleScope.isActive && !stopping) {
            if (waitMs > 0) delay(waitMs)
            val loc = bestLocation
            if (loc == null) {
                TrackingState.update { it.copy(waitingForGps = true) }
                refreshNotification()
                withTimeoutOrNull(60_000) { wake.receive() }     // منتظر اولین fix
                waitMs = 0
                continue
            }

            val session = repository.session
            if (!session.loggedIn.value) { stopSelfCleanly(); return }

            val start = pendingStart
            repository.reportLocation(loc.latitude, loc.longitude, loc.accuracy.takeIf { loc.hasAccuracy() }, start)
                .onSuccess { r ->
                    pendingStart = false
                    reportedOnce = true
                    failures = 0
                    session.saveLastLocation(loc.latitude, loc.longitude)

                    if (!r.trackingActive) {
                        // معمولاً یعنی راننده در ربات «بار گرفتم» زده؛ فقط دکمهٔ «شروع» دوباره روشن می‌کند
                        stopByServer(
                            "دریافت بار متوقف شده است؛ معمولاً یعنی در ربات «بار گرفتم» زده‌اید. برای ادامه «شروع» را بزنید."
                        )
                        return
                    }

                    TrackingState.update {
                        it.copy(
                            running = true, waitingForGps = false, error = null, stoppedReason = null,
                            nearbyCount = r.nearbyCount, newCount = r.newCount, maxCargoId = r.maxCargoId,
                            destCount = if (r.hasDestinations) r.destCount ?: 0 else null,
                            lastSyncAt = System.currentTimeMillis(),
                            lat = loc.latitude, lon = loc.longitude,
                            subscriptionActive = r.subscriptionActive,
                        )
                    }
                    refreshNotification()
                    session.hasDestinations = r.hasDestinations
                    if (r.hasDestinations) {
                        // مقصد دلخواه: اعلان فقط برای بارهایی که به مقصد راننده می‌روند
                        val destMax = r.destMaxCargoId ?: 0L
                        val destNew = r.destNewCount ?: 0
                        if (destNew > 0 && destMax > session.lastNotifiedCargoId) {
                            session.lastNotifiedCargoId = destMax
                            Notifications.showNewCargo(this, destNew, r.destCount ?: destNew, toDestination = true)
                        }
                    } else {
                        val maxId = r.maxCargoId ?: 0L
                        if (r.newCount > 0 && maxId > session.lastNotifiedCargoId) {
                            session.lastNotifiedCargoId = maxId
                            Notifications.showNewCargo(this, r.newCount, r.nearbyCount)
                        }
                    }
                    // پاسخ پشتیبانی: بار اول فقط ذخیره، بعد از آن اگر بزرگ‌تر بود اعلان در کانال «پشتیبانی»
                    val support = supportReplyDecision(session.supportLastReplyId, r.supportLastReplyId)
                    if (support.newStored != session.supportLastReplyId) session.supportLastReplyId = support.newStored
                    if (support.notify) Notifications.showSupportReply(this)
                    // اطلاعیهٔ تازه: همان قاعده (بار اول فقط ذخیره)
                    r.newsLastId?.let(session::noteNewsLatest)
                    val news = supportReplyDecision(session.newsNotifiedId, r.newsLastId)
                    if (news.newStored != session.newsNotifiedId) session.newsNotifiedId = news.newStored
                    if (news.notify) Notifications.showNews(this)
                    intervalMs = serverIntervalMs(r.nextReportAfter)
                    waitMs = intervalMs
                }
                .onFailure { e ->
                    val err = e.toAppError()
                    when {
                        err.code == "no_vehicle" -> {
                            // سرویس متوقف شود، اعلانی که صفحهٔ انتخاب وسیله را باز می‌کند، و دیگر تلاش نشود
                            Notifications.showNeedVehicle(this)
                            stopByServer(err.message)
                            return
                        }
                        err.sessionReplaced || (err.httpStatus == 401 && !session.loggedIn.value) -> {
                            // حساب روی گوشی دیگری وارد شده (یا نشست تمام شده): بدون تلاش دوباره بسته شود.
                            // اگر UI باز نیست، راننده با یک اعلان معمولی باخبر می‌شود.
                            if (err.sessionReplaced && !AppVisibility.foreground) {
                                Notifications.showSessionReplaced(this, err.message)
                            }
                            repository.session.trackingWanted = false
                            TrackingState.reset()
                            stopSelfCleanly(); return
                        }
                        err.code == "rate_limited" -> waitMs = intervalMs          // ۴۲۹: همان next_report_after
                        err.serviceUnavailable || (err.httpStatus ?: 0) >= 500 -> {
                            failures++
                            waitMs = (intervalMs shl failures.coerceAtMost(4)).coerceAtMost(MAX_BACKOFF_MS)
                        }
                        else -> waitMs = intervalMs                                // مثلاً invalid_location
                    }
                    TrackingState.update { it.copy(error = err.message) }
                    refreshNotification()
                }
        }
    }

    /** next_report_after (ثانیه)؛ نیامد → ۶۰، کمتر از ۱۵ نشود. */
    private fun serverIntervalMs(sec: Int?): Long =
        ((sec ?: DEFAULT_INTERVAL_S).coerceAtLeast(MIN_INTERVAL_S)) * 1000L

    /** توقف به‌خاطر پاسخ سرور: «شروع» دوباره لازم است. */
    private fun stopByServer(reason: String) {
        repository.session.trackingWanted = false
        TrackingState.update {
            it.copy(running = false, waitingForGps = false, nearbyCount = null, newCount = 0,
                error = null, stoppedReason = reason)
        }
        stopSelfCleanly()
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
        private const val EXTRA_USER_START = "user_start"
        private const val INTERVAL_GPS_MS = 30_000L
        private const val MIN_DISTANCE_M = 50f
        private const val DEFAULT_INTERVAL_S = 60       // اگر next_report_after نیامد
        private const val MIN_INTERVAL_S = 15           // کمتر از این 429 می‌گیرد
        private const val MAX_BACKOFF_MS = 5 * 60_000L

        /** دکمهٔ «شروع»: اولین گزارش فوری و با start=true است (حتی بعد از توقف در ربات). */
        fun start(context: Context) {
            context.repository.session.trackingWanted = true
            TrackingState.update { it.copy(stoppedReason = null, error = null) }
            ContextCompat.startForegroundService(
                context,
                Intent(context, LocationTrackingService::class.java).putExtra(EXTRA_USER_START, true),
            )
        }

        /** ادامهٔ ردیابیِ روشن (باز شدن دوبارهٔ اپ، ری‌استارت گوشی): گزارش‌ها با start=false. */
        fun resume(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LocationTrackingService::class.java))
        }

        /** دکمهٔ «بار گرفتم / توقف»: فقط POST cargos/stop و بستن ردیابی. */
        fun stop(context: Context, notifyServer: Boolean) {
            val app = context.applicationContext as BarVipApp
            app.repository.session.trackingWanted = false
            context.stopService(Intent(context, LocationTrackingService::class.java))
            Notifications.cancelNewCargo(context)
            TrackingState.update {
                it.copy(running = false, nearbyCount = null, newCount = 0, stoppedReason = null, error = null)
            }
            if (notifyServer) app.appScope.launch { app.repository.stopTracking() }
        }
    }
}
