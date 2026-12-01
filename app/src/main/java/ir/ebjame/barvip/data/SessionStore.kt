package ir.ebjame.barvip.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * نگه‌داری توکن‌ها و تنظیمات کوچک. SharedPreferences انتخاب شده چون Authenticator در
 * OkHttp همگام (synchronous) اجرا می‌شود و باید بی‌درنگ به توکن دسترسی داشته باشد.
 */
class SessionStore(context: Context) {

    private val prefs = context.getSharedPreferences("barvip_session", Context.MODE_PRIVATE)

    private val _loggedIn = MutableStateFlow(refreshToken != null)
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    val accessToken: String? get() = prefs.getString(K_ACCESS, null)
    val refreshToken: String? get() = prefs.getString(K_REFRESH, null)

    fun saveTokens(t: TokenResponse) {
        prefs.edit(commit = true) {
            putString(K_ACCESS, t.accessToken)
            putString(K_REFRESH, t.refreshToken)
        }
        _loggedIn.value = true
    }

    fun clear() {
        prefs.edit(commit = true) { clear() }
        _loggedIn.value = false
    }

    /** آیا کاربر دریافت بار را روشن گذاشته است؟ (برای شروع دوباره بعد از ری‌استارت گوشی) */
    var trackingWanted: Boolean
        get() = prefs.getBoolean(K_TRACKING, false)
        set(v) = prefs.edit { putBoolean(K_TRACKING, v) }

    /** بزرگ‌ترین شناسهٔ باری که کاربر دیده؛ برای شمردن «بار جدید». */
    var lastSeenCargoId: Long
        get() = prefs.getLong(K_SEEN, 0L)
        set(v) = prefs.edit { putLong(K_SEEN, v) }

    /** بزرگ‌ترین شناسه‌ای که برایش اعلان «بار جدید» داده شده تا اعلان تکراری نرود. */
    var lastNotifiedCargoId: Long
        get() = prefs.getLong(K_NOTIFIED, 0L)
        set(v) = prefs.edit { putLong(K_NOTIFIED, v) }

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
        const val K_ACCESS = "access"
        const val K_REFRESH = "refresh"
        const val K_TRACKING = "tracking_wanted"
        const val K_SEEN = "last_seen_cargo"
        const val K_NOTIFIED = "last_notified_cargo"
        const val K_LAT = "last_lat"
        const val K_LON = "last_lon"
    }
}
