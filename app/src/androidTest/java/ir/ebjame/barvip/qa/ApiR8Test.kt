package ir.ebjame.barvip.qa

import androidx.test.ext.junit.runners.AndroidJUnit4
import ir.ebjame.barvip.data.ApiService
import ir.ebjame.barvip.data.Destination
import ir.ebjame.barvip.data.DestinationsUpdate
import ir.ebjame.barvip.data.LocationReport
import ir.ebjame.barvip.data.MSG_UNAVAILABLE
import ir.ebjame.barvip.data.Network
import ir.ebjame.barvip.data.OtpRequest
import ir.ebjame.barvip.data.PaymentRequest
import ir.ebjame.barvip.data.RefreshRequest
import ir.ebjame.barvip.data.TokenStore
import ir.ebjame.barvip.data.VehicleUpdate
import ir.ebjame.barvip.data.VerifyRequest
import ir.ebjame.barvip.data.toAppError
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * همهٔ مسیرهای API روی کد کوچک‌شده با R8 (build type «minifiedQa» = قواعد release).
 * سرور ساختگی روی خود دستگاه پاسخ‌هایی با شکل docs/APP-DEVELOPER-NOTES.md می‌دهد.
 * برای هر مسیر هم بدنهٔ ارسالی (نام فیلدها) و هم خوانده شدن پاسخ بررسی می‌شود.
 */
@RunWith(AndroidJUnit4::class)
class ApiR8Test {

