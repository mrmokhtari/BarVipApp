package ir.ebjame.barvip.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---- قرارداد داده با API اپ (docs/APP-DEVELOPER-NOTES.md) ----
// نام فیلدها snake_case است و دقیقاً با یادداشت سرور یکی است.

@Serializable
data class OtpRequest(val phone: String)

@Serializable
data class OtpResponse(
    @SerialName("sent_via") val sentVia: String,          // "bale" | "telegram" | "sms"
    @SerialName("bot_username") val botUsername: String? = null,
    /** شماره هنوز حساب ندارد؛ با verify موفق حساب «فقط اپ» ساخته می‌شود (فقط با sent_via=sms). */
    @SerialName("is_new") val isNew: Boolean = false,
    @SerialName("expires_in") val expiresIn: Int = 120,
    @SerialName("resend_after") val resendAfter: Int = 60,
)

@Serializable
data class VerifyRequest(
    val phone: String,
    val code: String,
    @SerialName("device_name") val deviceName: String? = null,
    /** اجباری: Settings.Secure.ANDROID_ID (هر حساب فقط روی یک گوشی). */
    @SerialName("device_id") val deviceId: String,
)

@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Int,
    /** حساب همین الان ساخته شد (ثبت‌نام با پیامک). */
    @SerialName("is_new") val isNew: Boolean = false,
    /** روزهای اشتراک هدیهٔ ثبت‌نام (شمارهٔ تازه ۳، شمارهٔ قبلاً ثبت‌شده در ربات ۰). */
    @SerialName("gift_days") val giftDays: Int = 0,
    val user: Me? = null,
)

@Serializable
data class Me(
    @SerialName("chat_id") val chatId: Long,
    val platform: String,                                   // TEL | BLE | APP (ثبت‌نام با پیامک، بدون ربات)
    val name: String? = null,
    val phone: String? = null,
    @SerialName("car_topic") val carTopic: Int? = null,
    @SerialName("car_name") val carName: String? = null,
    @SerialName("subscription_expires_at") val subscriptionExpiresAt: Long = 0,   // Unix (ثانیه)
    @SerialName("subscription_active") val subscriptionActive: Boolean = false,
    @SerialName("tracking_active") val trackingActive: Boolean = false,
)

@Serializable
data class Vehicle(
    val topic: Int,
    val name: String,
)

@Serializable
data class VehicleUpdate(@SerialName("car_topic") val carTopic: Int)

@Serializable
data class LocationReport(
    val lat: Double,
    val lon: Double,
    val accuracy: Float? = null,
    @SerialName("recorded_at") val recordedAt: Long,        // Unix (ثانیه)
    @SerialName("since_id") val sinceId: Long? = null,      // آخرین max_cargo_id دیده‌شده
    /** true فقط برای گزارش دکمهٔ «شروع»؛ گزارش‌های خودکار false (توقف ربات/اپ را دور نمی‌زنند). */
    val start: Boolean = false,
)

@Serializable
data class LocationResponse(
    @SerialName("tracking_active") val trackingActive: Boolean,
    @SerialName("nearby_count") val nearbyCount: Int,
    @SerialName("new_count") val newCount: Int = 0,
    @SerialName("max_cargo_id") val maxCargoId: Long? = null,
    @SerialName("subscription_active") val subscriptionActive: Boolean = true,
    @SerialName("next_report_after") val nextReportAfter: Int? = null,   // ثانیه؛ نیامد → ۶۰
    /** بزرگ‌ترین id پیام ai یا admin پشتیبانی؛ null یعنی هنوز پاسخی نیامده */
    @SerialName("support_last_reply_id") val supportLastReplyId: Long? = null,
    /** بزرگ‌ترین id اطلاعیهٔ قابل‌دیدن برای این راننده؛ null یعنی هیچ اطلاعیه‌ای نیست */
    @SerialName("news_last_id") val newsLastId: Long? = null,
    /** مقصد دلخواه دارد؛ آن‌وقت اعلان بار تازه با dest_new_count است */
    @SerialName("has_destinations") val hasDestinations: Boolean = false,
    @SerialName("dest_count") val destCount: Int? = null,
    @SerialName("dest_new_count") val destNewCount: Int? = null,
    @SerialName("dest_max_cargo_id") val destMaxCargoId: Long? = null,
)

