import java.time.LocalDate

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildDate: String = LocalDate.now().let { d -> "${d.dayOfMonth}.${d.monthValue}.${d.year}" }
val appVersion = (project.findProperty("appVersion") as String? ?: "1").trim().toInt()

val versionIconDir = layout.buildDirectory.dir("generated/versionIcon").get().asFile
run {
    val segments = mapOf(
        'a' to "M0,0 H5", 'b' to "M5,0 V5", 'c' to "M5,5 V10", 'd' to "M0,10 H5",
        'e' to "M0,5 V10", 'f' to "M0,0 V5", 'g' to "M0,5 H5"
    )
    val digits = mapOf(
        '0' to "abcdef", '1' to "bc", '2' to "abged", '3' to "abgcd", '4' to "fgbc",
        '5' to "afgcd", '6' to "afgedc", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg"
    )
    val text = "v$appVersion"
    val cell = 5.0
    val gap = 2.2
    val width = text.length * cell + (text.length - 1) * gap
    val left = 54.0 - width / 2
    val top = 68.0
    for (name in listOf("ic_launcher_foreground", "ic_launcher_monochrome")) {
        val colour = if (name.endsWith("monochrome")) "#FFFFFF" else "#35E0E8"
        val paths = StringBuilder()
        text.forEachIndexed { i, ch ->
            val x = left + i * (cell + gap)
            val data = if (ch == 'v') "M0,4 L2.5,10 L5,4"
                else digits[ch].orEmpty().map { segments.getValue(it) }.joinToString(" ")
            val moved = Regex("([MLHV])([-0-9.]+)(,([-0-9.]+))?").replace(data) { m ->
                val cmd = m.groupValues[1]
                val a = m.groupValues[2].toDouble()
                val b = m.groupValues[4].takeIf { it.isNotEmpty() }?.toDouble()
                fun n(v: Double) = (Math.round(v * 100) / 100.0).toString()
                when (cmd) {
                    "H" -> "H" + n(a + x)
                    "V" -> "V" + n(a + top)
                    else -> cmd + n(a + x) + "," + n((b ?: 0.0) + top)
                }
            }
            paths.append("    <path android:strokeColor=\"$colour\" android:strokeWidth=\"1.5\" ")
                .append("android:strokeLineCap=\"round\" android:strokeLineJoin=\"round\" ")
                .append("android:pathData=\"").append(moved).append("\" />\n")
        }
        val template = file("src/main/icon/$name.xml").readText()
        val out = File(versionIconDir, "drawable/$name.xml")
        out.parentFile.mkdirs()
        out.writeText(template.replace("    <!--VERSION-->\n", paths.toString()))
    }
}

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
    sourceSets["main"].res.srcDirs("src/main/res", versionIconDir)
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
