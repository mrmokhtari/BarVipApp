plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "ir.ebjame.barvip"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.ebjame.barvip"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "1.7.1"

        // ---- پیکربندی (تنها جای این مقدارها) ----
        // آدرس API از دید اپ: فقط پروکسی سایت (docs/APP-DEVELOPER-NOTES.md بخش ۲)
        buildConfigField("String", "API_BASE_URL", "\"https://ebjame.ir/app-api/v1/\"")
        // ربات‌های تننت ۱ برای not_registered و bot_blocked (پاسخ سرور اسم ربات را ندارد)
        buildConfigField("String", "BOT_URL_BALE", "\"https://ble.ir/ebjameBot\"")
        buildConfigField("String", "BOT_URL_TELEGRAM", "\"https://t.me/elamebarvipbot\"")
        // فایل نسخهٔ جدید روی هاست سایت (جزو API نیست؛ بدون توکن و بدون پروکسی)
        buildConfigField("String", "VERSION_INFO_URL", "\"https://ebjame.ir/download/version.json\"")
        // شعاع جست‌وجوی بار به کیلومتر (همان قاعدهٔ VIPSENDBARS)
        buildConfigField("int", "SEARCH_RADIUS_KM", "100")
        // کانال فروش: site = درگاه سایت + به‌روزرسانی از سایت؛ bazaar = فقط پرداخت و به‌روزرسانی بازار
        buildConfigField("String", "STORE", "\"site\"")
        buildConfigField("boolean", "SELF_UPDATE", "true")
        buildConfigField("String", "BAZAAR_RSA_KEY", "\"\"")
        buildConfigField("boolean", "SHOW_DEMO_LABEL", "false")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // ---- امضای release ----
    // keystore و رمزها فقط در GitHub Secrets هستند؛ workflow آن‌ها را در این متغیرهای محیطی می‌گذارد.
    // هرگز keystore یا رمز را در مخزن نگذارید.
    val releaseKeystore = System.getenv("BARVIP_KEYSTORE_PATH")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("BARVIP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("BARVIP_KEY_ALIAS")
                keyPassword = System.getenv("BARVIP_KEY_PASSWORD")
                enableV1Signing = false     // minSdk 26: v1 لازم نیست
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    flavorDimensions += "mode"
    productFlavors {
        // نسخهٔ نمایشی: بدون سرور، با دادهٔ ساختگی، برای تست روی گوشی
        create("demo") {
            dimension = "mode"
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("boolean", "DEMO_MODE", "true")
            // -Pstoreshots: تصویرهای صفحهٔ بازار (workflow «Store screenshots») بدون برچسب «نمایشی»
            // و با متن‌های نسخهٔ بازار
            val shots = project.hasProperty("storeshots")
            buildConfigField("boolean", "SHOW_DEMO_LABEL", (!shots).toString())
            if (shots) buildConfigField("String", "STORE", "\"bazaar\"")
            resValue("string", "app_name", if (shots) "اعلام بار ویژه" else "اعلام بار ویژه (نمایشی)")
        }
        // نسخهٔ واقعی: به API وصل می‌شود
        create("prod") {
            dimension = "mode"
            buildConfigField("boolean", "DEMO_MODE", "false")
            resValue("string", "app_name", "اعلام بار ویژه")
        }
        // نسخهٔ کافه بازار: همان سرور و همان نام بسته و کلید امضای نسخهٔ سایت (به‌روزرسانی بین دو
        // نسخه ممکن است)، ولی خرید فقط با پرداخت درون‌برنامه‌ای بازار و بدون به‌روزرسانی از سایت.
        create("bazaar") {
            dimension = "mode"
            buildConfigField("boolean", "DEMO_MODE", "false")
            buildConfigField("String", "STORE", "\"bazaar\"")
            buildConfigField("boolean", "SELF_UPDATE", "false")
            // کلید عمومی RSA پرداخت (پیشخان بازار). اختیاری: بدون آن فقط تأیید سرور انجام می‌شود.
            val rsa = (System.getenv("BAZAAR_RSA_KEY") ?: "").replace(Regex("\\s"), "")
            buildConfigField("String", "BAZAAR_RSA_KEY", "\"$rsa\"")
            resValue("string", "app_name", "اعلام بار ویژه")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // بدون keystore (مثلاً روی سیستم توسعه) release امضا نمی‌شود و قابل نصب نیست
            signingConfig = signingConfigs.findByName("release")
        }
        // همان R8 و قواعد release، با امضای debug؛ فقط برای آزمون مسیرهای API روی کد کوچک‌شده
        create("minifiedQa") {
            initWith(getByName("release"))
            applicationIdSuffix = ".qa"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            proguardFile("proguard-qa-rules.pro")
            testProguardFiles("proguard-test-rules.pro")
        }
    }
    if (project.hasProperty("qa")) testBuildType = "minifiedQa"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    // پرداخت درون‌برنامه‌ای کافه بازار، فقط در نسخهٔ bazaar
    "bazaarImplementation"(libs.poolakey)
    // لاگ شبکه فقط در debug؛ در release اصلاً داخل APK نیست
    debugImplementation(libs.okhttp.logging)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)

    // فقط برای تصویرهای صفحهٔ بازار (androidTestDemo/StoreShots)
    "androidTestDemoImplementation"(platform(libs.androidx.compose.bom))
    "androidTestDemoImplementation"(libs.androidx.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.okhttp.mockwebserver)
}