@Serializable
data class Cargo(
    // همیشه پر
    val id: Long,
    @SerialName("created_at") val createdAt: Long,          // Unix (ثانیه)
    @SerialName("distance_km") val distanceKm: Double = 0.0,
    @SerialName("from_lat") val fromLat: Double = 0.0,
    @SerialName("from_lon") val fromLon: Double = 0.0,
    val verified: Boolean = false,
    // ممکن است null باشند
    @SerialName("from_place") val fromPlace: String? = null,
    @SerialName("to_place") val toPlace: String? = null,
    @SerialName("car_name") val carName: String? = null,
    val weight: String? = null,
    val fare: String? = null,
    val description: String? = null,                        // سرور شماره‌ها را با *** پوشانده
    /** تعداد شماره‌های بار (۰، ۱ یا بیشتر). خود شماره فقط با POST cargos/{id}/call گرفته می‌شود. */
    @SerialName("phone_count") val phoneCount: Int = 0,
    /** مقصد این بار در یکی از مقصدهای دلخواه راننده است */
    @SerialName("dest_match") val destMatch: Boolean = false,
)

@Serializable
data class CallRequest(val index: Int)

/** پاسخ POST cargos/{id}/call: شماره فقط برای باز کردن شماره‌گیر؛ ذخیره، کش یا نمایش داده نمی‌شود. */
@Serializable
data class CallResponse(
    @SerialName("cargo_id") val cargoId: Long,
    val index: Int = 1,
    val phone: String,
    @SerialName("calls_left_today") val callsLeftToday: Int? = null,   // null یعنی بدون سقف
)

@Serializable
data class CargoListResponse(
    val items: List<Cargo>,
    val total: Int,
    @SerialName("subscription_active") val subscriptionActive: Boolean,
    @SerialName("max_cargo_id") val maxCargoId: Long? = null,
    /** همهٔ بارهای اطراف (total در only_dest=true فقط بارهای به مقصد است) */
    @SerialName("all_total") val allTotal: Int? = null,
    @SerialName("has_destinations") val hasDestinations: Boolean = false,
    @SerialName("dest_total") val destTotal: Int? = null,
)

// ---- مقصد دلخواه (بخش ۸٫۷) ----

/** kind: city (lat/lon/radius_km) | province (code) */
@Serializable
data class Destination(
    val kind: String,
    val name: String,
    val code: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    @SerialName("radius_km") val radiusKm: Int? = null,
)

@Serializable
data class DestinationList(
    val max: Int = 3,
    @SerialName("radius_options") val radiusOptions: List<Int> = listOf(50, 100, 150),
    val items: List<Destination> = emptyList(),
)

@Serializable
data class DestinationsUpdate(val items: List<Destination>)

/** نتیجهٔ جست‌وجوی GET places */
@Serializable
data class Place(
    val kind: String,
    val name: String,
    val code: String? = null,
    val province: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
)

@Serializable
data class PlaceList(val items: List<Place> = emptyList())

@Serializable
data class TrackingStatus(@SerialName("tracking_active") val trackingActive: Boolean)

@Serializable
data class Plan(
    val id: String,
    val title: String,
    val days: Int,
    @SerialName("price_toman") val priceToman: Long,
    val description: String? = null,
    /** شناسهٔ محصول همین پلن در کافه بازار؛ فقط با GET plans?store=bazaar. */
    @SerialName("bazaar_sku") val bazaarSku: String? = null,
)

// ---- پرداخت کافه بازار (docs/BAZAAR-BILLING-SPEC.md) ----
@Serializable
data class StoreStartRequest(@SerialName("plan_id") val planId: String)

@Serializable
data class StoreStartResponse(val sku: String, val payload: String)

@Serializable
data class StoreVerifyRequest(
    val sku: String,
    @SerialName("purchase_token") val purchaseToken: String,
    val payload: String,
    @SerialName("order_id") val orderId: String? = null,
)

@Serializable
data class StoreVerifyResponse(
    val status: String = "ok",
    @SerialName("already_applied") val alreadyApplied: Boolean = false,
    @SerialName("applied_to_me") val appliedToMe: Boolean = true,
    @SerialName("subscription_expires_at") val subscriptionExpiresAt: Long? = null,
    @SerialName("days_added") val daysAdded: Int? = null,
)

@Serializable
data class PaymentRequest(
    @SerialName("plan_id") val planId: String,
    @SerialName("return_url") val returnUrl: String = "barvip://payment/result",
)

@Serializable
data class PaymentResponse(
    @SerialName("payment_id") val paymentId: String,
    @SerialName("pay_url") val payUrl: String,
)

@Serializable
data class Referrals(
    @SerialName("invite_link_telegram") val inviteLinkTelegram: String? = null,
    @SerialName("invite_link_bale") val inviteLinkBale: String? = null,
    @SerialName("invited_count") val invitedCount: Int = 0,
    @SerialName("is_presenter") val isPresenter: Boolean = false,
    @SerialName("first_charge_percent") val firstChargePercent: Int? = null,
    @SerialName("charge_percent") val chargePercent: Int? = null,
    @SerialName("total_profit") val totalProfit: Long = 0,
    val items: List<ReferralItem> = emptyList(),
)

