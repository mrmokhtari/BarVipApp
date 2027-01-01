package ir.ebjame.barvip.data

import android.os.Build
import ir.ebjame.barvip.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** وقتی سرور یا خطای no_vehicle ردیابی را بسته، دلیلش برای نمایش «متوقف». */
    val stoppedReason: String? = null,
    val maxCargoId: Long? = null,
    /** مقصد دلخواه: تعداد بارهای اطراف که به مقصد راننده می‌روند؛ null = مقصدی انتخاب نشده */
    val destCount: Int? = null,
)

object TrackingState {
    private val _state = MutableStateFlow(TrackingInfo())
    val state: StateFlow<TrackingInfo> = _state.asStateFlow()
    fun update(f: (TrackingInfo) -> TrackingInfo) = _state.update(f)
    fun reset() { _state.value = TrackingInfo() }
}

/** نتیجهٔ بررسی واقعی پرداخت با GET me (deep link مدرک پرداخت نیست). */
sealed interface PaymentCheck {
    data class Extended(val newExpiresAt: Long) : PaymentCheck
    data object Pending : PaymentCheck          // تا ۳۰ ثانیه تغییری دیده نشد
    data object NothingPending : PaymentCheck
}

class Repository(
    private val api: ApiService,
    val session: SessionStore,
    /** Settings.Secure.ANDROID_ID (DeviceId.get)؛ null یعنی گوشی قابل شناسایی نیست. */
    private val deviceId: () -> String?,
) {
    private val _me = MutableStateFlow<Me?>(null)
    val me: StateFlow<Me?> = _me.asStateFlow()

    /** خوشامد یک‌باره بعد از ثبت‌نام با پیامک: روزهای هدیه (۰ = بدون هدیه)؛ null = نشان داده نشود. */
    private val _welcome = MutableStateFlow<Int?>(null)
    val welcome: StateFlow<Int?> = _welcome.asStateFlow()
    fun dismissWelcome() { _welcome.value = null }
    private val paymentMutex = Mutex()

    /** با هر تغییر مقصد دلخواه یکی زیاد می‌شود تا فهرست بار دوباره گرفته شود. */
    private val _destVersion = MutableStateFlow(0)
    val destVersion: StateFlow<Int> = _destVersion.asStateFlow()

    suspend fun requestOtp(phone: String) = apiCall { api.requestOtp(OtpRequest(phone)) }

    suspend fun verifyOtp(phone: String, code: String) = apiCall {
        val id = deviceId() ?: throw IllegalStateException(
            "این گوشی قابل شناسایی نیست؛ برای ورود با پشتیبانی تماس بگیرید."
        )
        val t = api.verifyOtp(VerifyRequest(phone, code, "${Build.MANUFACTURER} ${Build.MODEL}", id))
        session.saveTokens(t.accessToken, t.refreshToken)   // قبل از هر کار دیگری
        t.user?.let { _me.value = it }
        if (t.isNew) _welcome.value = t.giftDays
        t
    }

    suspend fun refreshMe() = apiCall { api.me().also { _me.value = it } }

    suspend fun vehicles() = apiCall { api.vehicles() }

    suspend fun setVehicle(topic: Int) = apiCall {
        api.updateVehicle(VehicleUpdate(topic)).also { _me.value = it }
    }

    /**
     * گزارش لوکیشن. since_id = آخرین max_cargo_id دیده‌شده؛ start فقط برای دکمهٔ «شروع».
     * max_cargo_id پاسخ همین‌جا ذخیره می‌شود تا گزارش بعدی since_id درست داشته باشد.
     */
    suspend fun reportLocation(lat: Double, lon: Double, accuracy: Float?, start: Boolean) = apiCall {
        val since = session.lastMaxCargoId.takeIf { it > 0 }
        api.reportLocation(
            LocationReport(lat, lon, accuracy, System.currentTimeMillis() / 1000, since, start)
        ).also { r -> r.maxCargoId?.let { session.lastMaxCargoId = it } }
    }

    /**
     * فهرست بار فقط اطراف موقعیت خود حساب: مختصات فرستاده نمی‌شود و سرور آخرین موقعیت
     * گزارش‌شدهٔ حساب (اپ یا ربات) را استفاده می‌کند؛ پس location_mismatch پیش نمی‌آید.
     */
    suspend fun cargos(onlyDest: Boolean = false) = apiCall {
        api.cargos(null, null, BuildConfig.SEARCH_RADIUS_KM, if (onlyDest) true else null)
            .also { session.hasDestinations = it.hasDestinations }
    }

    // ---- مقصد دلخواه ----
    suspend fun destinations() = apiCall { api.destinations().also { session.hasDestinations = it.items.isNotEmpty() } }

    suspend fun setDestinations(items: List<Destination>) = apiCall {
        api.setDestinations(DestinationsUpdate(items)).also {
            session.hasDestinations = it.items.isNotEmpty()
            _destVersion.update { v -> v + 1 }
        }
    }

    suspend fun places(q: String) = apiCall { api.places(q.ifBlank { null }) }

    /** هر زدن دکمهٔ تماس یک درخواست تازه است؛ شماره جایی ذخیره نمی‌شود. */
    suspend fun callNumber(cargoId: Long, index: Int) = apiCall { api.call(cargoId, CallRequest(index)) }

    /** سابقهٔ اعلام‌کننده؛ فقط هنگام باز کردن یک بار نامشخص. */
    suspend fun announcer(cargoId: Long) = apiCall { api.announcer(cargoId) }

    suspend fun stopTracking() = apiCall { api.stopTracking() }

    suspend fun plans() = apiCall { api.plans(BuildConfig.STORE.takeIf { it != "site" }) }

    /** سرور پرداخت فروشگاه برای StoreCheckout؛ بعد از شارژ، me تازه می‌شود. */
    val storeBackend = object : ir.ebjame.barvip.billing.StoreBackend {
        override suspend fun start(body: StoreStartRequest) = apiCall { api.bazaarStart(body) }
        override suspend fun verify(body: StoreVerifyRequest) = apiCall {
            api.bazaarVerify(body).also { refreshMe() }
        }
    }

    /** هر تلاش پرداخت یک POST payments تازه است؛ پایهٔ مقایسه قبل از رفتن به درگاه ذخیره می‌شود. */
    suspend fun createPayment(planId: String) = apiCall {
        val baseline = (_me.value ?: api.me().also { _me.value = it }).subscriptionExpiresAt
        api.createPayment(PaymentRequest(planId)).also {
            session.pendingPaymentBaseline = baseline
            session.pendingPaymentAt = System.currentTimeMillis()
        }
    }

    /**
     * بعد از برگشت از درگاه (یا وقتی اپ دوباره جلو آمد): GET me و مقایسهٔ subscription_expires_at
     * با قبل از پرداخت. اگر عوض نشده بود هر ۴ ثانیه تا ۳۰ ثانیه دوباره می‌پرسد.
     */
    suspend fun checkPendingPayment(): PaymentCheck = paymentMutex.withLock {
        val baseline = session.pendingPaymentBaseline
        val at = session.pendingPaymentAt
        if (baseline < 0 || System.currentTimeMillis() - at > PAYMENT_PENDING_MAX_AGE_MS) {
            clearPendingPayment(); return PaymentCheck.NothingPending
        }
        val deadline = System.currentTimeMillis() + 30_000
        while (true) {
            val me = apiCall { api.me() }.getOrNull()
            if (me != null) {
                _me.value = me
                if (me.subscriptionExpiresAt > baseline) {
                    clearPendingPayment()
                    return PaymentCheck.Extended(me.subscriptionExpiresAt)
                }
            }
            if (System.currentTimeMillis() + 4_000 > deadline) break
            delay(4_000)
        }
        return PaymentCheck.Pending
    }

    fun hasPendingPayment() = session.pendingPaymentBaseline >= 0 &&
        System.currentTimeMillis() - session.pendingPaymentAt <= PAYMENT_PENDING_MAX_AGE_MS

    fun clearPendingPayment() {
        session.pendingPaymentBaseline = -1
        session.pendingPaymentAt = 0
    }

    suspend fun referrals() = apiCall { api.referrals() }

    // ---- پشتیبانی ----
    suspend fun askQuestion(text: String) = apiCall { api.createTicket(NewTicketRequest("question", text)) }

    /** گزارش کلاهبرداری: فقط cargo_id و index؛ خود شماره هرگز فرستاده نمی‌شود. */
    suspend fun reportFraud(cargoId: Long, phoneIndex: Int, text: String) = apiCall {
        api.createTicket(NewTicketRequest("fraud", text, cargoId, phoneIndex))
    }

    suspend fun ticket(id: Long, sinceId: Long?) = apiCall { api.ticket(id, sinceId) }
    suspend fun sendSupportMessage(id: Long, text: String) = apiCall { api.sendSupportMessage(id, SupportTextRequest(text)) }

    /** با باز شدن فهرست، مبنای اعلان «پاسخ پشتیبانی» برابر last_reply_id فهرست می‌شود. */
    suspend fun tickets() = apiCall {
        api.tickets().also { list -> list.lastReplyId?.let { session.supportLastReplyId = it } }
    }

    // ---- اخبار و اطلاعیه‌ها ----
    suspend fun news(beforeId: Long?) = apiCall {
        api.news(beforeId, 20).also { list ->
            (list.lastId ?: list.items.maxOfOrNull { it.id })?.let(session::noteNewsLatest)
        }
    }

    /** برای نقطهٔ «جدید» صفحهٔ اصلی؛ خطا بی‌صدا. */
    suspend fun checkNews() { news(null) }

    fun markNewsSeen(id: Long) = session.markNewsSeen(id)

    suspend fun newsImage(id: Long): Result<ByteArray> = apiCall { api.newsImage(id).use { it.bytes() } }

    suspend fun newsSignup(id: Long) = apiCall { api.newsSignup(id) }

    suspend fun logout() {
        session.refreshToken?.let { apiCall { api.logout(RefreshRequest(it)) } }
        session.clear()
        clearPendingPayment()
        session.lastMaxCargoId = 0
        session.lastNotifiedCargoId = 0
        session.trackingWanted = false
        _me.value = null
        TrackingState.reset()
    }

    private companion object {
        const val PAYMENT_PENDING_MAX_AGE_MS = 30 * 60_000L   // بعد از ۳۰ دقیقه دیگر بررسی نمی‌شود
    }
}
