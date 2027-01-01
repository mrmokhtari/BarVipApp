package ir.ebjame.barvip.billing

import ir.ebjame.barvip.data.ApiService
import ir.ebjame.barvip.data.InMemoryTokenStore
import ir.ebjame.barvip.data.Network
import ir.ebjame.barvip.data.StoreStartRequest
import ir.ebjame.barvip.data.StoreVerifyRequest
import ir.ebjame.barvip.data.apiCall
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * جریان خرید بازار با سرور ساختگی (شکل docs/BAZAAR-BILLING-SPEC.md) و بازار ساختگی.
 * قاعدهٔ اصلی: فقط بعد از ۲۰۰ سرور consume؛ خطای موقت خرید را نگه می‌دارد تا recover.
 */
class StoreCheckoutTest {

    private lateinit var server: MockWebServer
    private lateinit var api: ApiService
    private lateinit var store: FakeStore
    private lateinit var checkout: StoreCheckout

    private class FakeStore : StoreClient {
        var unavailable: String? = null
        var next: StoreResult? = null
        val pending = mutableListOf<StorePurchase>()
        val consumed = mutableListOf<String>()
        val bought = mutableListOf<Pair<String, String>>()
        override suspend fun unavailableReason() = unavailable
        override suspend fun purchase(sku: String, payload: String): StoreResult {
            bought += sku to payload
            val r = next ?: StoreResult.Purchased(StorePurchase(sku, "tok-$payload", payload, "ord-1"))
            if (r is StoreResult.Purchased) pending += r.purchase
            return r
        }
        override suspend fun unconsumed() = pending.toList()
        override suspend fun consume(purchaseToken: String): Boolean {
            consumed += purchaseToken; pending.removeAll { it.purchaseToken == purchaseToken }; return true
        }
    }

    @Before fun setUp() {
        server = MockWebServer(); server.start()
        api = Network.create(InMemoryTokenStore("a", "r"), server.url("/app-api/v1/").toString())
        store = FakeStore()
        checkout = StoreCheckout(store, object : StoreBackend {
            override suspend fun start(body: StoreStartRequest) = apiCall { api.bazaarStart(body) }
            override suspend fun verify(body: StoreVerifyRequest) = apiCall { api.bazaarVerify(body) }
        })
    }

