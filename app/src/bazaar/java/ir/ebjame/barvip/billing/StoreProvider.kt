package ir.ebjame.barvip.billing

import androidx.activity.ComponentActivity

/** نسخهٔ کافه بازار: خرید اشتراک فقط از پرداخت درون‌برنامه‌ای بازار (قوانین بازار). */
object StoreProvider {
    fun client(activity: ComponentActivity): StoreClient? = BazaarClient(activity)
}
