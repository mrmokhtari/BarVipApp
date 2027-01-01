package ir.ebjame.barvip.shots

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import ir.ebjame.barvip.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * تصویرهای صفحهٔ بازار از نسخهٔ نمایشی (دادهٔ ساختگی). فقط با workflow «Store screenshots»
 * (-Pstoreshots) اجرا می‌شود؛ هر مرحله جداست تا خطای یکی بقیه را خراب نکند.
 * خروجی: /sdcard/Android/data/<package>/files/shots (فایل‌های png)
 */
@OptIn(ExperimentalTestApi::class)
class StoreShots {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val dir: File by lazy {
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(1200)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i("StoreShots", "saved $name ${bmp.width}x${bmp.height}")
    }

    private fun SemanticsNodeInteractionsProvider.waitText(t: String, ms: Long = 20_000, substring: Boolean = false) =
        rule.waitUntil(ms) { onAllNodesWithText(t, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(t: String, substring: Boolean = false) {
        rule.waitText(t, substring = substring)
        rule.onAllNodesWithText(t, substring = substring)[0].performClick()
    }

    private fun step(name: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.e("StoreShots", "step $name failed", it) }
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** تا صفحهٔ اصلی (دکمهٔ «منو») برگرد، هر جا که مرحلهٔ قبل مانده باشد. */
    private fun home() {
        repeat(4) {
            if (rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("منو")).fetchSemanticsNodes().isNotEmpty()) return
            back(); Thread.sleep(700)
        }
    }

    private fun menu(item: String) {
        home()
        rule.onNodeWithContentDescription("منو").performClick()
        tap(item)
    }

    @Test fun capture() {
        step("login") {
            rule.waitText("دریافت کد ورود")
            rule.onNode(hasSetTextAction() and hasText("شمارهٔ موبایل")).performTextInput("09121234567")
            tap("دریافت کد ورود")
            rule.waitText("کد ورود")
            rule.onNode(hasSetTextAction() and hasText("کد ورود")).performTextInput("123456")
            tap("ورود")
        }
        step("vehicle") {
            tap("تریلی")
            shot("02_vehicle")
            tap("ذخیره")
        }
        step("home") {
            tap("شروع دریافت بار", substring = true)
            rule.waitText("مشاهدهٔ بارها", 40_000)
            Thread.sleep(12_000)          // اولین گزارش موقعیت و ساخت بارهای نمایشی
            shot("01_home")
        }
        step("cargos") {
            tap("مشاهدهٔ بارها")
            rule.waitText("همه بارها", substring = true)
            runCatching { tap("همه بارها", substring = true) }
            Thread.sleep(3000)
            shot("03_cargos")
            back()
        }
        step("destinations") {
            menu("🎯 مقصد دلخواه")
            Thread.sleep(2500)
            runCatching { rule.onAllNodesWithText("مشهد")[0].performClick() }
            Thread.sleep(2500)
            shot("04_destinations")
            back()
        }
        step("plans") {
            menu("شارژ اشتراک")
            rule.waitText("سه ماهه")
            shot("05_plans")
            back()
        }
        step("referrals") {
            menu("دعوت دوستان و پورسانت")
            Thread.sleep(3000)
            shot("06_referrals")
            back()
        }
        step("support") {
            menu("پشتیبانی")
            Thread.sleep(2500)
            shot("07_support")
            back()
        }
        step("news") {
            menu("اخبار و اطلاعیه‌ها")
            Thread.sleep(3000)
            shot("08_news")
        }
    }
}
