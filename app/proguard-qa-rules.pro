# فقط build type minifiedQa (نه release): کتابخانه‌هایی که خود آزمون (MockWebServer، runBlocking،
# kotlin) لازم دارد از کد اپ حذف نشوند. Retrofit، kotlinx.serialization و کد اپ دقیقاً با
# قواعد release کوچک می‌شوند و همان چیزی است که آزمون بررسی می‌کند.
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlin.** { *; }
