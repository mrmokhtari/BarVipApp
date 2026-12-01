package ir.ebjame.barvip.data

import okhttp3.Interceptor
import okhttp3.logging.HttpLoggingInterceptor

/**
 * فقط در debug: لاگ خط درخواست و کد پاسخ (BASIC). هدرها و بدنه‌ها (توکن، شماره) لاگ نمی‌شوند.
 * نسخهٔ release این فایل را ندارد و کتابخانهٔ لاگ اصلاً داخل APK نیست.
 */
internal fun networkLoggingInterceptors(): List<Interceptor> =
    listOf(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
