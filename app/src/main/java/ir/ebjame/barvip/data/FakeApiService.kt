package ir.ebjame.barvip.data

import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * API ساختگی برای نسخهٔ نمایشی (flavor «demo»). بدون سرور کار می‌کند تا بتوان همهٔ
 * صفحه‌ها را روی گوشی امتحان کرد: با هر شماره و هر کد ۴ تا ۶ رقمی وارد می‌شوید و
 * بارهای فرضی در اطراف موقعیت واقعی شما ساخته می‌شوند. هر ۲ دقیقه یک بار تازه می‌آید.
 */
class FakeApiService : ApiService {

    private val now get() = System.currentTimeMillis() / 1000
    private var me = Me(
        chatId = 100200300, platform = "BLE", name = "رانندهٔ آزمایشی", phone = "09120000000",
        carTopic = null, carName = null,
        subscriptionExpiresAt = System.currentTimeMillis() / 1000 + 3 * 86400,
        subscriptionActive = true, trackingActive = false,
    )

    private val vehicleList = listOf(
        Vehicle(1, "وانت"), Vehicle(2, "نیسان"), Vehicle(3, "خاور"), Vehicle(4, "کامیون تک"),
        Vehicle(5, "کامیون جفت"), Vehicle(6, "تریلی"), Vehicle(7, "یخچال‌دار"), Vehicle(8, "کمپرسی"),
    )

    private data class FakeCargo(val c: Cargo, val lat: Double, val lon: Double, val phones: List<String>)
    private var callsLeft = 12
    private val cargos = mutableListOf<FakeCargo>()
    private var center: Pair<Double, Double>? = null
    private var nextId = 884200L
    private var stopped = true          // مثل سرور: فقط گزارش start=true بعد از توقف روشن می‌کند
    private var lastLat: Double? = null
    private var lastLon: Double? = null
    private var lastSpawn = 0L

    private val places = listOf(
        "تهران", "کرج", "قزوین", "قم", "اصفهان", "مشهد", "تبریز", "شیراز", "اهواز", "رشت",
        "ساری", "یزد", "کرمان", "اراک", "همدان", "زنجان", "سمنان", "بندرعباس", "کاشان", "ارومیه",
    )
    private val goods = listOf(
        "میوه", "سیمان", "آهن‌آلات", "مبلمان", "کاشی و سرامیک", "برنج", "لوازم خانگی", "چوب",
        "پوشاک", "مواد غذایی", "کود شیمیایی", "قطعات یدکی",
    )

    override suspend fun requestOtp(body: OtpRequest): OtpResponse {
        delay(600)
        return OtpResponse(sentVia = "bale", botUsername = "ebjameBot", expiresIn = 120, resendAfter = 30)
    }

    override suspend fun verifyOtp(body: VerifyRequest): TokenResponse {
        delay(500)
        me = me.copy(phone = body.phone)
        return TokenResponse("demo-access", "demo-refresh", 900, user = me)
    }

    override suspend fun logout(body: RefreshRequest) { delay(200) }

    override suspend fun me(): Me { delay(300); return me }

    override suspend fun vehicles(): List<Vehicle> { delay(300); return vehicleList }

    override suspend fun updateVehicle(body: VehicleUpdate): Me {
        delay(300)
        val v = vehicleList.first { it.topic == body.carTopic }
        me = me.copy(carTopic = v.topic, carName = v.name)
        cargos.clear(); center = null
        return me
    }

    override suspend fun reportLocation(body: LocationReport): LocationResponse {
        delay(400)
        if (body.start) stopped = false
        if (stopped) {
            me = me.copy(trackingActive = false)
            return LocationResponse(false, 0, 0, null, me.subscriptionActive, 60)
        }
        lastLat = body.lat; lastLon = body.lon
        ensureCargos(body.lat, body.lon)
        me = me.copy(trackingActive = true)
        val near = nearby(body.lat, body.lon)
        val since = body.sinceId ?: Long.MAX_VALUE
        val destHit = near.filter { destMatch(it.c) }
        return LocationResponse(
            hasDestinations = demoDest.isNotEmpty(),
            destCount = if (demoDest.isEmpty()) null else destHit.size,
            destNewCount = if (demoDest.isEmpty()) null else destHit.count { it.c.id > since },
            destMaxCargoId = destHit.maxOfOrNull { it.c.id },
            trackingActive = true,
            nearbyCount = near.size,
            newCount = near.count { it.c.id > since },
            maxCargoId = near.maxOfOrNull { it.c.id },
            subscriptionActive = me.subscriptionActive,
            nextReportAfter = 60,
            supportLastReplyId = supportTickets.flatMap { advance(it); it.msgs }
                .filter { it.role != "user" }.maxOfOrNull { it.id },
            newsLastId = demoNews.maxOfOrNull { it.id },
        )
    }