    private lateinit var server: MockWebServer
    private lateinit var api: ApiService
    private val store = TestTokenStore(access = "a1", refresh = "r1")

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        api = Network.create(store, server.url("/app-api/v1/").toString())
    }

    @After fun tearDown() = server.shutdown()

    private fun ok(json: String) = MockResponse().setHeader("Content-Type", "application/json; charset=utf-8").setBody(json)
    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
    private fun RecordedRequest.json() = JSONObject(body.readUtf8())

    private val meJson = """{"chat_id":123456789,"platform":"BLE","name":"علی","phone":"09121234567",
        "car_topic":12,"car_name":"نیسان","subscription_expires_at":1798000000,
        "subscription_active":true,"tracking_active":false}"""

    @Test fun authOtp() = runBlocking<Unit> {
        server.enqueue(ok("""{"sent_via":"bale","bot_username":"ebjameBot","expires_in":120,"resend_after":60}"""))
        val r = api.requestOtp(OtpRequest("09121234567"))
        val req = take()
        assertEquals("POST", req.method)
        assertEquals("/app-api/v1/auth/otp", req.path)
        assertNull("auth/* بدون توکن", req.getHeader("Authorization"))
        assertEquals("09121234567", req.json().getString("phone"))
        assertEquals("bale", r.sentVia); assertEquals("ebjameBot", r.botUsername)
        assertEquals(120, r.expiresIn); assertEquals(60, r.resendAfter)
    }

    @Test fun authVerify() = runBlocking<Unit> {
        server.enqueue(ok("""{"access_token":"A","refresh_token":"R","expires_in":900,"user":$meJson}"""))
        val r = api.verifyOtp(VerifyRequest("09121234567", "123456", "Samsung A52", "a1b2c3d4e5f60718"))
        val body = take().json()
        assertEquals("device_id اجباری است", "a1b2c3d4e5f60718", body.getString("device_id"))
        assertEquals("123456", body.getString("code"))
        assertEquals("Samsung A52", body.getString("device_name"))
        assertEquals("A", r.accessToken); assertEquals("R", r.refreshToken); assertEquals(900, r.expiresIn)
        assertEquals(12, r.user!!.carTopic); assertEquals("نیسان", r.user!!.carName)
    }

    @Test fun authOtpSms_newAccount() = runBlocking<Unit> {
        server.enqueue(ok("""{"sent_via":"sms","bot_username":null,"is_new":true,"expires_in":120,"resend_after":60}"""))
        val r = api.requestOtp(OtpRequest("09351234567"))
        take()
        assertEquals("sms", r.sentVia); assertNull(r.botUsername); assertTrue(r.isNew)
        // سرور قدیمی is_new نمی‌فرستد
        server.enqueue(ok("""{"sent_via":"telegram","bot_username":"b","expires_in":120,"resend_after":60}"""))
        assertFalse(api.requestOtp(OtpRequest("09121234567")).isNew.also { take() })
    }

    @Test fun authVerify_newAppAccount() = runBlocking<Unit> {
        server.enqueue(ok("""{"access_token":"A","refresh_token":"R","expires_in":900,"is_new":true,"gift_days":3,
            "user":{"chat_id":100009351234567,"platform":"APP","name":null,"phone":"09351234567","car_topic":null,
            "car_name":null,"subscription_expires_at":1798000000,"subscription_active":true,"tracking_active":false}}"""))
        val r = api.verifyOtp(VerifyRequest("09351234567", "123456", "Samsung A52", "a1b2c3d4e5f60718"))
        take()
        assertTrue(r.isNew); assertEquals(3, r.giftDays)
        assertEquals("chat_id حساب اپی ۱۵ رقمی است (Long)", 100009351234567L, r.user!!.chatId)
        assertEquals("APP", r.user!!.platform); assertNull(r.user!!.carTopic)
    }

    @Test fun authRefreshThroughAuthenticator_andLogout() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized","message":"منقضی"}"""))
        server.enqueue(ok("""{"access_token":"a2","refresh_token":"r2","expires_in":900}"""))
        server.enqueue(ok(meJson))
        val me = api.me()
        assertEquals("Bearer a1", take().getHeader("Authorization"))
        val refresh = take()
        assertEquals("/app-api/v1/auth/refresh", refresh.path)
        assertEquals("r1", refresh.json().getString("refresh_token"))
        assertEquals("Bearer a2", take().getHeader("Authorization"))
        assertEquals("r2", store.refreshToken)
        assertEquals(123456789L, me.chatId)

        server.enqueue(MockResponse().setResponseCode(204))
        api.logout(RefreshRequest("r2"))
        val out = take()
        assertEquals("/app-api/v1/auth/logout", out.path)
        assertEquals("r2", out.json().getString("refresh_token"))
    }

    @Test fun meWithNulls() = runBlocking<Unit> {
        server.enqueue(ok("""{"chat_id":1,"platform":"TEL","name":null,"phone":null,"car_topic":null,
            "car_name":null,"subscription_expires_at":0,"subscription_active":false,"tracking_active":false}"""))
        val me = api.me()
        assertEquals("Bearer a1", take().getHeader("Authorization"))
        assertNull(me.phone); assertNull(me.carTopic); assertFalse(me.subscriptionActive)
    }

    @Test fun vehiclesAndUpdate() = runBlocking<Unit> {
        server.enqueue(ok("""[{"topic":12,"name":"نیسان"},{"topic":3,"name":"خاور"}]"""))
        val list = api.vehicles()
        assertEquals("/app-api/v1/vehicles", take().path)
        assertEquals(2, list.size); assertEquals("خاور", list[1].name)

        server.enqueue(ok(meJson))
        api.updateVehicle(VehicleUpdate(12))
        val req = take()
        assertEquals("PUT", req.method)
        assertEquals("/app-api/v1/me/vehicle", req.path)
        assertEquals(12, req.json().getInt("car_topic"))
    }

    @Test fun location_sendsStartAndSince() = runBlocking<Unit> {
        server.enqueue(ok("""{"tracking_active":true,"nearby_count":93,"new_count":2,"max_cargo_id":1682937,
            "subscription_active":true,"next_report_after":60,"support_last_reply_id":130}"""))
        val r = api.reportLocation(LocationReport(35.6892, 51.389, 12.5f, 1798000000, 1682930, start = true))
        val body = take().json()
        assertEquals(35.6892, body.getDouble("lat"), 1e-9)
        assertEquals(1682930L, body.getLong("since_id"))
        assertEquals(1798000000L, body.getLong("recorded_at"))
        assertTrue("start باید همیشه فرستاده شود", body.getBoolean("start"))
        assertEquals(93, r.nearbyCount); assertEquals(2, r.newCount)
        assertEquals(1682937L, r.maxCargoId); assertEquals(60, r.nextReportAfter)
        assertEquals(130L, r.supportLastReplyId)

        // گزارش خودکار: start=false هم باید در بدنه باشد؛ since_id خالی فرستاده نشود
        server.enqueue(ok("""{"tracking_active":false,"nearby_count":0,"new_count":0,"max_cargo_id":null,
            "subscription_active":true,"next_report_after":60}"""))
        val r2 = api.reportLocation(LocationReport(35.0, 51.0, null, 1798000060, null, start = false))
        val b2 = take().json()
        assertTrue(b2.has("start")); assertFalse(b2.getBoolean("start"))
        assertFalse(b2.has("since_id"))
        assertFalse(r2.trackingActive)
    }

    @Test fun cargos_withAndWithoutCoords() = runBlocking<Unit> {
        val json = """{"total":2,"subscription_active":false,"max_cargo_id":1682937,"items":[
            {"id":1682937,"from_place":"تهران","to_place":"قم","from_lat":35.68,"from_lon":51.38,"distance_km":4.7,
             "car_name":"نیسان","weight":"2.5","fare":"توافقی","phone_count":2,
             "description":"تماس ***","verified":true,"created_at":1798000000},
            {"id":1682930,"from_place":null,"to_place":null,"from_lat":35.7,"from_lon":51.4,"distance_km":9.1,
             "car_name":null,"weight":null,"fare":null,"phone_count":0,"description":null,"verified":false,"created_at":1797990000}]}"""
        server.enqueue(ok(json))
        val r = api.cargos(35.68, 51.38, 100)
        assertEquals("/app-api/v1/cargos?lat=35.68&lon=51.38&radius=100", take().path)
        assertEquals(2, r.total); assertFalse(r.subscriptionActive)
        assertEquals("توافقی", r.items[0].fare); assertTrue(r.items[0].verified)
        assertEquals(2, r.items[0].phoneCount)
        assertEquals(0, r.items[1].phoneCount)
        assertNull(r.items[1].fromPlace); assertEquals(9.1, r.items[1].distanceKm, 1e-9)

        server.enqueue(ok(json))
        api.cargos(null, null, 100)
        assertEquals("/app-api/v1/cargos?radius=100", take().path)
    }

    @Test fun announcer() = runBlocking<Unit> {
        server.enqueue(ok("""{"cargo_id":1684907,"verified":false,"phones":[
            {"index":1,"cargo_count":29,"first_date":"1405/08/24","last_date":"1405/09/11",
             "active_days":17,"fraud_reported":false,"risk_percent":60,"risk_level":"high"},
            {"index":2,"cargo_count":3,"first_date":"1405/09/10","last_date":"1405/09/11",
             "active_days":2,"fraud_reported":true,"risk_percent":90,"risk_level":"severe"}]}"""))
        val a = api.announcer(1684907)
        val req = take()
        assertEquals("GET", req.method); assertEquals("/app-api/v1/cargos/1684907/announcer", req.path)
        assertEquals(2, a.phones.size)
        assertEquals(29, a.phones[0].cargoCount); assertEquals("1405/08/24", a.phones[0].firstDate)
        assertEquals("high", a.phones[0].riskLevel); assertEquals(60, a.phones[0].riskPercent)
        assertEquals(2, a.phones[1].index); assertTrue(a.phones[1].fraudReported)

        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"cargo_not_found","message":"بار پیدا نشد"}"""))
        val e = runCatching { api.announcer(1) }.exceptionOrNull()!!.toAppError()
        assertEquals("cargo_not_found", e.code)
    }

    /** سناریوی «ورود روی گوشی دوم ← گوشی اول بیرون می‌رود» روی کد R8: گزارش پس‌زمینهٔ گوشی اول. */
    @Test fun sessionReplaced_onBackgroundLocation_noRefresh_tokensCleared() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(401)
            .setBody("""{"error":"session_replaced","message":"حساب شما روی گوشی دیگری وارد شد."}"""))
        val e = runCatching { api.reportLocation(LocationReport(35.7, 51.4, null, 1798000000, 1, start = false)) }
            .exceptionOrNull()!!.toAppError()
        assertTrue(e.sessionReplaced)
        assertEquals("حساب شما روی گوشی دیگری وارد شد.", e.message)
        assertEquals("فقط همان یک درخواست؛ هیچ auth/refresh", 1, server.requestCount)
        assertNull(store.accessToken); assertNull(store.refreshToken)
        assertEquals("حساب شما روی گوشی دیگری وارد شد.", store.lastClearReason)
    }

    /** سناریوی «تماس روی بار دو شماره‌ای» روی کد R8: دکمهٔ ۲ → POST call → Intent.ACTION_DIAL با tel: */
    @Test fun callSecondNumber_opensDialIntent() = runBlocking<Unit> {
        server.enqueue(ok("""{"cargo_id":1682937,"index":2,"phone":"09351234567","calls_left_today":7}"""))
        var intent: android.content.Intent? = null
        val calls = ir.ebjame.barvip.data.CallController(
            { id, index -> runCatching { api.call(id, ir.ebjame.barvip.data.CallRequest(index)) } },
            { phone -> intent = ir.ebjame.barvip.ui.dialIntent(phone) },
        )
        val out = calls.call(1682937, 2)
        val req = take()
        assertEquals("/app-api/v1/cargos/1682937/call", req.path)
        assertEquals(2, req.json().getInt("index"))
        assertEquals(android.content.Intent.ACTION_DIAL, intent!!.action)
        assertEquals("tel:09351234567", intent!!.data.toString())
        assertEquals(ir.ebjame.barvip.data.CallOutcome.Dialed(7), out)
    }

    /** پشتیبانی روی کد R8: ساخت گزارش، polling با since_id، ارسال پیام، فهرست */
    @Test fun support() = runBlocking<Unit> {
        val t = """{"id":17,"kind":"fraud","status":"open","cargo_id":1684907,"created_at":1798000000,
            "updated_at":1798000100,"waiting_reply":true,"messages":[{"id":120,"role":"user","text":"پول خواست","created_at":1798000000}]}"""
        server.enqueue(ok(t))
        val created = api.createTicket(ir.ebjame.barvip.data.NewTicketRequest("fraud", "قبل از بارگیری پول خواست", 1684907, 2))
        val r1 = take()
        assertEquals("/app-api/v1/support/tickets", r1.path)
        val b = r1.json()
        assertEquals("fraud", b.getString("kind")); assertEquals(1684907L, b.getLong("cargo_id")); assertEquals(2, b.getInt("phone_index"))
        assertFalse(b.has("phone"))
        assertEquals(17L, created.id); assertTrue(created.waitingReply)

        server.enqueue(ok("""{"id":17,"kind":"fraud","status":"answered","waiting_reply":false,
            "messages":[{"id":130,"role":"admin","text":"بررسی شد","created_at":1798000100}]}"""))
        val polled = api.ticket(17, 120)
        assertEquals("/app-api/v1/support/tickets/17?since_id=120", take().path)
        assertEquals("admin", polled.messages[0].role)

        server.enqueue(ok(t))
        api.sendSupportMessage(17, ir.ebjame.barvip.data.SupportTextRequest("ممنون"))
        val r3 = take()
        assertEquals("/app-api/v1/support/tickets/17/messages", r3.path)
        assertEquals("ممنون", r3.json().getString("text"))

        server.enqueue(ok("""{"last_reply_id":130,"items":[{"id":17,"kind":"fraud","status":"answered","last_reply_id":130,
            "last_message":{"id":130,"role":"admin","text":"بررسی شد"}}]}"""))
        val list = api.tickets()
        assertEquals("/app-api/v1/support/tickets", take().path)
        assertEquals(130L, list.lastReplyId); assertEquals("admin", list.items[0].lastMessage!!.role)

        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"ticket_closed","message":"این گفتگو بسته شده."}"""))
        val e = runCatching { api.sendSupportMessage(17, ir.ebjame.barvip.data.SupportTextRequest("x")) }.exceptionOrNull()!!.toAppError()
        assertEquals("ticket_closed", e.code)
    }

    @Test fun stop() = runBlocking<Unit> {
        server.enqueue(ok("""{"tracking_active":false}"""))
        val r = api.stopTracking()
        val req = take()
        assertEquals("POST", req.method); assertEquals("/app-api/v1/cargos/stop", req.path)
        assertFalse(r.trackingActive)
    }

    @Test fun plansAndPayment() = runBlocking<Unit> {
        server.enqueue(ok("""[{"id":"m1","title":"یک ماهه","days":30,"price_toman":200000,"description":null},
            {"id":"m3","title":"سه ماهه","days":90,"price_toman":550000,"description":"۷ روز هدیه"}]"""))
        val plans = api.plans()
        assertEquals(550000L, plans[1].priceToman); assertNull(plans[0].description)
        take()

        server.enqueue(ok("""{"payment_id":"p_94ynitdb","pay_url":"https://ebjame.ir/request/?amount=550000&id=1&pid=p_94ynitdb"}"""))
        val p = api.createPayment(PaymentRequest("m3"))
        val body = take().json()
        assertEquals("m3", body.getString("plan_id"))
        assertEquals("return_url باید همیشه فرستاده شود", "barvip://payment/result", body.getString("return_url"))
        assertEquals("p_94ynitdb", p.paymentId)
    }

    @Test fun referrals() = runBlocking<Unit> {
        server.enqueue(ok("""{"invite_link_bale":"https://ble.ir/ebjameBot?start=In1","invite_link_telegram":"",
            "invited_count":65,"total_profit":480000,"is_presenter":true,"first_charge_percent":50,"charge_percent":20,
            "items":[{"name":"علی ر.","charge":550000,"profit":110000}]}"""))
        val r = api.referrals()
        take()
        assertEquals("", r.inviteLinkTelegram); assertTrue(r.isPresenter)
        assertEquals(50, r.firstChargePercent); assertEquals(20, r.chargePercent)
        assertEquals(110000L, r.items[0].profit)
    }

    @Test fun news_listImageSignup() = runBlocking<Unit> {
        server.enqueue(ok("""{"last_id":8,"items":[
            {"id":8,"published_at":1798000000,"text":"نسخهٔ جدید","kind":"text","image_url":null,
             "button_text":"دانلود","button_url":"https://ebjame.ir/app/","signup_text":null,"signed_up":false},
            {"id":6,"published_at":1797000000,"text":"بیمه","kind":"photo","image_url":"news/6/image",
             "button_text":null,"button_url":null,"signup_text":"ثبت‌نام می‌کنم","signed_up":true}]}"""))
        val l = api.news(null, 20)
        assertEquals("/app-api/v1/news?limit=20", take().path)
        assertEquals(8L, l.lastId); assertEquals(2, l.items.size)
        assertEquals("https://ebjame.ir/app/", l.items[0].buttonUrl)
        assertEquals("news/6/image", l.items[1].imageUrl); assertTrue(l.items[1].signedUp)

        server.enqueue(ok("""{"last_id":null,"items":[]}"""))
        api.news(6, 20)
        assertEquals("/app-api/v1/news?before_id=6&limit=20", take().path)

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(okio.Buffer().write(jpeg)))
        val bytes = api.newsImage(6).use { it.bytes() }
        assertEquals("/app-api/v1/news/6/image", take().path)
        assertTrue(jpeg.contentEquals(bytes))

        server.enqueue(ok("""{"signed_up":true,"already":false,"message":"ثبت شد"}"""))
        val r = api.newsSignup(6)
        val req = take()
        assertEquals("POST", req.method); assertEquals("/app-api/v1/news/6/signup", req.path)
        assertTrue(r.signedUp); assertFalse(r.already); assertEquals("ثبت شد", r.message)
    }

    @Test fun destinations_getPutPlacesCargos() = runBlocking<Unit> {
        server.enqueue(ok("""{"max":3,"radius_options":[50,100,150],"items":[
            {"kind":"city","name":"مشهد","code":null,"lat":36.3,"lon":59.6,"radius_km":100},
            {"kind":"province","name":"استان فارس","code":"FRS","lat":null,"lon":null,"radius_km":null}]}"""))
        val d = api.destinations()
        assertEquals("/app-api/v1/destinations", take().path)
        assertEquals(2, d.items.size); assertEquals(100, d.items[0].radiusKm); assertEquals("FRS", d.items[1].code)

        server.enqueue(ok("""{"max":3,"radius_options":[50,100,150],"items":[]}"""))
        api.setDestinations(DestinationsUpdate(listOf(Destination("city", "قم", lat = 34.6, lon = 50.9, radiusKm = 50))))
        val put = take()
        assertEquals("PUT", put.method); assertEquals("/app-api/v1/destinations", put.path)
        val body = put.body.readUtf8()
        assertTrue(body, body.contains("\"radius_km\":50") && body.contains("\"kind\":\"city\""))

        server.enqueue(ok("""{"items":[{"kind":"province","code":"KHR","name":"استان خراسان رضوی","province":"خراسان رضوی","lat":null,"lon":null},
            {"kind":"city","code":null,"name":"مشهد","province":"خراسان رضوی","lat":36.3,"lon":59.6}]}"""))
        val p = api.places("مشهد")
        assertTrue(take().path!!.startsWith("/app-api/v1/places?q="))
        assertEquals("province", p.items[0].kind); assertEquals(59.6, p.items[1].lon!!, 0.001)

        server.enqueue(ok("""{"total":1,"all_total":5,"has_destinations":true,"dest_total":1,"subscription_active":true,"max_cargo_id":9,
            "items":[{"id":9,"created_at":1798000000,"dest_match":true}]}"""))
        val c = api.cargos(null, null, 100, true)
        assertEquals("/app-api/v1/cargos?radius=100&only_dest=true", take().path)
        assertTrue(c.hasDestinations); assertEquals(5, c.allTotal); assertTrue(c.items[0].destMatch)
    }

    @Test fun errorBodies() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"bot_blocked","message":"ربات را باز کنید"}"""))
        val e1 = runCatching { api.requestOtp(OtpRequest("0912")) }.exceptionOrNull()!!.toAppError()
        assertEquals("bot_blocked", e1.code); assertEquals("ربات را باز کنید", e1.message)

        server.enqueue(MockResponse().setResponseCode(404))           // سرویس خاموش: بدون بدنه
        val e2 = runCatching { api.vehicles() }.exceptionOrNull()!!.toAppError()
        assertTrue(e2.serviceUnavailable); assertEquals(MSG_UNAVAILABLE, e2.message)

        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(runCatching { api.plans() }.exceptionOrNull()!!.toAppError().serviceUnavailable)
    }
}

class VersionJsonR8Test {
    @Test fun decodesVersionJson() {
        val v = ir.ebjame.barvip.update.VersionJson.parse(
            """{"version_code":2,"version_name":"1.0.1","min_version_code":1,"url":"https://ebjame.ir/download/barvip.apk",
               "size_bytes":17832050,"sha256":"ab","cert_sha256":"cd","notes":"متن تغییرات"}""",
        )
        assertEquals(2, v.versionCode); assertEquals(1, v.minVersionCode)
        assertEquals("https://ebjame.ir/download/barvip.apk", v.url); assertEquals("متن تغییرات", v.notes)
    }
}

class TestTokenStore(access: String?, refresh: String?) : TokenStore {
    @Volatile override var accessToken: String? = access
        private set
    @Volatile override var refreshToken: String? = refresh
        private set
    override fun saveTokens(access: String, refresh: String) { accessToken = access; refreshToken = refresh }
    @Volatile var lastClearReason: String? = null
    override fun clear(reason: String?) { accessToken = null; refreshToken = null; lastClearReason = reason }
}
