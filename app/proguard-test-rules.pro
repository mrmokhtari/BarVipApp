# قواعد APK آزمون (فقط build type minifiedQa)
-keep class ir.ebjame.barvip.qa.** { *; }
-dontwarn org.junit.**
-dontwarn junit.**
-dontwarn okhttp3.mockwebserver.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.lang.model.**
-dontwarn android.test.**
# فقط APK آزمون: هشدار کلاس‌های غایب کتابخانه‌های آزمون مانع ساخت نشود
-ignorewarnings