    override suspend fun cargos(lat: Double?, lon: Double?, radiusKm: Int?, onlyDest: Boolean?): CargoListResponse {
        delay(500)
        val la = lat ?: lastLat
        val lo = lon ?: lastLon
        if (la == null || lo == null) throw apiError(409, "no_location", "اول دریافت بار را شروع کنید تا لوکیشن شما ثبت شود.")
        val all = cargoList(la, lo, radiusKm ?: 100)
        val marked = all.items.map { it.copy(destMatch = destMatch(it)) }
        val has = demoDest.isNotEmpty()
        val destN = marked.count { it.destMatch }
        val shown = if (onlyDest == true && has) marked.filter { it.destMatch } else marked
        return all.copy(items = shown, total = shown.size, allTotal = marked.size, hasDestinations = has, destTotal = if (has) destN else null)
    }

    // ---- مقصد دلخواه (نمایشی: مقصد شهر با نام، استان با «استان») ----
    private var demoDest = listOf<Destination>()
    private val demoProvinces = mapOf("THR" to "تهران", "KHR" to "خراسان رضوی", "ESF" to "اصفهان", "FRS" to "فارس", "GLN" to "گیلان")
    private val provinceOfCity = mapOf("تهران" to "THR", "کرج" to "THR", "مشهد" to "KHR", "اصفهان" to "ESF", "کاشان" to "ESF", "شیراز" to "FRS", "رشت" to "GLN")
    private fun destMatch(c: Cargo) = demoDest.any { d ->
        if (d.kind == "province") provinceOfCity[c.toPlace] == d.code else c.toPlace == d.name
    }

    override suspend fun destinations(): DestinationList { delay(200); return DestinationList(items = demoDest) }

    override suspend fun setDestinations(body: DestinationsUpdate): DestinationList {
        delay(300)
        if (body.items.size > 3) throw apiError(400, "too_many", "حداکثر ۳ مقصد می‌شود انتخاب کرد.")
        demoDest = body.items.map { if (it.kind == "province") it.copy(name = "استان " + (demoProvinces[it.code] ?: "")) else it }
        return DestinationList(items = demoDest)
    }

    override suspend fun places(q: String?): PlaceList {
        delay(200)
        val n = q?.trim().orEmpty()
        val provs = if (n.isEmpty()) emptyList() else demoProvinces.filter { it.value.contains(n) }
            .map { Place("province", "استان " + it.value, code = it.key, province = it.value) }
        val cities = places.filter { n.isEmpty() || it.contains(n) }.take(15)
            .map { Place("city", it, province = demoProvinces[provinceOfCity[it]] ?: "", lat = 35.0, lon = 51.0) }
        return PlaceList(provs + cities)
    }

    private fun cargoList(lat: Double, lon: Double, radiusKm: Int): CargoListResponse {
        ensureCargos(lat, lon)
        val active = me.subscriptionExpiresAt > now
        val items = nearby(lat, lon, radiusKm.toDouble())
            .sortedByDescending { it.c.createdAt }
            .map { f ->
                f.c.copy(
                    distanceKm = distanceKm(lat, lon, f.lat, f.lon),
                )
            }
        return CargoListResponse(items, items.size, active, items.maxOfOrNull { it.id })
    }

    override suspend fun announcer(cargoId: Long): Announcer {
        delay(700)
        val f = cargos.firstOrNull { it.c.id == cargoId }
            ?: throw apiError(404, "cargo_not_found", "این بار دیگر موجود نیست.")
        val c = f.c
        if (c.verified) return Announcer(cargoId, true, emptyList())
        val levels = listOf("good" to 12, "unknown" to 35, "high" to 60, "severe" to 88)
        return Announcer(cargoId, false, f.phones.mapIndexed { i, _ ->
            val (level, pct) = levels[((cargoId + i) % levels.size).toInt()]
            AnnouncerPhone(
                index = i + 1,
                cargoCount = 3 + ((cargoId + i) % 40).toInt(),
                firstDate = "1405/08/24", lastDate = "1405/09/11", activeDays = 17,
                fraudReported = level == "severe", riskPercent = pct, riskLevel = level,
            )
        })
    }

