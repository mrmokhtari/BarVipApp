package ir.ebjame.barvip.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings

/**
 * شناسهٔ گوشی برای قانون «هر حساب فقط روی یک گوشی»: Settings.Secure.ANDROID_ID.
 * مجوز نمی‌خواهد، برای هر گوشی و کلید امضای اپ ثابت است و با نصب دوباره عوض نمی‌شود.
 * از ورودی کاربر یا UUID تصادفی ساخته نمی‌شود. اگر نبود یا قالبش با قرارداد
 * (۸ تا ۶۴ نویسهٔ A-Za-z0-9_-) نخواند، null برمی‌گرداند.
 */
object DeviceId {
    private val FORMAT = Regex("^[A-Za-z0-9_-]{8,64}$")

    @SuppressLint("HardwareIds")
    fun get(context: Context): String? {
        val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        return id?.takeIf { FORMAT.matches(it) }
    }

    fun isValid(id: String?) = id != null && FORMAT.matches(id)
}
