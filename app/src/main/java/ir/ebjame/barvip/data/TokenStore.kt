package ir.ebjame.barvip.data

/**
 * مخزن مشترک توکن‌ها. سرویس پس‌زمینه و UI هر دو از همین یک نمونه (داخل BarVipApp) استفاده
 * می‌کنند تا هیچ‌وقت دو refresh هم‌زمان یا refresh با توکن قدیمی ساخته نشود.
 *
 * - access token فقط در حافظه است (بعد از بسته شدن اپ از بین می‌رود).
 * - refresh token رمزشده با کلید Android Keystore ذخیره می‌شود.
 */
interface TokenStore {
    val accessToken: String?
    val refreshToken: String?

    /** توکن‌های جدید را ذخیره می‌کند و فقط بعد از نوشته شدن روی دیسک برمی‌گردد. */
    fun saveTokens(access: String, refresh: String)

    /** خروج از حساب: هر دو توکن پاک می‌شوند. */
    fun clear()
}

/** پیاده‌سازی ساده برای تست‌های واحد. */
class InMemoryTokenStore(access: String? = null, refresh: String? = null) : TokenStore {
    @Volatile override var accessToken: String? = access
        private set
    @Volatile override var refreshToken: String? = refresh
        private set

    override fun saveTokens(access: String, refresh: String) {
        accessToken = access; refreshToken = refresh
    }

    override fun clear() {
        accessToken = null; refreshToken = null
    }
}
