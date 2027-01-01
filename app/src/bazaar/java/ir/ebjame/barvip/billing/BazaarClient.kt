package ir.ebjame.barvip.billing

import androidx.activity.ComponentActivity
import ir.cafebazaar.poolakey.Connection
import ir.cafebazaar.poolakey.Payment
import ir.cafebazaar.poolakey.config.PaymentConfiguration
import ir.cafebazaar.poolakey.config.SecurityCheck
import ir.cafebazaar.poolakey.entity.PurchaseInfo
import ir.cafebazaar.poolakey.entity.PurchaseState
import ir.cafebazaar.poolakey.exception.BazaarNotFoundException
import ir.cafebazaar.poolakey.exception.BazaarNotSupportedException
import ir.cafebazaar.poolakey.exception.IAPNotSupportedException
import ir.cafebazaar.poolakey.request.PurchaseRequest
import ir.ebjame.barvip.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * اتصال به پرداخت درون‌برنامه‌ای کافه بازار با Poolakey. هر کار یک اتصال کوتاه است:
 * وصل → کار → قطع. همهٔ فراخوانی‌های Poolakey روی رشتهٔ اصلی انجام می‌شود.
 *
 * بررسی امضای خرید روی گوشی: مرجع اصلی سرور است (Developer API بازار)، پس اگر کلید RSA
 * در GitHub Secrets نباشد SecurityCheck.Disable استفاده می‌شود (مستندات Poolakey همین را
 * برای حالت تأیید سروری مجاز می‌داند). اگر کلید باشد، بررسی محلی هم روشن است.
 */
class BazaarClient(private val activity: ComponentActivity) : StoreClient {

    private val payment by lazy {
        val key = BuildConfig.BAZAAR_RSA_KEY
        val check = if (key.isBlank()) SecurityCheck.Disable else SecurityCheck.Enable(rsaPublicKey = key)
        Payment(activity.applicationContext, PaymentConfiguration(localSecurityCheck = check, shouldSupportSubscription = false))
    }

    /** وصل می‌شود، block را اجرا می‌کند و همیشه قطع می‌کند. */
    private suspend fun <T> connected(block: suspend () -> T): Result<T> = withContext(Dispatchers.Main) {
        val ready = CompletableDeferred<Throwable?>()
        var conn: Connection? = null
        try {
            conn = payment.connect {
                connectionSucceed { ready.complete(null) }
                connectionFailed { ready.complete(it) }
                disconnected { ready.complete(IllegalStateException("disconnected")) }
            }
            val err = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { ready.await() }
                ?: return@withContext Result.failure(IllegalStateException(MSG_TIMEOUT))
            if (err != null) Result.failure(err) else Result.success(block())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    override suspend fun unavailableReason(): String? =
        connected { }.exceptionOrNull()?.let(::messageFor)

    override suspend fun purchase(sku: String, payload: String): StoreResult =
        connected {
            val done = CompletableDeferred<StoreResult>()
            payment.purchaseProduct(activity.activityResultRegistry, PurchaseRequest(productId = sku, payload = payload)) {
                purchaseFlowBegan { }
                failedToBeginFlow { done.complete(StoreResult.Failed(messageFor(it))) }
                purchaseSucceed { done.complete(StoreResult.Purchased(it.toStore())) }
                purchaseCanceled { done.complete(StoreResult.Canceled) }
                purchaseFailed { done.complete(StoreResult.Failed(messageFor(it))) }
            }
            done.await()
        }.getOrElse { StoreResult.Failed(messageFor(it)) }

    override suspend fun unconsumed(): List<StorePurchase> =
        connected {
            val done = CompletableDeferred<List<StorePurchase>>()
            payment.getPurchasedProducts {
                querySucceed { list ->
                    done.complete(list.filter { it.purchaseState == PurchaseState.PURCHASED }.map { it.toStore() })
                }
                queryFailed { done.complete(emptyList()) }
            }
            withTimeoutOrNull(QUERY_TIMEOUT_MS) { done.await() } ?: emptyList()
        }.getOrDefault(emptyList())

    override suspend fun consume(purchaseToken: String): Boolean =
        connected {
            val done = CompletableDeferred<Boolean>()
            payment.consumeProduct(purchaseToken) {
                consumeSucceed { done.complete(true) }
                consumeFailed { done.complete(false) }
            }
            withTimeoutOrNull(QUERY_TIMEOUT_MS) { done.await() } ?: false
        }.getOrDefault(false)

    private fun PurchaseInfo.toStore() = StorePurchase(
        sku = productId,
        purchaseToken = purchaseToken,
        payload = payload,
        orderId = orderId.ifBlank { null },
    )

    private fun messageFor(t: Throwable): String = when (t) {
        is BazaarNotFoundException -> "برای خرید اشتراک، برنامهٔ «بازار» باید روی گوشی نصب باشد."
        is BazaarNotSupportedException, is IAPNotSupportedException ->
            "نسخهٔ «بازار» گوشی قدیمی است؛ بازار را به‌روز کنید و دوباره امتحان کنید."
        else -> if (t.message == MSG_TIMEOUT) MSG_TIMEOUT
        else "ارتباط با «بازار» برقرار نشد. مطمئن شوید در بازار وارد حساب‌تان شده‌اید و دوباره امتحان کنید."
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val QUERY_TIMEOUT_MS = 20_000L
        const val MSG_TIMEOUT = "«بازار» پاسخ نداد؛ دوباره امتحان کنید."
    }
}
