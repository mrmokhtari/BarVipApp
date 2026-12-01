package ir.ebjame.barvip.data

import android.os.Build
import ir.ebjame.barvip.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** نتیجهٔ فراخوانی API بدون بلعیدن CancellationException. */
suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

/** وضعیت زندهٔ دریافت بار که سرویس پس‌زمینه می‌نویسد و صفحه‌ها می‌خوانند. */
data class TrackingInfo(
    val running: Boolean = false,
    val nearbyCount: Int? = null,
    val newCount: Int = 0,
    val lastSyncAt: Long? = null,           // میلی‌ثانیه
    val lat: Double? = null,
    val lon: Double? = null,
    val waitingForGps: Boolean = false,
    val error: String? = null,
    val subscriptionActive: Boolean = true,
)

object TrackingState {
    private val _state = MutableStateFlow(TrackingInfo())
    val state: StateFlow<TrackingInfo> = _state.asStateFlow()
    fun update(f: (TrackingInfo) -> TrackingInfo) = _state.update(f)
    fun reset() { _state.value = TrackingInfo() }
}

class Repository(
    private val api: ApiService,
    val session: SessionStore,
) {
    private val _me = MutableStateFlow<Me?>(null)
    val me: StateFlow<Me?> = _me.asStateFlow()

    suspend fun requestOtp(phone: String) = apiCall { api.requestOtp(OtpRequest(phone)) }

    suspend fun verifyOtp(phone: String, code: String) = apiCall {
        val t = api.verifyOtp(VerifyRequest(phone, code, "${Build.MANUFACTURER} ${Build.MODEL}"))
        session.saveTokens(t)
        t.user?.let { _me.value = it }
        t
    }

    suspend fun refreshMe() = apiCall { api.me().also { _me.value = it } }

    suspend fun vehicles() = apiCall { api.vehicles() }

    suspend fun setVehicle(topic: Int) = apiCall {
        api.updateVehicle(VehicleUpdate(topic)).also { _me.value = it }
    }

    suspend fun reportLocation(lat: Double, lon: Double, accuracy: Float?) = apiCall {
        val since = session.lastSeenCargoId.takeIf { it > 0 }
        api.reportLocation(
            LocationReport(lat, lon, accuracy, System.currentTimeMillis() / 1000, since)
        )
    }

    suspend fun cargos(lat: Double, lon: Double) = apiCall {
        api.cargos(lat, lon, BuildConfig.SEARCH_RADIUS_KM).also { r ->
            // کاربر فهرست را دید؛ از این به بعد فقط بارهای تازه‌تر «جدید» شمرده می‌شوند
            r.maxCargoId?.let { if (it > session.lastSeenCargoId) session.lastSeenCargoId = it }
        }
    }

    suspend fun stopTracking() = apiCall { api.stopTracking() }

    suspend fun plans() = apiCall { api.plans() }

    suspend fun createPayment(planId: String) = apiCall { api.createPayment(PaymentRequest(planId)) }

    suspend fun referrals() = apiCall { api.referrals() }

    suspend fun logout() {
        session.refreshToken?.let { apiCall { api.logout(RefreshRequest(it)) } }
        session.clear()
        _me.value = null
        TrackingState.reset()
    }
}
