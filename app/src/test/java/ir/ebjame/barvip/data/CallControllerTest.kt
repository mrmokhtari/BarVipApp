package ir.ebjame.barvip.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * دکمهٔ تماس → POST cargos/{id}/call → ACTION_DIAL (dial). سرور ساختگی با شکل یادداشت سرور.
 * dial در اپ همان Intent.ACTION_DIAL با tel: است (ui/Common.kt: dialIntent؛ در آزمون R8 هم بررسی می‌شود).
 */
class CallControllerTest {

    private lateinit var server: MockWebServer
    private lateinit var api: ApiService
    private val dialed = mutableListOf<String>()
    private lateinit var calls: CallController

    @Before fun setUp() {
        server = MockWebServer(); server.start()
        api = Network.create(InMemoryTokenStore("a", "r"), server.url("/app-api/v1/").toString())
        calls = CallController({ id, index -> apiCall { api.call(id, CallRequest(index)) } }, { dialed += it })
    }

    @After fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code)
        .setHeader("Content-Type", "application/json; charset=utf-8").setBody(body)

    @Test fun ok_opensDialerWithSameNumber() = runBlocking<Unit> {
        server.enqueue(json(200, """{"cargo_id":1682937,"index":2,"phone":"09121234567","calls_left_today":87}"""))
        val out = calls.call(1682937, 2)

        val req = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", req.method)
        assertEquals("/app-api/v1/cargos/1682937/call", req.path)
        assertEquals("""{"index":2}""", req.body.readUtf8())
        assertEquals("شماره‌گیر با همان شماره، یک بار", listOf("09121234567"), dialed)
        assertEquals(CallOutcome.Dialed(87), out)
    }

    @Test fun everyPress_isAFreshRequest_noCache() = runBlocking<Unit> {
        server.enqueue(json(200, """{"cargo_id":5,"index":1,"phone":"09121234567","calls_left_today":null}"""))
        server.enqueue(json(200, """{"cargo_id":5,"index":1,"phone":"09121234567","calls_left_today":null}"""))
        calls.call(5, 1); calls.call(5, 1)
        assertEquals(2, server.requestCount)
        assertEquals(2, dialed.size)
    }

    @Test fun subscriptionExpired_goesToCharge_noDial() = runBlocking<Unit> {
        server.enqueue(json(403, """{"error":"subscription_expired","message":"اشتراک شما تمام شده است."}"""))
        val out = calls.call(1, 1)
        assertEquals(CallOutcome.NeedCharge("اشتراک شما تمام شده است."), out)
        assertTrue(dialed.isEmpty())
    }

    @Test fun callLimit_noRetry() = runBlocking<Unit> {
        server.enqueue(json(429, """{"error":"call_limit","message":"سقف تماس امروز پر شده است."}"""))
        val first = calls.call(1, 1)
        val second = calls.call(2, 1)          // دکمهٔ دیگری؛ نباید درخواستی برود

        assertEquals(CallOutcome.LimitReached("سقف تماس امروز پر شده است."), first)
        assertEquals(CallOutcome.LimitReached("سقف تماس امروز پر شده است."), second)
        assertEquals("بدون تلاش دوباره: فقط یک درخواست", 1, server.requestCount)
        assertTrue(dialed.isEmpty())
    }

    @Test fun otherErrors_showServerMessage() = runBlocking<Unit> {
        server.enqueue(json(409, """{"error":"cargo_out_of_area","message":"این بار از موقعیت شما خیلی دور است."}"""))
        server.enqueue(json(404, """{"error":"no_phone","message":"برای این بار شماره‌ای ثبت نشده."}"""))
        server.enqueue(json(429, """{"error":"rate_limited","message":"کمی بعد دوباره امتحان کنید."}"""))
        assertEquals(CallOutcome.Failed("این بار از موقعیت شما خیلی دور است."), calls.call(1, 1))
        assertEquals(CallOutcome.Failed("برای این بار شماره‌ای ثبت نشده."), calls.call(1, 1))
        assertEquals(CallOutcome.Failed("کمی بعد دوباره امتحان کنید."), calls.call(1, 1))
        assertTrue(dialed.isEmpty())
    }
}
