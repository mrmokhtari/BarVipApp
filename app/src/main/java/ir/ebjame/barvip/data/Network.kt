package ir.ebjame.barvip.data

import ir.ebjame.barvip.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true      // return_url و start باید همیشه فرستاده شوند
    explicitNulls = false      // فیلدهای null (مثل since_id اول) فرستاده نمی‌شوند
    coerceInputValues = true
}

object Network {

    fun create(store: TokenStore, baseUrl: String = BuildConfig.API_BASE_URL): ApiService {
        val logging = networkLoggingInterceptors()   // فقط در debug چیزی دارد
        val converter = AppJson.asConverterFactory("application/json; charset=utf-8".toMediaType())

        // کلاینت جدا برای refresh (بدون Authenticator تا حلقه درست نشود)
        val refreshApi = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(baseClient().apply { logging.forEach { addInterceptor(it) } }.build())
            .addConverterFactory(converter)
            .build()
            .create(AuthRefreshService::class.java)

        val refresher = TokenRefresher(store, refreshApi)
        val client = baseClient()
            .addInterceptor(AuthInterceptor(store, refresher))
            .authenticator(TokenAuthenticator(refresher))
            .apply { logging.forEach { addInterceptor(it) } }
            .build()

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(converter)
            .build()
            .create(ApiService::class.java)
    }

    /** همهٔ کلاینت‌های اپ (API، refresh، version.json) از همین تنظیم اتصال استفاده می‌کنند. */
    private fun baseClient() = httpClientBuilder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })

    /**
     * هاست ebjame.ir اتصال بی‌کار را حدود ۶۰ ثانیه بعد می‌بندد (۶۰ ثانیه باز، ۷۵ ثانیه بسته).
     * پس اتصال بی‌کار بعد از ۳۰ ثانیه دور ریخته می‌شود و هر IOException یک بار بی‌صدا تکرار می‌شود.
     */
    fun httpClientBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(RetryOnIOExceptionInterceptor())
}

/**
 * فقط برای IOException (اتصال افتاده، timeout، «unexpected end of stream»، UnknownHost)، نه پاسخ HTTP:
 * یک بار، بی‌صدا، بعد از ۵۰۰ میلی‌ثانیه دوباره می‌فرستد.
 *
 * تکرار نمی‌شود برای auth/verify (کد یک‌بارمصرف است) و payments (پرداخت تکراری می‌سازد).
 *
 * auth/refresh هم تکرار می‌شود، ولی داخل همان قفل single-flight (TokenRefresher)؛ پس باز هم در هر
 * لحظه فقط یک refresh در جریان است.
 *
 * این interceptor بیرونی‌ترین لایه است؛ هر تلاش دوباره از همان AuthInterceptor و Authenticator
 * (و در نتیجه از همان refresh تک‌پرواز) رد می‌شود.
 */
class RetryOnIOExceptionInterceptor(private val delayMs: Long = 500) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!isRetryable(req)) return chain.proceed(req)
        return try {
            chain.proceed(req)
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
            try { Thread.sleep(delayMs) } catch (ie: InterruptedException) { throw e }
            chain.proceed(req)
        }
    }

    private fun isRetryable(req: Request): Boolean {
        val path = req.url.encodedPath
        return !path.endsWith("/auth/verify") && !path.endsWith("/payments")
    }
}

private fun isAuthPath(req: Request) = req.url.encodedPath.contains("/auth/")

/**
 * تنها جایی که auth/refresh صدا زده می‌شود (single-flight).
 *
 * سرور اگر refresh token قبلی دوباره استفاده شود همهٔ نشست‌های راننده را باطل می‌کند، پس:
 * - همهٔ درخواست‌ها (UI و سرویس پس‌زمینه) پشت یک قفل منتظر می‌مانند؛
 * - هر کس بعد از قفل ببیند توکن عوض شده، از همان توکن جدید استفاده می‌کند و refresh نمی‌زند؛
 * - توکن جدید قبل از برگرداندن ذخیره می‌شود.
 */
class TokenRefresher(private val store: TokenStore, private val api: AuthRefreshService) {
    private val lock = Any()

    /**
     * یک access token معتبر برمی‌گرداند یا null.
     * failedAccess همان توکنی است که 401 گرفته (یا null وقتی اصلاً توکنی در حافظه نبود).
     */
    /** حساب روی گوشی دیگری وارد شده: refresh نزن، هر دو توکن را پاک کن. */
    fun sessionReplaced(message: String?) = synchronized(lock) {
        store.clear(message ?: MSG_SESSION_REPLACED)
    }

    fun freshAccessToken(failedAccess: String?): String? = synchronized(lock) {
        val current = store.accessToken
        if (current != null && current != failedAccess) return current
        val refresh = store.refreshToken ?: return null
        try {
            val r = api.refresh(RefreshRequest(refresh)).execute()
            val body = r.body()
            when {
                r.isSuccessful && body != null -> {
                    store.saveTokens(body.accessToken, body.refreshToken)
                    body.accessToken
                }
                // فقط 401 یعنی خروج از حساب؛ 404، 503، 5xx یعنی توکن‌ها بمانند و بعداً دوباره تلاش شود.
                // session_replaced (ورود روی گوشی دیگر) پیام سرور را برای نمایش نگه می‌دارد.
                r.code() == 401 -> {
                    val err = parseApiError(r.errorBody()?.string())
                    store.clear(if (err?.error == SESSION_REPLACED) err.message ?: MSG_SESSION_REPLACED else null)
                    null
                }
                else -> null
            }
        } catch (e: IOException) {
            null
        }
    }
}

