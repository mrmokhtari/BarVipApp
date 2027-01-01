pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // فقط Poolakey (کافه بازار) از JitPack؛ هیچ وابستگی دیگری از این مخزن گرفته نمی‌شود
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.cafebazaar.Poolakey") }
        }
    }
}

rootProject.name = "BarVIP"
include(":app")
