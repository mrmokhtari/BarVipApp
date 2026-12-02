package ir.ebjame.barvip.ui.cargo

import ir.ebjame.barvip.data.AnnouncerPhone
import org.junit.Assert.assertEquals
import org.junit.Test

/** سناریوی «باز کردن یک بار نامشخص ← سابقه»: متن و رنگ هر حالت risk_level. */
class AnnouncerTextTest {

    private fun phone(level: String?, pct: Int?, fraud: Boolean = false) = AnnouncerPhone(
        phone = "09981912626", cargoCount = 29, firstDate = "1405/08/24", lastDate = "1405/09/11",
        activeDays = 17, fraudReported = fraud, riskPercent = pct, riskLevel = level,
    )

    @Test fun riskColors() {
        assertEquals(RiskTone.Green, riskTone("good"))
        assertEquals(RiskTone.Yellow, riskTone("unknown"))
        assertEquals(RiskTone.Orange, riskTone("high"))
        assertEquals(RiskTone.Red, riskTone("severe"))
        assertEquals("مقدار ناشناخته با احتیاط زرد", RiskTone.Yellow, riskTone("something_new"))
    }

    @Test fun summaryInPersianDigits() {
        assertEquals("۲۹ مورد اعلام بار از ۱۴۰۵/۰۸/۲۴ تا ۱۴۰۵/۰۹/۱۱", announcerSummary(phone("high", 60)))
        assertEquals("ریسک ۶۰٪", riskText(phone("high", 60)))
        assertEquals("ریسک نامشخص", riskText(phone(null, null)))
    }

    @Test fun fixedTexts() {
        assertEquals("⛔ گزارش کلاهبرداری داشته", FRAUD_LABEL)
        assertEquals("⚠️ مسئولیت بررسی و اطمینان از صحت بار و اعلام‌کننده بر عهدهٔ شماست.", RESPONSIBILITY_NOTE)
    }

    @Test fun phoneNumbersInDescriptionAreMasked() {
        assertEquals("بار میوه، تماس *** آقای رضایی", maskPhoneNumbers("بار میوه، تماس 09121234567 آقای رضایی"))
        assertEquals("تماس *** یا ***", maskPhoneNumbers("تماس ۰۹۱۲ ۱۲۳ ۴۵۶۷ یا +98-935-123-4567"))
        assertEquals("ثابت ***", maskPhoneNumbers("ثابت 021-88776655"))
        assertEquals("وزن 25 تن، کرایه 18000000", maskPhoneNumbers("وزن 25 تن، کرایه 18000000"))
    }
}
