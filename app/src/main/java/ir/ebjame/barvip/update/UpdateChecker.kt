package ir.ebjame.barvip.update

import android.content.Context
import androidx.core.content.edit
import ir.ebjame.barvip.BuildConfig
import ir.ebjame.barvip.data.AppJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** شکل https://ebjame.ir/download/version.json (روی هاست سایت؛ جزو API نیست). */
@Serializable
data class VersionInfo(
    @SerialName("version_code") val versionCode: Int,
    @SerialName("version_name") val versionName: String? = null,
    @SerialName("min_version_code") val minVersionCode: Int = 0,
    val url: String? = null,
    @SerialName("size_bytes") val sizeBytes: Long? = null,
    val sha256: String? = null,
    @SerialName("cert_sha256") val certSha256: String? = null,
    val notes: String? = null,
)

/** تنها جای خواندن/نوشتن version.json (همین را آزمون R8 هم صدا می‌زند). */
object VersionJson {
    fun parse(json: String): VersionInfo = AppJson.decodeFromString(VersionInfo.serializer(), json)
    fun encode(info: VersionInfo): String = AppJson.encodeToString(VersionInfo.serializer(), info)
}

sealed interface UpdateState {
    data object None : UpdateState
    /** نسخهٔ جدید هست؛ «دانلود» و «بعداً». */
    data class Optional(val info: VersionInfo) : UpdateState
    /** versionCode اپ کمتر از min_version_code است؛ اپ تا به‌روزرسانی کار نمی‌کند. */
    data class Forced(val info: VersionInfo) : UpdateState
}

/**
 * بررسی نسخهٔ جدید: هنگام باز شدن اپ، حداکثر هر ۶ ساعت یک بار. خطا یا نبودن فایل بی‌صدا
 * نادیده گرفته می‌شود و هرگز مانع کار اپ نمی‌شود. آخرین پاسخ ذخیره می‌شود تا حالت اجباری
 * بدون اینترنت هم برقرار بماند.
 */
class UpdateChecker(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("barvip_update", Context.MODE_PRIVATE)
    // همان تنظیم اتصال کلاینت API (pool سی‌ثانیه‌ای و یک تلاش دوباره برای IOException)
    private val http = ir.ebjame.barvip.data.Network.httpClientBuilder().build()

    /** وضعیت از روی آخرین پاسخ ذخیره‌شده، بدون شبکه. */
    fun cachedState(): UpdateState {
        // نسخهٔ کافه بازار به‌روزرسانی را از خود بازار می‌گیرد؛ لینک دانلود بیرونی ممنوع است
        if (!BuildConfig.SELF_UPDATE) return UpdateState.None
        val info = cached() ?: return UpdateState.None
        return stateFor(info)
    }

    fun isForced(): Boolean = cachedState() is UpdateState.Forced

    /** اگر ۶ ساعت از آخرین بررسی موفق گذشته باشد، فایل را دوباره می‌خواند. */
    suspend fun checkIfDue(): UpdateState {
        if (BuildConfig.DEMO_MODE || !BuildConfig.SELF_UPDATE) return UpdateState.None
        val last = prefs.getLong(K_LAST, 0L)
        if (System.currentTimeMillis() - last >= INTERVAL_MS) {
            fetch()?.let { info ->
                prefs.edit {
                    putLong(K_LAST, System.currentTimeMillis())
                    putString(K_JSON, VersionJson.encode(info))
                    remove(K_DISMISSED)      // «بعداً» فقط تا بررسی بعدی اعتبار دارد
                }
            }
        }
        return cachedState()
    }

    /** «بعداً»: این نسخه تا بررسی بعدی دوباره پیشنهاد نشود. */
    fun dismiss(info: VersionInfo) = prefs.edit { putInt(K_DISMISSED, info.versionCode) }

    private fun stateFor(info: VersionInfo): UpdateState {
        val current = BuildConfig.VERSION_CODE
        return when {
            current < info.minVersionCode -> UpdateState.Forced(info)
            info.versionCode > current && info.versionCode != prefs.getInt(K_DISMISSED, -1) ->
                UpdateState.Optional(info)
            else -> UpdateState.None
        }
    }

    private fun cached(): VersionInfo? = prefs.getString(K_JSON, null)?.let {
        runCatching { VersionJson.parse(it) }.getOrNull()
    }

    private suspend fun fetch(): VersionInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(BuildConfig.VERSION_INFO_URL).header("Cache-Control", "no-cache").build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val body = r.body?.string() ?: return@use null
                VersionJson.parse(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null     // بی‌صدا: نبودن فایل، خطای شبکه یا JSON خراب
        }
    }

    private companion object {
        const val INTERVAL_MS = 6 * 60 * 60 * 1000L
        const val K_LAST = "last_success_at"
        const val K_JSON = "version_json"
        const val K_DISMISSED = "dismissed_code"
    }
}
