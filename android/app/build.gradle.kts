import java.time.LocalDate

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildDate: String = LocalDate.now().let { d -> "${d.dayOfMonth}.${d.monthValue}.${d.year}" }
val appVersion = (project.findProperty("appVersion") as String? ?: "1").trim().toInt()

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
            resValue("string", "app_name", "Worksheet (test)")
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
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.javascriptengine:javascriptengine:1.0.0")
    implementation("com.google.guava:listenablefuture:1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
