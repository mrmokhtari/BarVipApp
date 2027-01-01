# ---------------- قواعد R8 برای release ----------------
# همین قواعد در build type «minifiedQa» هم هست و آزمون instrumented همهٔ مسیرهای API را
# روی کد کوچک‌شده با آن‌ها اجرا می‌کند (app/src/androidTest/.../ApiR8Test.kt).

# لایهٔ داده (مدل‌های JSON، ApiService، Network، TokenStore) کامل نگه داشته می‌شود:
# kotlinx.serialization و Retrofit با بازتاب (reflection) و امضاهای generic کار می‌کنند.
# FakeApiService فقط مال نسخهٔ نمایشی است و در prod حذف شود.
-keep class !ir.ebjame.barvip.data.FakeApiService**,ir.ebjame.barvip.data.** { *; }
-keep class ir.ebjame.barvip.update.VersionInfo** { *; }
-keep class ir.ebjame.barvip.update.VersionJson { *; }

# ---- kotlinx.serialization ----
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ir.ebjame.barvip.**$$serializer { *; }

# ---- Retrofit (suspend + kotlinx converter) ----
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-dontwarn retrofit2.KotlinExtensions*

# ---- OkHttp ----
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- بدون لاگ در release (فقط Log.e می‌ماند) ----
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}

# ---- کافه بازار (Poolakey، فقط در نسخهٔ bazaar؛ در نسخه‌های دیگر بی‌اثر) ----
# نتیجهٔ خرید با Intent/Bundle از برنامهٔ بازار می‌آید؛ کلاس‌های کتابخانه دست‌نخورده بمانند.
-keep class ir.cafebazaar.poolakey.** { *; }
-dontwarn ir.cafebazaar.poolakey.**
