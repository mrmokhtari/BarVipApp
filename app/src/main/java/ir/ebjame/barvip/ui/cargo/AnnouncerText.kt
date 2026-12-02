package ir.ebjame.barvip.ui.cargo

import ir.ebjame.barvip.data.AnnouncerPhone
import ir.ebjame.barvip.util.fa
import ir.ebjame.barvip.util.faDigits

/** رنگ ریسک اعلام‌کننده (risk_level سرور). */
enum class RiskTone { Green, Yellow, Orange, Red }

/** good سبز، unknown زرد، high نارنجی، severe قرمز. مقدار ناشناخته → زرد (احتیاط). */
fun riskTone(level: String?): RiskTone = when (level) {
    "good" -> RiskTone.Green
    "high" -> RiskTone.Orange
    "severe" -> RiskTone.Red
    else -> RiskTone.Yellow
}

/** «۲۹ مورد اعلام بار از ۱۴۰۵/۰۸/۲۴ تا ۱۴۰۵/۰۹/۱۱» با ارقام فارسی. */
fun announcerSummary(p: AnnouncerPhone): String {
    val count = "${p.cargoCount.fa()} مورد اعلام بار"
    val from = p.firstDate?.takeIf { it.isNotBlank() }?.faDigits()
    val to = p.lastDate?.takeIf { it.isNotBlank() }?.faDigits()
    return when {
        from != null && to != null && from != to -> "$count از $from تا $to"
        from != null -> "$count در $from"
        else -> count
    }
}

/** «ریسک ۶۰٪» */
fun riskText(p: AnnouncerPhone): String =
    p.riskPercent?.let { "ریسک ${it.fa()}٪" } ?: "ریسک نامشخص"

const val RESPONSIBILITY_NOTE = "⚠️ مسئولیت بررسی و اطمینان از صحت بار و اعلام‌کننده بر عهدهٔ شماست."
const val FRAUD_LABEL = "⛔ گزارش کلاهبرداری داشته"