    override suspend fun call(cargoId: Long, body: CallRequest): CallResponse {
        delay(500)
        val f = cargos.firstOrNull { it.c.id == cargoId }
            ?: throw apiError(404, "cargo_not_found", "این بار دیگر موجود نیست.")
        if (me.subscriptionExpiresAt <= now) throw apiError(403, "subscription_expired", "اشتراک شما تمام شده است. برای تماس، حساب را شارژ کنید.")
        if (f.phones.isEmpty()) throw apiError(404, "no_phone", "برای این بار شماره‌ای ثبت نشده.")
        if (body.index !in 1..f.phones.size) throw apiError(400, "invalid_index", "شمارهٔ انتخاب‌شده نامعتبر است.")
        if (callsLeft <= 0) throw apiError(429, "call_limit", "سقف تماس امروز پر شده است. برای افزایش سقف با پشتیبانی تماس بگیرید.")
        callsLeft--
        return CallResponse(cargoId, body.index, f.phones[body.index - 1], callsLeft)
    }

    private fun fakePhones(): List<String> =
        List(if (Random.nextInt(4) == 0) 2 else 1) { "0912" + Random.nextInt(1000000, 9999999) }

    override suspend fun stopTracking(): TrackingStatus {
        delay(200); stopped = true; me = me.copy(trackingActive = false); return TrackingStatus(false)
    }

    override suspend fun plans(store: String?): List<Plan> {
        delay(300)
        return listOf(
            Plan("m1", "یک ماهه", 30, 290_000, "۷ روز هدیه اگر در دورهٔ هدیه شارژ کنید", "demo_m1"),
            Plan("m3", "سه ماهه", 90, 790_000, "صرفه‌جویی ۸۰ هزار تومانی", "demo_m3"),
            Plan("w1", "یک هفته", 7, 90_000, null, "demo_w1"),
        )
    }

    // نسخهٔ نمایشی به بازار وصل نیست؛ این دو فقط برای کامل بودن رابط‌اند
    override suspend fun bazaarStart(body: StoreStartRequest) =
        StoreStartResponse("demo_${body.planId}", "demo-${Random.nextInt(100000)}")

    override suspend fun bazaarVerify(body: StoreVerifyRequest): StoreVerifyResponse {
        val days = plans(null).first { "demo_${it.id}" == body.sku }.days
        me = me.copy(subscriptionExpiresAt = maxOf(me.subscriptionExpiresAt, now) + days * 86400L, subscriptionActive = true)
        return StoreVerifyResponse(subscriptionExpiresAt = me.subscriptionExpiresAt, daysAdded = days)
    }

    override suspend fun createPayment(body: PaymentRequest): PaymentResponse {
        delay(500)
        val days = plans(null).first { it.id == body.planId }.days
        val base = maxOf(me.subscriptionExpiresAt, now)
        me = me.copy(subscriptionExpiresAt = base + days * 86400L, subscriptionActive = true)
        // در نسخهٔ نمایشی درگاهی نیست: مستقیم «پرداخت موفق» برمی‌گردد
        return PaymentResponse("demo-${Random.nextInt(100000)}", "barvip://payment/result?status=ok")
    }

    // ---- پشتیبانی ساختگی: دستیار ~۶ ثانیه بعد، «پشتیبان» برای گزارش ~۲۰ ثانیه بعد جواب می‌دهد ----
    private class FakeTicket(
        val id: Long, val kind: String, val cargoId: Long?, val createdAt: Long,
        var status: String, val msgs: MutableList<SupportMessage>, var pendingSince: Long?,
    )
    private val supportTickets = mutableListOf<FakeTicket>()
    private var nextMsgId = 100L