@Serializable
data class ReferralItem(
    val name: String? = null,
    val charge: Long = 0,
    val profit: Long = 0,
)

/** GET cargos/{id}/announcer: سابقهٔ اعلام‌کنندهٔ بار نامشخص */
@Serializable
data class Announcer(
    @SerialName("cargo_id") val cargoId: Long,
    val verified: Boolean = false,
    val phones: List<AnnouncerPhone> = emptyList(),
)

@Serializable
data class AnnouncerPhone(
    /** همان شمارهٔ دکمهٔ تماس («شمارهٔ ۱ اعلام‌کننده»)؛ خود شماره نمی‌آید. */
    val index: Int = 1,
    @SerialName("cargo_count") val cargoCount: Int = 0,
    @SerialName("first_date") val firstDate: String? = null,  // شمسی، رشته
    @SerialName("last_date") val lastDate: String? = null,
    @SerialName("active_days") val activeDays: Int? = null,
    @SerialName("fraud_reported") val fraudReported: Boolean = false,
    @SerialName("risk_percent") val riskPercent: Int? = null,
    @SerialName("risk_level") val riskLevel: String? = null, // good | unknown | high | severe
)

// ---- پشتیبانی و گزارش کلاهبرداری (بخش ۸٫۵) ----

/** POST support/tickets. برای fraud: cargo_id اجباری، phone_index از ۱. خود شماره هرگز فرستاده نمی‌شود. */
@Serializable
data class NewTicketRequest(
    val kind: String,                                        // question | fraud
    val text: String,
    @SerialName("cargo_id") val cargoId: Long? = null,
    @SerialName("phone_index") val phoneIndex: Int? = null,
)

@Serializable
data class SupportTextRequest(val text: String)

@Serializable
data class SupportMessage(
    val id: Long,
    val role: String,                                        // user | ai | admin
    val text: String = "",
    @SerialName("created_at") val createdAt: Long = 0,
)

/** GET support/tickets/{id} (و پاسخ ساخت گفتگو و ارسال پیام) */
@Serializable
data class SupportTicket(
    val id: Long,
    val kind: String = "question",
    val status: String = "ai",                               // ai | open | answered | closed
    @SerialName("cargo_id") val cargoId: Long? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("waiting_reply") val waitingReply: Boolean = false,
    val messages: List<SupportMessage> = emptyList(),
)

@Serializable
data class SupportLastMessage(
    val id: Long,
    val role: String,
    val text: String = "",
)

@Serializable
data class SupportTicketSummary(
    val id: Long,
    val kind: String = "question",
    val status: String = "ai",
    @SerialName("cargo_id") val cargoId: Long? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("waiting_reply") val waitingReply: Boolean = false,
    @SerialName("last_reply_id") val lastReplyId: Long? = null,
    @SerialName("last_message") val lastMessage: SupportLastMessage? = null,
)

/** GET support/tickets: حداکثر ۳۰ گفتگو، جدیدترین اول */
@Serializable
data class SupportTicketList(
    @SerialName("last_reply_id") val lastReplyId: Long? = null,
    val items: List<SupportTicketSummary> = emptyList(),
)

/** GET news: جدیدترین اول؛ صفحهٔ بعد با before_id = کوچک‌ترین id */
@Serializable
data class NewsList(
    /** فقط در صفحهٔ اول: بزرگ‌ترین id (مبنای «جدید» و اعلان) */
    @SerialName("last_id") val lastId: Long? = null,
    val items: List<NewsItem> = emptyList(),
)

@Serializable
data class NewsItem(
    val id: Long,
    @SerialName("published_at") val publishedAt: Long,     // Unix (ثانیه)
    val text: String = "",
    /** text | photo | video | document؛ ویدیو و فایل فقط در ربات است */
    val kind: String = "text",
    /** مسیر نسبی عکس (news/{id}/image)؛ null یعنی عکس ندارد */
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("button_text") val buttonText: String? = null,
    @SerialName("button_url") val buttonUrl: String? = null,
    /** عنوان دکمهٔ «ثبت‌نام»؛ null یعنی ثبت‌نام ندارد */
    @SerialName("signup_text") val signupText: String? = null,
    @SerialName("signed_up") val signedUp: Boolean = false,
)

@Serializable
data class NewsSignupResponse(
    @SerialName("signed_up") val signedUp: Boolean = true,
    val already: Boolean = false,
    val message: String? = null,
)

@Serializable
data class ApiError(
    val error: String,
    val message: String? = null,
)
