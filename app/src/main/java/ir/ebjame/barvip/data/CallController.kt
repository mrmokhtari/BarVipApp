package ir.ebjame.barvip.data

/** نتیجهٔ زدن یک دکمهٔ تماس. */
sealed interface CallOutcome {
    /** شماره‌گیر باز شد. callsLeftToday فقط وقتی کمتر از ۱۰ است نشان داده می‌شود. */
    data class Dialed(val callsLeftToday: Int?) : CallOutcome
    /** 403 subscription_expired: پیام سرور + دکمهٔ «شارژ حساب» */
    data class NeedCharge(val message: String) : CallOutcome
    /** 429 call_limit: پیام سرور + دکمهٔ پشتیبانی؛ تلاش دوباره نمی‌شود */
    data class LimitReached(val message: String) : CallOutcome
    /** cargo_out_of_area، cargo_not_found، no_phone، rate_limited و بقیه: فقط پیام سرور */
    data class Failed(val message: String) : CallOutcome
}

/**
 * دکمهٔ تماس → POST cargos/{id}/call → همان لحظه ACTION_DIAL.
 * شماره هیچ‌جا ذخیره، کش، لاگ یا نمایش داده نمی‌شود: فقط به dial داده می‌شود.
 * هر زدن دکمه یک درخواست تازه است، جز بعد از call_limit که تا پایان این صفحه دیگر درخواستی نمی‌رود.
 */
class CallController(
    private val request: suspend (cargoId: Long, index: Int) -> Result<CallResponse>,
    private val dial: (phone: String) -> Unit,
) {
    @Volatile private var limitMessage: String? = null

    suspend fun call(cargoId: Long, index: Int): CallOutcome {
        limitMessage?.let { return CallOutcome.LimitReached(it) }      // بدون تلاش دوباره
        val result = request(cargoId, index)
        result.getOrNull()?.let { r ->
            dial(r.phone)
            return CallOutcome.Dialed(r.callsLeftToday)
        }
        val err = result.exceptionOrNull()!!.toAppError()
        return when (err.code) {
            "subscription_expired" -> CallOutcome.NeedCharge(err.message)
            "call_limit" -> { limitMessage = err.message; CallOutcome.LimitReached(err.message) }
            "no_phone" -> CallOutcome.Failed(err.message.ifBlank { "برای این بار شماره‌ای ثبت نشده." })
            else -> CallOutcome.Failed(err.message)
        }
    }
}
