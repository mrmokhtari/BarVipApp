package ir.ebjame.barvip.billing

import ir.ebjame.barvip.data.AppError
import ir.ebjame.barvip.data.StoreStartRequest
import ir.ebjame.barvip.data.StoreStartResponse
import ir.ebjame.barvip.data.StoreVerifyRequest
import ir.ebjame.barvip.data.StoreVerifyResponse
import ir.ebjame.barvip.data.toAppError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * پرداخت از طریق فروشگاه (کافه بازار). کد این فایل به کتابخانهٔ فروشگاه وابسته نیست؛
 * اتصال واقعی به بازار در src/bazaar (BazaarClient) است و آزمون‌ها یک StoreClient ساختگی می‌دهند.
 *
 * ترتیب (docs/BAZAAR-BILLING-SPEC.md):
 *  ۱. POST payments/bazaar/start → sku و payload (سرور سفارش را به حساب گره می‌زند)
 *  ۲. خرید در بازار با همان sku و payload
 *  ۳. POST payments/bazaar/verify → سرور توکن را از Developer API بازار استعلام و حساب را شارژ می‌کند
 *  ۴. فقط بعد از ۲۰۰ سرور، مصرف (consume) در بازار
 * اگر اپ بین ۲ و ۴ بسته شد، recover() خریدهای مصرف‌نشده را دوباره به سرور می‌دهد (سرور idempotent است).
 */
data class StorePurchase(
    val sku: String,
    val purchaseToken: String,
    val payload: String,
    val orderId: String?,
)

sealed interface StoreResult {
    data class Purchased(val purchase: StorePurchase) : StoreResult
    data object Canceled : StoreResult
    data class Failed(val message: String) : StoreResult
}

/** رابط کوچک روی کتابخانهٔ فروشگاه (Poolakey). پیاده‌سازی باید خودش وصل و قطع شود. */
interface StoreClient {
    /** null یعنی آماده است؛ وگرنه پیام فارسی برای کاربر (مثلاً «بازار نصب نیست»). */
    suspend fun unavailableReason(): String?
    suspend fun purchase(sku: String, payload: String): StoreResult
    /** خریدهای مصرف‌نشدهٔ همین برنامه در حساب بازار گوشی. */
    suspend fun unconsumed(): List<StorePurchase>
    suspend fun consume(purchaseToken: String): Boolean
}

/** فراخوانی‌های سرور که این جریان لازم دارد (Repository آن‌ها را می‌دهد). */
interface StoreBackend {
    suspend fun start(body: StoreStartRequest): Result<StoreStartResponse>
    suspend fun verify(body: StoreVerifyRequest): Result<StoreVerifyResponse>
}

sealed interface CheckoutResult {
    /** اشتراک شارژ شد؛ appliedToMe=false یعنی خرید برای حساب دیگری (payload حساب دیگر) ثبت شد. */
    data class Applied(val expiresAt: Long?, val appliedToMe: Boolean) : CheckoutResult
    data object Canceled : CheckoutResult
    /** خرید در بازار انجام شد ولی تأیید سرور هنوز نرسید؛ بعداً خودکار دوباره امتحان می‌شود. */
    data object VerifyPending : CheckoutResult
    data class Failed(val message: String) : CheckoutResult
}

class StoreCheckout(
    private val client: StoreClient,
    private val backend: StoreBackend,
) {
    private val lock = Mutex()

    suspend fun buy(planId: String): CheckoutResult = lock.withLock {
        client.unavailableReason()?.let { return CheckoutResult.Failed(it) }
        // خرید مصرف‌نشدهٔ قبلی مانع خرید دوبارهٔ همان محصول در بازار است؛ اول آن را تمام کن
        recoverLocked()

        val order = backend.start(StoreStartRequest(planId)).getOrElse {
            return CheckoutResult.Failed(it.toAppError().message)
        }
        return when (val r = client.purchase(order.sku, order.payload)) {
            StoreResult.Canceled -> CheckoutResult.Canceled
            is StoreResult.Failed -> CheckoutResult.Failed(r.message)
            is StoreResult.Purchased -> verifyAndConsume(r.purchase, interactive = true)
        }
    }

    /** خریدهای مصرف‌نشده را تمام می‌کند؛ تعداد شارژهای موفق. خطاها بی‌صدا (دفعهٔ بعد دوباره). */
    suspend fun recover(): Int = lock.withLock {
        if (client.unavailableReason() != null) return 0
        recoverLocked()
    }

    private suspend fun recoverLocked(): Int {
        val list = runCatching { client.unconsumed() }.getOrDefault(emptyList())
        return list.count { verifyAndConsume(it, interactive = false) is CheckoutResult.Applied }
    }

    private suspend fun verifyAndConsume(p: StorePurchase, interactive: Boolean): CheckoutResult {
        val res = backend.verify(StoreVerifyRequest(p.sku, p.purchaseToken, p.payload, p.orderId))
        res.onSuccess { v ->
            // سرور شارژ را ثبت کرده (یا قبلاً ثبت کرده بود): حالا مصرف. اگر مصرف نشد، recover بعدی
            // دوباره verify می‌زند و سرور already_applied برمی‌گرداند؛ شارژ دوبار انجام نمی‌شود.
            client.consume(p.purchaseToken)
            return CheckoutResult.Applied(v.subscriptionExpiresAt, v.appliedToMe)
        }
        val err = res.exceptionOrNull()!!.toAppError()
        return if (isRetryable(err)) CheckoutResult.VerifyPending
        else CheckoutResult.Failed(if (interactive) failMessage(err) else err.message)
    }

    companion object {
        /** شبکه، سرور یا بازار در دسترس نبود: خرید نگه داشته می‌شود. */
        fun isRetryable(e: AppError): Boolean =
            e.httpStatus == null || e.serviceUnavailable || e.code == "store_unreachable" ||
                (e.httpStatus >= 500) || e.httpStatus == 429

        private fun failMessage(e: AppError) =
            "${e.message}\nاگر مبلغ از حساب بازار شما کم شده، از «پشتیبانی» پیگیری کنید."
    }
}
