package ir.ebjame.barvip.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * مخزن توکن واقعی + تنظیمات کوچک اپ.
 * access token فقط در حافظه است؛ refresh token با کلید Keystore رمز و ذخیره می‌شود.
 * دسترسی به توکن‌ها همگام (synchronous) است چون Interceptor و Authenticator در OkHttp
 * همگام اجرا می‌شوند.
 */
class SessionStore(context: Context) : TokenStore {

    private val prefs = context.getSharedPreferences("barvip_session", Context.MODE_PRIVATE)
    private val lock = Any()

    @Volatile private var access: String? = null
    @Volatile private var refresh: String? = loadRefresh()

    private val _loggedIn = MutableStateFlow(refresh != null)
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    /** پیام خروج اجباری (مثلاً «حساب روی گوشی دیگری وارد شد») تا UI نشانش دهد. */
    private val _logoutReason = MutableStateFlow(prefs.getString(K_LOGOUT_REASON, null))
    val logoutReason: StateFlow<String?> = _logoutReason.asStateFlow()

    /** UI پیام را نشان داد. */
    fun consumeLogoutReason() {
        prefs.edit { remove(K_LOGOUT_REASON) }
        _logoutReason.value = null
    }

    override val accessToken: String? get() = access
    override val refreshToken: String? get() = refresh

    override fun saveTokens(access: String, refresh: String) = synchronized(lock) {
        // اول روی دیسک (commit همگام)، بعد در حافظه؛ تا اگر اپ وسط کار بسته شد توکن قدیمی نماند
        prefs.edit(commit = true) { putString(K_REFRESH_ENC, SecureBox.encrypt(refresh)) }
        this.refresh = refresh
        this.access = access
        _loggedIn.value = true
    }

    override fun clear(reason: String?) = synchronized(lock) {
        prefs.edit(commit = true) {
            clear()
            // پیام تا دیده شدن روی دیسک می‌ماند (اگر اپ آن لحظه بسته بود، دفعهٔ بعد نشان داده شود)
            if (reason != null) putString(K_LOGOUT_REASON, reason)
        }
        access = null
        refresh = null
        if (reason != null) _logoutReason.value = reason
        _loggedIn.value = false
    }

    private fun loadRefresh(): String? {
        // نسخه‌های قبلی توکن‌ها را بدون رمز ذخیره می‌کردند: یک بار منتقل و پاک می‌شود
        prefs.getString(K_LEGACY_REFRESH, null)?.let { legacy ->
            prefs.edit(commit = true) {
                putString(K_REFRESH_ENC, SecureBox.encrypt(legacy))
                remove(K_LEGACY_REFRESH)
                remove(K_LEGACY_ACCESS)
            }
            return legacy
        }
        val enc = prefs.getString(K_REFRESH_ENC, null) ?: return null
        return SecureBox.decrypt(enc) ?: run {
            prefs.edit(commit = true) { remove(K_REFRESH_ENC) }
            null
        }
    }

    /** آیا ردیابی روشن بوده؟ (برای ادامهٔ خودکار بعد از ری‌استارت گوشی یا باز شدن دوبارهٔ اپ) */
    var trackingWanted: Boolean
        get() = prefs.getBoolean(K_TRACKING, false)
        set(v) = prefs.edit { putBoolean(K_TRACKING, v) }

    /** آخرین max_cargo_id که از پاسخ POST location دیده شده؛ همان since_id گزارش بعدی. */
    var lastMaxCargoId: Long
        get() = prefs.getLong(K_MAX_ID, 0L)
        set(v) = prefs.edit { putLong(K_MAX_ID, v) }

    /** بزرگ‌ترین max_cargo_id که برایش اعلان «بار جدید» داده شده تا اعلان تکراری نرود. */
    /** مقصد دلخواه دارد (تب پیش‌فرض فهرست بار «به مقصد من» است) */
    var hasDestinations: Boolean
        get() = prefs.getBoolean(K_HAS_DEST, false)
        set(v) = prefs.edit { putBoolean(K_HAS_DEST, v) }

    var lastNotifiedCargoId: Long
        get() = prefs.getLong(K_NOTIFIED, 0L)
        set(v) = prefs.edit { putLong(K_NOTIFIED, v) }

