package ir.ebjame.barvip.data

import okhttp3.Interceptor

/** release: هیچ لاگ شبکه‌ای (نه توکن، نه بدنهٔ درخواست، نه شماره). */
internal fun networkLoggingInterceptors(): List<Interceptor> = emptyList()