    private fun advance(t: FakeTicket) {
        val since = t.pendingSince ?: return
        val n = now
        if (n - since >= 6 && t.msgs.lastOrNull()?.role == "user") {
            val q = t.msgs.last().text
            t.msgs += SupportMessage(nextMsgId++, "ai",
                if (t.kind == "fraud") "گزارش شما ثبت شد و برای بررسی به پشتیبانی فرستاده شد. تا روشن شدن موضوع، قبل از بارگیری هیچ پولی واریز نکنید."
                else if (q.contains("بار")) "برای گرفتن بار، در صفحهٔ اصلی «شروع دریافت بار» را بزنید. بارهای ۱۰۰ کیلومتری شما خودکار نمایش داده می‌شوند و با «تماس» با صاحب بار حرف بزنید."
                else "سلام. پیامتان رسید. اگر جواب کامل نبود، بنویسید تا پیام به پشتیبان برسد.",
                n)
            t.status = if (t.kind == "fraud") "open" else "ai"
            if (t.kind != "fraud") t.pendingSince = null
        }
        if (t.kind == "fraud" && t.status == "open" && n - since >= 20) {
            t.msgs += SupportMessage(nextMsgId++, "admin", "سلام، گزارش شما بررسی شد و شمارهٔ این اعلام‌کننده علامت‌گذاری شد. ممنون از گزارشتان.", n)
            t.status = "answered"; t.pendingSince = null
        }
    }

    private fun FakeTicket.out(sinceId: Long? = null) = SupportTicket(
        id, kind, status, cargoId, createdAt, msgs.lastOrNull()?.createdAt ?: createdAt,
        waitingReply = msgs.lastOrNull()?.role == "user",
        messages = msgs.filter { sinceId == null || it.id > sinceId }.toList(),
    )

    override suspend fun createTicket(body: NewTicketRequest): SupportTicket {
        delay(500)
        val text = body.text.trim()
        if (text.isEmpty() || text.length > 1000) throw apiError(400, "invalid_text", "متن پیام باید بین ۱ و ۱۰۰۰ حرف باشد.")
        if (body.kind == "fraud") {
            val f = cargos.firstOrNull { it.c.id == body.cargoId }
                ?: throw apiError(404, "cargo_not_found", "این بار دیگر موجود نیست.")
            if ((body.phoneIndex ?: 1) !in 1..maxOf(1, f.phones.size)) throw apiError(400, "invalid_index", "شمارهٔ انتخاب‌شده نامعتبر است.")
            // گزارش تکراری همان بار: به همان گفتگو اضافه می‌شود
            supportTickets.firstOrNull { it.kind == "fraud" && it.cargoId == body.cargoId && it.status != "closed" }?.let { t ->
                t.msgs += SupportMessage(nextMsgId++, "user", text, now); t.pendingSince = now; t.status = "open"
                return t.out()
            }
        }
        val t = FakeTicket(17L + supportTickets.size, body.kind, body.cargoId, now, if (body.kind == "fraud") "open" else "ai",
            mutableListOf(SupportMessage(nextMsgId++, "user", text, now)), now)
        supportTickets.add(0, t)
        return t.out()
    }

    override suspend fun ticket(id: Long, sinceId: Long?): SupportTicket {
        delay(250)
        val t = supportTickets.firstOrNull { it.id == id } ?: throw apiError(404, "ticket_not_found", "گفتگو پیدا نشد.")
        advance(t)
        return t.out(sinceId)
    }

    override suspend fun sendSupportMessage(id: Long, body: SupportTextRequest): SupportTicket {
        delay(400)
        val t = supportTickets.firstOrNull { it.id == id } ?: throw apiError(404, "ticket_not_found", "گفتگو پیدا نشد.")
        if (t.status == "closed") throw apiError(409, "ticket_closed", "این گفتگو بسته شده است.")
        if (body.text.isBlank() || body.text.length > 1000) throw apiError(400, "invalid_text", "متن پیام باید بین ۱ و ۱۰۰۰ حرف باشد.")
        t.msgs += SupportMessage(nextMsgId++, "user", body.text.trim(), now); t.pendingSince = now
        return t.out()
    }

    override suspend fun tickets(): SupportTicketList {
        delay(300)
        supportTickets.forEach { advance(it) }
        val items = supportTickets.map { t ->
            val last = t.msgs.last()
            SupportTicketSummary(t.id, t.kind, t.status, t.cargoId, t.createdAt, last.createdAt,
                waitingReply = last.role == "user",
                lastReplyId = t.msgs.filter { it.role != "user" }.maxOfOrNull { it.id },
                lastMessage = SupportLastMessage(last.id, last.role, last.text.take(100)))
        }
        return SupportTicketList(items.mapNotNull { it.lastReplyId }.maxOrNull(), items)
    }