    /** subscription_expires_at قبل از رفتن به درگاه؛ برای بررسی واقعی پرداخت بعد از برگشت. */
    var pendingPaymentBaseline: Long
        get() = prefs.getLong(K_PAY_BASE, -1L)
        set(v) = prefs.edit { putLong(K_PAY_BASE, v) }

    var pendingPaymentAt: Long
        get() = prefs.getLong(K_PAY_AT, 0L)
        set(v) = prefs.edit { putLong(K_PAY_AT, v) }

    /** مبنای اعلان «پاسخ پشتیبانی رسید»؛ null یعنی هنوز چیزی ذخیره نشده (بار اول اعلان نمی‌دهیم). */
    var supportLastReplyId: Long?
        get() = prefs.getLong(K_SUPPORT_REPLY, -1L).takeIf { it >= 0 }
        set(v) = prefs.edit { if (v == null) remove(K_SUPPORT_REPLY) else putLong(K_SUPPORT_REPLY, v) }

    /** مبنای اعلان «اطلاعیهٔ تازه»؛ null یعنی هنوز چیزی ذخیره نشده (بار اول اعلان نمی‌دهیم). */
    var newsNotifiedId: Long?
        get() = prefs.getLong(K_NEWS_NOTIFIED, -1L).takeIf { it >= 0 }
        set(v) = prefs.edit { if (v == null) remove(K_NEWS_NOTIFIED) else putLong(K_NEWS_NOTIFIED, v) }

    /** بزرگ‌ترین id اطلاعیه که از سرور دیده‌ایم، و آخرین اطلاعیه‌ای که راننده باز کرده (نقطهٔ «جدید» صفحهٔ اصلی). */
    private val _newsLatest = MutableStateFlow(prefs.getLong(K_NEWS_LATEST, 0L))
    val newsLatest: StateFlow<Long> = _newsLatest.asStateFlow()
    private val _newsSeenId = MutableStateFlow(prefs.getLong(K_NEWS_SEEN, 0L))
    val newsSeenId: StateFlow<Long> = _newsSeenId.asStateFlow()

    fun noteNewsLatest(id: Long) {
        if (id > _newsLatest.value) { prefs.edit { putLong(K_NEWS_LATEST, id) }; _newsLatest.value = id }
    }

    fun markNewsSeen(id: Long) {
        noteNewsLatest(id)
        if (id > _newsSeenId.value) { prefs.edit { putLong(K_NEWS_SEEN, id) }; _newsSeenId.value = id }
        if (id > (newsNotifiedId ?: -1L)) newsNotifiedId = id
    }

    /** آخرین id پیامی که راننده در هر گفتگو دیده (برای نقطهٔ «جدید»). */
    fun supportSeen(ticketId: Long): Long = prefs.getLong("$K_SUPPORT_SEEN$ticketId", 0L)
    fun markSupportSeen(ticketId: Long, messageId: Long) {
        if (messageId > supportSeen(ticketId)) prefs.edit { putLong("$K_SUPPORT_SEEN$ticketId", messageId) }
    }

    fun saveLastLocation(lat: Double, lon: Double) = prefs.edit {
        putString(K_LAT, lat.toString())
        putString(K_LON, lon.toString())
    }

    fun lastLocation(): Pair<Double, Double>? {
        val lat = prefs.getString(K_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString(K_LON, null)?.toDoubleOrNull() ?: return null
        return lat to lon
    }

    private companion object {
        const val K_LEGACY_ACCESS = "access"
        const val K_LEGACY_REFRESH = "refresh"
        const val K_REFRESH_ENC = "refresh_enc"
        const val K_TRACKING = "tracking_wanted"
        const val K_MAX_ID = "last_max_cargo_id"
        const val K_NOTIFIED = "last_notified_cargo"
        const val K_HAS_DEST = "has_destinations"
        const val K_PAY_BASE = "pending_payment_baseline"
        const val K_PAY_AT = "pending_payment_at"
        const val K_LOGOUT_REASON = "logout_reason"
        const val K_SUPPORT_REPLY = "support_last_reply_id"
        const val K_SUPPORT_SEEN = "support_seen_"
        const val K_NEWS_NOTIFIED = "news_notified_id"
        const val K_NEWS_LATEST = "news_latest_id"
        const val K_NEWS_SEEN = "news_seen_id"
        const val K_LAT = "last_lat"
        const val K_LON = "last_lon"
    }
}