    @After fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code)
        .setHeader("Content-Type", "application/json; charset=utf-8").setBody(body)

    private fun obj(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject
    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

    @Test fun happyPath_startPurchaseVerifyThenConsume() = runBlocking<Unit> {
        server.enqueue(json(200, """{"sku":"barvip_m3_t5","payload":"bz_7f3k"}"""))
        server.enqueue(json(200, """{"status":"ok","already_applied":false,"applied_to_me":true,"subscription_expires_at":1767000000,"days_added":90}"""))

        val r = checkout.buy("m3")

        val start = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/app-api/v1/payments/bazaar/start", start.path)
        assertEquals("m3", obj(start.body.readUtf8()).str("plan_id"))
        assertEquals(listOf("barvip_m3_t5" to "bz_7f3k"), store.bought)

        val verify = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/app-api/v1/payments/bazaar/verify", verify.path)
        val v = obj(verify.body.readUtf8())
        assertEquals("barvip_m3_t5", v.str("sku"))
        assertEquals("tok-bz_7f3k", v.str("purchase_token"))
        assertEquals("bz_7f3k", v.str("payload"))
        assertEquals("ord-1", v.str("order_id"))

        assertEquals(CheckoutResult.Applied(1767000000, true), r)
        assertEquals(listOf("tok-bz_7f3k"), store.consumed)
    }

    @Test fun serverDown_afterPurchase_keepsPurchaseUnconsumed_thenRecover() = runBlocking<Unit> {
        server.enqueue(json(200, """{"sku":"s1","payload":"p1"}"""))
        server.enqueue(json(503, """{"error":"store_unreachable","message":"بازار پاسخ نداد"}"""))

        assertEquals(CheckoutResult.VerifyPending, checkout.buy("m1"))
        assertTrue(store.consumed.isEmpty())
        assertEquals(1, store.pending.size)

        // اجرای بعدی اپ: همان توکن دوباره؛ سرور می‌گوید قبلاً ثبت شده → مصرف
        server.enqueue(json(200, """{"status":"ok","already_applied":true,"applied_to_me":true,"subscription_expires_at":1767000000}"""))
        assertEquals(1, checkout.recover())
        assertEquals(listOf("tok-p1"), store.consumed)
    }

    @Test fun networkDrop_isRetryable() = runBlocking<Unit> {
        server.enqueue(json(200, """{"sku":"s1","payload":"p1"}"""))
        // verify دوباره فرستاده می‌شود (یک تلاش خودکار برای IOException)، هر دو قطع
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertEquals(CheckoutResult.VerifyPending, checkout.buy("m1"))
        assertTrue(store.consumed.isEmpty())
    }

    @Test fun invalidPurchase_notConsumed_andMessageShown() = runBlocking<Unit> {
        server.enqueue(json(200, """{"sku":"s1","payload":"p1"}"""))
        server.enqueue(json(400, """{"error":"invalid_purchase","message":"خرید در بازار پیدا نشد."}"""))
        val r = checkout.buy("m1")
        assertTrue(r is CheckoutResult.Failed && r.message.startsWith("خرید در بازار پیدا نشد."))
        assertTrue(store.consumed.isEmpty())
    }

    @Test fun canceledInBazaar_noVerify() = runBlocking<Unit> {
        server.enqueue(json(200, """{"sku":"s1","payload":"p1"}"""))
        store.next = StoreResult.Canceled
        assertEquals(CheckoutResult.Canceled, checkout.buy("m1"))
        server.takeRequest(5, TimeUnit.SECONDS)   // start
        assertEquals(null, server.takeRequest(300, TimeUnit.MILLISECONDS))
    }

    @Test fun bazaarMissing_noServerCall() = runBlocking<Unit> {
        store.unavailable = "بازار نصب نیست"
        assertEquals(CheckoutResult.Failed("بازار نصب نیست"), checkout.buy("m1"))
        assertEquals(0, server.requestCount)
    }

    @Test fun leftoverPurchase_isFinishedBeforeNewOne() = runBlocking<Unit> {
        store.pending += StorePurchase("s_old", "tok-old", "p-old", null)
        server.enqueue(json(200, """{"status":"ok","already_applied":false,"applied_to_me":false}"""))
        server.enqueue(json(200, """{"sku":"s1","payload":"p1"}"""))
        server.enqueue(json(200, """{"status":"ok","subscription_expires_at":1767000000}"""))

        checkout.buy("m1")

        val first = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/app-api/v1/payments/bazaar/verify", first.path)
        val b = obj(first.body.readUtf8())
        assertEquals("tok-old", b.str("purchase_token"))
        assertFalse(b.containsKey("order_id"))            // null فرستاده نمی‌شود (explicitNulls=false)
        assertEquals(listOf("tok-old", "tok-p1"), store.consumed)
    }

    @Test fun plans_storeQuery_andSkuParsed() = runBlocking<Unit> {
        server.enqueue(json(200, """[{"id":"m1","title":"یک ماهه","days":30,"price_toman":200000,"bazaar_sku":"barvip_m1_t5"}]"""))
        val p = api.plans("bazaar")
        assertEquals("/app-api/v1/plans?store=bazaar", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
        assertEquals("barvip_m1_t5", p.single().bazaarSku)

        server.enqueue(json(200, """[{"id":"m1","title":"یک ماهه","days":30,"price_toman":200000}]"""))
        assertEquals(null, api.plans().single().bazaarSku)
        assertEquals("/app-api/v1/plans", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
    }
}
