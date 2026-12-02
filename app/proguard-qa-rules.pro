# فقط build type minifiedQa (نه release): کتابخانه‌هایی که خود آزمون (MockWebServer، runBlocking،
# kotlin) لازم دارد از کد اپ حذف نشوند. Retrofit، kotlinx.serialization و کد اپ دقیقاً با
# قواعد release کوچک می‌شوند و همان چیزی است که آزمون بررسی می‌کند.
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlin.** { *; }
# کتابخانه‌های مشترک اپ و AndroidJUnitRunner (وگرنه runner با NoClassDefFoundError بالا نمی‌آید)
-keep class androidx.tracing.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.concurrent.** { *; }
-keep class androidx.annotation.** { *; }
-keep class com.google.common.util.concurrent.** { *; }
# آزمون R8 خود dialIntent را صدا می‌زند (در release ممکن است inline شود)
-keep class ir.ebjame.barvip.ui.CommonKt { public static android.content.Intent dialIntent(java.lang.String); }
