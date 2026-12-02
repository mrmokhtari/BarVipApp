package ir.ebjame.barvip.support

import ir.ebjame.barvip.data.SupportMessage
import ir.ebjame.barvip.data.SupportTicket

/** سقف متن پیام پشتیبانی (قرارداد بخش ۸٫۵). */
const val SUPPORT_MAX_CHARS = 1000

const val STATUS_CLOSED = "closed"
const val KIND_FRAUD = "fraud"

/** برچسب وضعیت گفتگو. */
fun statusLabel(status: String): String = when (status) {
    "ai" -> "پاسخ دستیار"
    "open" -> "در انتظار پشتیبانی"
    "answered" -> "پاسخ داده شد"
    STATUS_CLOSED -> "بسته شد"
    else -> status
}

fun kindLabel(kind: String): String = if (kind == KIND_FRAUD) "⛔ گزارش کلاهبرداری" else "❓ سؤال"

/** کادر نوشتن: در گفتگوی بسته یا وقتی پیام در حال ارسال است غیرفعال. */
fun canCompose(status: String?, sending: Boolean): Boolean = status != STATUS_CLOSED && !sending

/** دکمهٔ ارسال: متن خالی یا بیش از ۱۰۰۰ حرف فرستاده نمی‌شود. */
fun canSend(text: String, status: String?, sending: Boolean): Boolean =
    canCompose(status, sending) && text.isNotBlank() && text.length <= SUPPORT_MAX_CHARS

/** «چه اتفاقی افتاد؟» در گزارش کلاهبرداری اجباری است: حداقل ۳ کلمه و ۱۰ حرف. */
fun isFraudTextEnough(text: String): Boolean {
    val t = text.trim()
    return t.length >= 10 && t.split(Regex("\\s+")).count { it.isNotBlank() } >= 3
}

/**
 * پیام‌های تازهٔ polling (با since_id) را به فهرست اضافه می‌کند: تکراری (همان id) اضافه نمی‌شود
 * و ترتیب بر اساس id است.
 */
fun mergeMessages(existing: List<SupportMessage>, incoming: List<SupportMessage>): List<SupportMessage> {
    if (incoming.isEmpty()) return existing
    val seen = existing.mapTo(HashSet()) { it.id }
    val added = incoming.filter { seen.add(it.id) }
    return if (added.isEmpty()) existing else (existing + added).sortedBy { it.id }
}

/**
 * وضعیت یک گفتگوی باز روی صفحه. هر poll فقط با since_id (بزرگ‌ترین id موجود) می‌پرسد و
 * پاسخ را با mergeMessages اضافه می‌کند.
 */
class ChatThread(private val fetch: suspend (sinceId: Long?) -> Result<SupportTicket>) {
    var ticket: SupportTicket? = null
        private set
    var messages: List<SupportMessage> = emptyList()
        private set

    val lastId: Long? get() = messages.lastOrNull()?.id

    /** پاسخ کامل (ساخت گفتگو، ارسال پیام یا بار اول) را جایگزین وضعیت می‌کند و پیام‌ها را ادغام. */
    fun apply(t: SupportTicket) {
        ticket = t.copy(messages = emptyList())
        messages = mergeMessages(messages, t.messages)
    }

    suspend fun poll(): Result<SupportTicket> =
        fetch(lastId).onSuccess { apply(it) }

    /** زمان آخرین پیام خود راننده (ثانیه) */
    val lastUserMessageAt: Long? get() = messages.lastOrNull { it.role == "user" }?.createdAt
}

/**
 * فاصلهٔ polling صفحهٔ گفتگو: هر ۵ ثانیه تا ۲ دقیقه بعد از آخرین پیام راننده، بعد هر ۳۰ ثانیه.
 * lastUserMessageAtSec زمان سرور است؛ اگر نبود، از زمان باز شدن صفحه/آخرین ارسال محلی حساب می‌شود.
 */
fun pollDelayMs(nowMs: Long, lastUserActivityMs: Long?): Long =
    if (lastUserActivityMs != null && nowMs - lastUserActivityMs <= 2 * 60_000L) 5_000L else 30_000L

/**
 * اعلان «📩 پاسخ پشتیبانی رسید» از روی support_last_reply_id پاسخ POST location.
 * - بار اول (چیزی ذخیره نشده): فقط ذخیره، بدون اعلان.
 * - بزرگ‌تر از مقدار ذخیره‌شده: اعلان و به‌روز کردن.
 * - null یا کوچک‌تر/برابر: هیچ کاری.
 */
data class ReplyDecision(val notify: Boolean, val newStored: Long?)

fun supportReplyDecision(stored: Long?, incoming: Long?): ReplyDecision = when {
    incoming == null -> ReplyDecision(false, stored)
    stored == null -> ReplyDecision(false, incoming)
    incoming > stored -> ReplyDecision(true, incoming)
    else -> ReplyDecision(false, stored)
}
