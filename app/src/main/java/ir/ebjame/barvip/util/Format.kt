package ir.ebjame.barvip.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private val persianDigits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')

/** تبدیل ارقام لاتین به فارسی. */
fun String.faDigits(): String = buildString(length) {
    for (c in this@faDigits) append(if (c in '0'..'9') persianDigits[c - '0'] else c)
}

fun Int.fa(): String = toString().faDigits()
fun Long.fa(): String = toString().faDigits()

/** ۱۲۳٬۴۵۶ تومان */
fun Long.toman(): String {
    val f = DecimalFormat("#,###", DecimalFormatSymbols(Locale.US))
    return f.format(this).replace(',', '٬').faDigits() + " تومان"
}

/** تبدیل ارقام فارسی/عربی ورودی کاربر به لاتین. */
fun String.latinDigits(): String = buildString(length) {
    for (c in this@latinDigits) append(
        when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            else -> c
        }
    )
}

/** شمارهٔ موبایل را به شکل 09xxxxxxxxx درمی‌آورد؛ اگر معتبر نبود null. */
fun normalizeIranMobile(input: String): String? {
    var d = input.latinDigits().filter { it.isDigit() }
    if (d.startsWith("0098")) d = "0" + d.removePrefix("0098")
    else if (d.startsWith("98") && d.length == 12) d = "0" + d.removePrefix("98")
    else if (d.length == 10 && d.startsWith("9")) d = "0$d"
    return d.takeIf { it.length == 11 && it.startsWith("09") }
}

/** «۵ دقیقه پیش» */
fun timeAgo(unixSeconds: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val diff = (nowMillis / 1000 - unixSeconds).coerceAtLeast(0)
    return when {
        diff < 60 -> "همین حالا"
        diff < 3600 -> "${(diff / 60).fa()} دقیقه پیش"
        diff < 86400 -> "${(diff / 3600).fa()} ساعت پیش"
        else -> "${(diff / 86400).fa()} روز پیش"
    }
}

/** تعداد روزهای باقی‌ماندهٔ اشتراک (گرد به بالا). */
fun daysLeft(expiresAtUnix: Long, nowMillis: Long = System.currentTimeMillis()): Int {
    val sec = expiresAtUnix - nowMillis / 1000
    return if (sec <= 0) 0 else ((sec + 86399) / 86400).toInt()
}