private class AuthInterceptor(
    private val store: TokenStore,
    private val refresher: TokenRefresher,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (isAuthPath(req)) return chain.proceed(req)
        // بعد از باز شدن دوبارهٔ اپ access در حافظه نیست: از همان مسیر single-flight یک refresh
        var token = store.accessToken
        if (token == null && store.refreshToken != null) token = refresher.freshAccessToken(null)
        if (token == null) return chain.proceed(req)
        return chain.proceed(req.newBuilder().header("Authorization", "Bearer $token").build())
    }
}

/** وقتی سرور 401 داد، یک بار (از مسیر single-flight) توکن را تازه می‌کند و درخواست را تکرار می‌کند. */
private class TokenAuthenticator(private val refresher: TokenRefresher) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        if (isAuthPath(response.request)) return null
        // 401 session_replaced با 401 معمولی فرق دارد: refresh نمی‌زنیم (refresh هم همین را می‌دهد)
        val err = parseApiError(runCatching { response.peekBody(8 * 1024).string() }.getOrNull())
        if (err?.error == SESSION_REPLACED) {
            refresher.sessionReplaced(err.message)
            return null
        }
        if (responseCount(response) >= 2) return null       // باز هم 401 → صفحهٔ ورود
        val sent = response.request.header("Authorization")?.removePrefix("Bearer ")
        val fresh = refresher.freshAccessToken(sent) ?: return null
        if (fresh == sent) return null
        return response.request.newBuilder().header("Authorization", "Bearer $fresh").build()
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response
        var n = 1
        while (r?.priorResponse != null) { n++; r = r.priorResponse }
        return n
    }
}

/** خطای قابل نمایش: code کد ماشینی سرور (مثلاً not_registered) و message متن فارسی. */
data class AppError(val code: String?, val httpStatus: Int?, val message: String) {
    /** سرویس خاموش یا در دسترس نیست (404/503 بدون بدنه، 502 پروکسی، خطای شبکه). */
    val serviceUnavailable: Boolean get() = code == SERVICE_UNAVAILABLE
    /** همین حساب روی گوشی دیگری وارد شده است. */
    val sessionReplaced: Boolean get() = code == SESSION_REPLACED
}

const val SESSION_REPLACED = "session_replaced"
const val MSG_SESSION_REPLACED = "حساب شما روی گوشی دیگری وارد شده است. برای ادامه دوباره وارد شوید."

/** بدنهٔ خطای قراردادی {"error","message"}؛ اگر نبود null. */
fun parseApiError(raw: String?): ApiError? = raw?.takeIf { it.isNotBlank() }?.let {
    runCatching { AppJson.decodeFromString(ApiError.serializer(), it) }.getOrNull()
}?.takeIf { it.error.isNotBlank() }

const val SERVICE_UNAVAILABLE = "service_unavailable"
const val MSG_CONNECTION_FAILED = "اتصال برقرار نشد؛ دوباره امتحان کنید."
const val MSG_UNAVAILABLE = "سرویس موقتاً در دسترس نیست؛ کمی بعد دوباره امتحان کنید."

/** بدنهٔ خطا فقط یک بار قابل خواندن است، پس همهٔ تبدیل‌ها فقط از اینجا انجام می‌شود. */
fun Throwable.toAppError(): AppError = when (this) {
    is HttpException -> {
        val parsed = parseApiError(runCatching { response()?.errorBody()?.string() }.getOrNull())
        val status = code()
        when {
            parsed != null ->
                AppError(parsed.error, status, parsed.message ?: fallbackMessage(status))
            // بدون بدنهٔ قراردادی: 404 و 503 یعنی سرویس خاموش است؛ 502 یعنی پروکسی به سرور نرسید
            status == 404 || status == 503 || status == 502 ->
                AppError(SERVICE_UNAVAILABLE, status, MSG_UNAVAILABLE)
            else -> AppError(null, status, fallbackMessage(status))
        }
    }
    // فقط وقتی تلاش دوباره هم شکست خورده به اینجا می‌رسد
    is IOException -> AppError(SERVICE_UNAVAILABLE, null, MSG_CONNECTION_FAILED)
    is kotlinx.serialization.SerializationException ->
        AppError(null, null, "پاسخ سرور قابل خواندن نبود؛ کمی بعد دوباره امتحان کنید.")
    else -> AppError(null, null, message ?: "خطای ناشناخته")
}

private fun fallbackMessage(status: Int) = when (status) {
    401 -> "نشست شما تمام شده؛ دوباره وارد شوید."
    429 -> "درخواست‌ها زیاد بود؛ کمی بعد دوباره امتحان کنید."
    in 500..599 -> "خطای سرور؛ کمی بعد دوباره امتحان کنید."
    else -> "خطا ($status)"
}
