import java.time.LocalDate

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val buildDate: String = LocalDate.now().let { d -> "${d.dayOfMonth}.${d.monthValue}.${d.year}" }
val appVersion = (project.findProperty("appVersion") as String? ?: "1").trim().toInt()
val siteUrl: String = (System.getenv("SITE_URL") ?: "").trim().trimEnd('/')

android {
    namespace = "com.mantra.worksheet"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mantra.worksheet"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersion
        versionName = appVersion.toString()
        resValue("string", "app_name", "Worksheet")
        buildConfigField("String", "BUILD_DATE", "\"" + buildDate + "\"")
        buildConfigField("String", "SITE_URL", "\"" + siteUrl + "\"")
    }

    val ks = System.getenv("RELEASE_KEYSTORE") ?: System.getenv("DEBUG_KEYSTORE")
    if (ks != null) {
        signingConfigs.getByName("debug") {
            storeFile = file(ks)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        signingConfigs.create("release") {
            storeFile = file(ks)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            if (ks != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "Worksheet (debug)")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