    private val demoNews = listOf(
        NewsItem(2, now - 3600, "📢 نسخهٔ جدید اپ آمد: حالا اخبار و اطلاعیه‌ها را همین‌جا می‌بینید.",
            buttonText = "📥 دانلود نسخهٔ جدید", buttonUrl = "https://ebjame.ir/app/"),
        NewsItem(1, now - 86400 * 2, "بیمهٔ تکمیلی رانندگان با تخفیف ویژه؛ اگر علاقه‌مندید ثبت‌نام کنید.",
            signupText = "✋ ثبت‌نام می‌کنم"),
    )
    private val demoSignups = HashSet<Long>()

    override suspend fun news(beforeId: Long?, limit: Int?): NewsList {
        delay(300)
        val items = demoNews.filter { beforeId == null || it.id < beforeId }
            .map { it.copy(signedUp = it.id in demoSignups) }
        return NewsList(lastId = if (beforeId == null) items.maxOfOrNull { it.id } else null, items = items)
    }

    override suspend fun newsImage(id: Long): okhttp3.ResponseBody =
        throw apiError(404, "image_not_found", "عکس این اطلاعیه پیدا نشد.")

    override suspend fun newsSignup(id: Long): NewsSignupResponse {
        delay(300)
        val added = demoSignups.add(id)
        return NewsSignupResponse(true, !added, if (added) "ثبت‌نام شما انجام شد. (نسخهٔ نمایشی)" else "قبلاً ثبت‌نام کرده‌اید.")
    }

    override suspend fun referrals(): Referrals {
        delay(300)
        return Referrals(
            inviteLinkTelegram = "https://ebjame.ir/?demo-invite-telegram",
            inviteLinkBale = "https://ebjame.ir/?demo-invite-bale",
            invitedCount = 3, totalProfit = 174_000,
            isPresenter = false, firstChargePercent = 20, chargePercent = 20,
            items = listOf(
                ReferralItem("حسین م.", 580_000, 116_000),
                ReferralItem("رضا ک.", 290_000, 58_000),
                ReferralItem("مهدی ا.", 0, 0),
            ),
        )
    }

    private fun apiError(code: Int, error: String, message: String) = retrofit2.HttpException(
        retrofit2.Response.error<Any>(
            code,
            """{"error":"$error","message":"$message"}"""
                .toResponseBody("application/json; charset=utf-8".toMediaType()),
        )
    )

    // ---- ساخت بارهای فرضی ----

    private fun ensureCargos(lat: Double, lon: Double) {
        val c = center
        if (c == null || distanceKm(c.first, c.second, lat, lon) > 50) {
            center = lat to lon
            cargos.clear()
            repeat(Random.nextInt(8, 15)) { spawn(lat, lon, ageSec = Random.nextLong(120, 3 * 3600L)) }
            lastSpawn = now
        }
        if (now - lastSpawn >= 120) { spawn(lat, lon, ageSec = 5); lastSpawn = now }
        cargos.removeAll { now - it.c.createdAt > 3 * 3600 }   // همان قاعدهٔ ۳ ساعت اخیر
    }

    private fun spawn(lat: Double, lon: Double, ageSec: Long) {
        val distKm = Random.nextDouble(2.0, 95.0)
        val angle = Random.nextDouble(0.0, 2 * PI)
        val dLat = distKm / 111.0 * cos(angle)
        val dLon = distKm / (111.0 * cos(lat * PI / 180)) * sin(angle)
        val from = places.random()
        val to = places.filter { it != from }.random()
        val good = goods.random()
        val phones = fakePhones()
        cargos += FakeCargo(
            Cargo(
                id = nextId++,
                fromPlace = "حوالی $from",
                toPlace = to,
                fromLat = lat + dLat, fromLon = lon + dLon,
                carName = me.carName,
                weight = "${Random.nextInt(1, 25)} تن",
                fare = "${Random.nextInt(4, 60)} میلیون تومان",
                phoneCount = phones.size,
                description = "بار $good، بارگیری ${listOf("امروز", "فردا صبح", "فوری").random()}",
                verified = Random.nextBoolean(),
                createdAt = now - ageSec,
            ),
            lat + dLat, lon + dLon, phones,
        )
    }

    private fun nearby(lat: Double, lon: Double, radiusKm: Double = 100.0) =
        cargos.filter { distanceKm(lat, lon, it.lat, it.lon) <= radiusKm }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = (lat2 - lat1) * PI / 180
        val dLon = (lon2 - lon1) * PI / 180
        val a = sin(dLat / 2).pow(2) + cos(lat1 * PI / 180) * cos(lat2 * PI / 180) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
