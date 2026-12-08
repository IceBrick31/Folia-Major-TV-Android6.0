// folia-tv-native/app/build.gradle.kts
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "top.izuna.foliatv.nativeapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "top.izuna.foliatv"
        // Android 6.0 (API 23) — compatible with MIUI TV 1.3.85 / Android 6.0.1 & modern Android TVs
        minSdk = 23
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0-native-tv"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("FOLIA_TV_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("FOLIA_TV_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FOLIA_TV_KEY_ALIAS")
                keyPassword = System.getenv("FOLIA_TV_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (!System.getenv("FOLIA_TV_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    // Core AndroidX & TV UI (all API 21+ compatible)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.leanback:leanback:1.0.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.media:media:1.7.0")

    // Media3 ExoPlayer (hardware FLAC/MP3/AAC/OGG/OPUS/WAV, API 21+)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")

    // Coroutines, OkHttp, NanoHTTPD, ZXing QR generator (all pure JVM / API 21+)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")

    // Image loading (API 21+, lightweight bitmap loader)
    implementation("io.coil-kt:coil:2.7.0")

    // Unit testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
