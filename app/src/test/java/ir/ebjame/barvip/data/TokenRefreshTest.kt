package ir.ebjame.barvip.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * single-flight بودن auth/refresh (بند ۴ یادداشت سرور).
 * سرور ساختگی مثل سرور واقعی رفتار می‌کند: هر refresh توکن جدید می‌دهد و refresh token قبلی
 * را باطل می‌کند؛ استفادهٔ دوباره از توکن قبلی 401 می‌گیرد. هیچ درخواستی به سرور واقعی نمی‌رود.
 */
class TokenRefreshTest {

    private lateinit var server: MockWebServer
    private val refreshCalls = AtomicInteger()
    private val unauthorized = AtomicInteger()
    @Volatile private var serverRefresh = "r1"
    @Volatile private var serverAccess = "a2"
    @Volatile private var refreshStatus = 200

    private val meJson = """{"chat_id":1,"platform":"BLE","name":null,"phone":null,"car_topic":null,
        "car_name":null,"subscription_expires_at":0,"subscription_active":false,"tracking_active":false}"""

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/auth/refresh") -> {
                        refreshCalls.incrementAndGet()
                        Thread.sleep(300)                       // پنجرهٔ هم‌زمانی را بزرگ می‌کند
                        val body = request.body.readUtf8()
                        when {
                            refreshStatus != 200 -> MockResponse().setResponseCode(refreshStatus)
                            !body.contains("\"$serverRefresh\"") ->
                                MockResponse().setResponseCode(401)
                                    .setBody("""{"error":"unauthorized","message":"نشست نامعتبر"}""")
                            else -> {
                                val n = refreshCalls.get() + 1
                                serverRefresh = "r$n"; serverAccess = "a$n"
                                MockResponse().setBody(
                                    """{"access_token":"$serverAccess","refresh_token":"$serverRefresh","expires_in":900}"""
                                )
                            }
                        }
                    }
                    path.endsWith("/me") -> {
                        if (request.getHeader("Authorization") == "Bearer $serverAccess" && refreshCalls.get() > 0)
                            MockResponse().setBody(meJson)
                        else {
                            unauthorized.incrementAndGet()
                            Thread.sleep(50)
                            MockResponse().setResponseCode(401)
                                .setBody("""{"error":"unauthorized","message":"توکن منقضی"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun api(store: TokenStore) = Network.create(store, server.url("/app-api/v1/").toString())

    private fun tenConcurrentMeCalls(api: ApiService) = runBlocking {
        (1..10).map { async(Dispatchers.IO) { runCatching { api.me() } } }.awaitAll()
    }

    @Test fun expiredAccess_tenConcurrentRequests_makeExactlyOneRefresh() {
        val store = InMemoryTokenStore(access = "expired", refresh = "r1")
        val results = tenConcurrentMeCalls(api(store))

        assertEquals("auth/refresh calls", 1, refreshCalls.get())
        assertTrue("همهٔ ۱۰ درخواست بعد از refresh موفق شوند", results.all { it.isSuccess })
        assertTrue("درخواست‌ها واقعاً هم‌زمان 401 گرفته باشند", unauthorized.get() >= 2)
        assertEquals("r2", store.refreshToken)
        assertEquals("a2", store.accessToken)
    }

    @Test fun coldStart_noAccessInMemory_tenConcurrentRequests_makeExactlyOneRefresh() {
        // بعد از باز شدن دوبارهٔ اپ فقط refresh token روی دیسک است (UI و سرویس هم‌زمان)
        val store = InMemoryTokenStore(access = null, refresh = "r1")
        val results = tenConcurrentMeCalls(api(store))

        assertEquals("auth/refresh calls", 1, refreshCalls.get())
        assertTrue(results.all { it.isSuccess })
        assertEquals("r2", store.refreshToken)
    }

    @Test fun refreshServiceUnavailable_keepsTokens() {
        refreshStatus = 503
        val store = InMemoryTokenStore(access = null, refresh = "r1")
        val result = runBlocking { runCatching { api(store).me() } }

        assertTrue(result.isFailure)
        assertEquals("توکن‌ها با 503 نباید پاک شوند", "r1", store.refreshToken)
    }

    @Test fun refreshUnauthorized_clearsSession() {
        refreshStatus = 401
        val store = InMemoryTokenStore(access = "expired", refresh = "r1")
        val result = runBlocking { runCatching { api(store).me() } }

        assertTrue(result.isFailure)
        assertNull("با 401 از refresh باید از حساب خارج شد", store.refreshToken)
        assertNull(store.accessToken)
    }

    @Test fun serviceOff_404WithoutBody_mapsToUnavailable() {
        val e = runBlocking {
            runCatching { api(InMemoryTokenStore("a", "r")).vehicles() }.exceptionOrNull()!!
        }
        val err = e.toAppError()
        assertTrue(err.serviceUnavailable)
        assertEquals(MSG_UNAVAILABLE, err.message)
    }
}
