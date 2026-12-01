package ir.ebjame.barvip.data

import ir.ebjame.barvip.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

object Network {

    fun create(session: SessionStore): ApiService {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY
            else HttpLoggingInterceptor.Level.NONE
        }
        val converter = AppJson.asConverterFactory("application/json; charset=utf-8".toMediaType())

        // کلاینت جدا برای refresh (بدون Authenticator تا حلقه درست نشود)
        val refreshApi = Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(baseClient().addInterceptor(logging).build())
            .addConverterFactory(converter)
            .build()
            .create(AuthRefreshService::class.java)

        val client = baseClient()
            .addInterceptor(AuthInterceptor(session))
            .authenticator(TokenAuthenticator(session, refreshApi))
            .addInterceptor(logging)
            .build()

        return Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(client)
            .addConverterFactory(converter)
            .build()
            .create(ApiService::class.java)
    }

    private fun baseClient() = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
}

private class AuthInterceptor(private val session: SessionStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val token = session.accessToken
        if (token == null || req.url.encodedPath.contains("/auth/")) return chain.proceed(req)
        return chain.proceed(req.newBuilder().header("Authorization", "Bearer $token").build())
    }
}

/** وقتی سرور 401 داد، یک بار توکن را تازه می‌کند و درخواست را تکرار می‌کند. */
private class TokenAuthenticator(
    private val session: SessionStore,
    private val refreshApi: AuthRefreshService,
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.url.encodedPath.contains("/auth/")) return null
        if (responseCount(response) >= 2) return null

        synchronized(lock) {
            val sentToken = response.request.header("Authorization")?.removePrefix("Bearer ")
            val current = session.accessToken
            // اگر نخ دیگری در این فاصله توکن را تازه کرده، با همان دوباره بفرست
            if (current != null && current != sentToken) {
                return response.request.newBuilder().header("Authorization", "Bearer $current").build()
            }
            val refresh = session.refreshToken ?: return null
            return try {
                val r = refreshApi.refresh(RefreshRequest(refresh)).execute()
                val body = r.body()
                if (r.isSuccessful && body != null) {
                    session.saveTokens(body)
                    response.request.newBuilder()
                        .header("Authorization", "Bearer ${body.accessToken}").build()
                } else {
                    if (r.code() == 401 || r.code() == 403) session.clear()
                    null
                }
            } catch (e: IOException) {
                null
            }
        }
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response
        var n = 1
        while (r?.priorResponse != null) { n++; r = r.priorResponse }
        return n
    }
}

/** خطای قابل نمایش: code کد ماشینی سرور (مثلاً not_registered) و message متن فارسی. */
data class AppError(val code: String?, val httpStatus: Int?, val message: String)

/** بدنهٔ خطا فقط یک بار قابل خواندن است، پس همهٔ تبدیل‌ها فقط از اینجا انجام می‌شود. */
fun Throwable.toAppError(): AppError = when (this) {
    is HttpException -> {
        val parsed = runCatching {
            response()?.errorBody()?.string()?.let { AppJson.decodeFromString(ApiError.serializer(), it) }
        }.getOrNull()
        val fallback = when (code()) {
            401 -> "نشست شما تمام شده؛ دوباره وارد شوید."
            402 -> "اشتراک شما تمام شده است."
            404 -> "پیدا نشد."
            429 -> "درخواست‌ها زیاد بود؛ کمی بعد دوباره امتحان کنید."
            in 500..599 -> "سرور در دسترس نیست؛ کمی بعد دوباره امتحان کنید."
            else -> "خطا (${code()})"
        }
        AppError(parsed?.error, code(), parsed?.message ?: fallback)
    }
    is IOException -> AppError(null, null, "اتصال اینترنت برقرار نیست.")
    else -> AppError(null, null, message ?: "خطای ناشناخته")
}
