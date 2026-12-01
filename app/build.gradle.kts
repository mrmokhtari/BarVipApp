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
        versionCode = 1
        versionName = "1.0.0"

        // ---- پیکربندی (تنها جای این مقدارها) ----
        // آدرس API از دید اپ: فقط پروکسی سایت (docs/APP-DEVELOPER-NOTES.md بخش ۲)
        buildConfigField("String", "API_BASE_URL", "\"https://ebjame.ir/app-api/v1/\"")
        // ربات‌های تننت ۱ برای not_registered و bot_blocked (پاسخ سرور اسم ربات را ندارد)
        buildConfigField("String", "BOT_URL_BALE", "\"https://ble.ir/ebjameBot\"")
        buildConfigField("String", "BOT_URL_TELEGRAM", "\"https://t.me/elamebarvipbot\"")
        // شعاع جست‌وجوی بار به کیلومتر (همان قاعدهٔ VIPSENDBARS)
        buildConfigField("int", "SEARCH_RADIUS_KM", "100")
    }

    flavorDimensions += "mode"
    productFlavors {
        // نسخهٔ نمایشی: بدون سرور، با دادهٔ ساختگی، برای تست روی گوشی
        create("demo") {
            dimension = "mode"
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("boolean", "DEMO_MODE", "true")
            resValue("string", "app_name", "اعلام بار ویژه (نمایشی)")
        }
        // نسخهٔ واقعی: به API وصل می‌شود
        create("prod") {
            dimension = "mode"
            buildConfigField("boolean", "DEMO_MODE", "false")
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
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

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
    implementation(libs.okhttp.logging)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
}
