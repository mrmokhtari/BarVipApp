package ir.ebjame.barvip.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * اتصالی که هاست بسته یا NAT اپراتور انداخته: یک بار بی‌صدا دوباره فرستاده می‌شود.
 * آدرس با 127.0.0.1 ساخته می‌شود تا فقط یک مسیر شبکه باشد و تلاش دوبارهٔ داخلی خود OkHttp
 * (برای مسیر دوم مثل ::1) در شمارش قاطی نشود.
 */
class RetryTest {

    private lateinit var server: MockWebServer
    private lateinit var api: ApiService
    private lateinit var store: InMemoryTokenStore

    private val meJson = """{"chat_id":1,"platform":"BLE","subscription_expires_at":0,
        "subscription_active":false,"tracking_active":false}"""

    @Before fun setUp() {
        server = MockWebServer(); server.start()
        store = InMemoryTokenStore("a", "r1")
        api = Network.create(store, "http://127.0.0.1:${server.port}/app-api/v1/")
    }

    @After fun tearDown() = server.shutdown()

    private fun ok(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @Test fun disconnectAtStart_thenOk_userSeesNoError() = runBlocking<Unit> {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(ok(meJson))
        val r = runCatching { api.me() }
        assertTrue("کاربر خطایی نمی‌بیند: ${r.exceptionOrNull()}", r.isSuccess)
        assertEquals(1L, r.getOrThrow().chatId)
        // MockWebServer اتصال قطع‌شده را هم (با path خالی) ثبت می‌کند
        assertEquals("دقیقاً ۲ درخواست", 2, server.requestCount)
    }

    @Test fun staleConnection_requestReachedServer_thenOk_exactlyTwoRequests() = runBlocking<Unit> {
        // همان حالت «Remote end closed connection»: درخواست رسید ولی جوابی برنگشت
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(ok("""{"cargo_id":7,"index":1,"phone":"09121234567","calls_left_today":null}"""))
        val r = runCatching { api.call(7, CallRequest(1)) }
        assertTrue(r.isSuccess)
        assertEquals("دقیقاً ۲ درخواست", 2, server.requestCount)
    }

    @Test fun verify_isNeverRetried() = runBlocking<Unit> {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(ok("""{"access_token":"A","refresh_token":"R","expires_in":900}"""))
        val r = runCatching { api.verifyOtp(VerifyRequest("09121234567", "123456", "x", "abcdef123456")) }
        assertTrue(r.isFailure)
        assertEquals("کد یک‌بارمصرف: بدون تلاش دوباره", 1, server.requestCount)
        assertEquals(MSG_CONNECTION_FAILED, r.exceptionOrNull()!!.toAppError().message)
    }

    @Test fun verify_disconnectAtStart_isNotRetriedEither() = runBlocking<Unit> {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(ok("""{"access_token":"A","refresh_token":"R","expires_in":900}"""))
        val r = runCatching { api.verifyOtp(VerifyRequest("09121234567", "123456", "x", "abcdef123456")) }
        assertTrue("verify تکرار نمی‌شود و خطا به کاربر می‌رسد", r.isFailure)
        assertEquals("فقط همان اتصال قطع‌شده؛ بدون تلاش دوباره", 1, server.requestCount)
    }

    @Test fun payments_isNeverRetried() = runBlocking<Unit> {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(ok("""{"payment_id":"p","pay_url":"https://ebjame.ir/request/"}"""))
        val r = runCatching { api.createPayment(PaymentRequest("m1")) }
        assertTrue(r.isFailure)
        assertEquals(1, server.requestCount)
    }

    @Test fun http500_isNotRetried() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"server_error","message":"خطا"}"""))
        server.enqueue(ok(meJson))
        val r = runCatching { api.me() }
        assertTrue(r.isFailure)
        assertEquals("پاسخ HTTP تکرار نمی‌شود", 1, server.requestCount)
    }

    @Test fun refresh_droppedConnection_isRetriedInsideSingleFlight() = runBlocking<Unit> {
        val cold = InMemoryTokenStore(null, "r1")       // اپ تازه باز شده
        val coldApi = Network.create(cold, "http://127.0.0.1:${server.port}/app-api/v1/")
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))               // refresh، تلاش ۱
        server.enqueue(ok("""{"access_token":"a2","refresh_token":"r2","expires_in":900}"""))          // refresh، تلاش ۲
        server.enqueue(ok(meJson))
        val r = runCatching { coldApi.me() }
        assertTrue(r.isSuccess)
        assertEquals(3, server.requestCount)
        server.takeRequest()                                             // اتصال قطع‌شده (path خالی)
        assertEquals("/app-api/v1/auth/refresh", server.takeRequest().path)
        assertEquals("Bearer a2", server.takeRequest().getHeader("Authorization"))
        assertEquals("r2", cold.refreshToken)
    }

    @Test fun twoIOExceptions_userGetsConnectionMessage() = runBlocking<Unit> {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        val e = runCatching { api.vehicles() }.exceptionOrNull()!!
        assertEquals(2, server.requestCount)
        assertEquals(MSG_CONNECTION_FAILED, e.toAppError().message)
    }
}
