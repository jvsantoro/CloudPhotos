plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cloudphotos.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cloudphotos.app"
        minSdk = 30          // Android 11+
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
        // Modern Android phones all use 64-bit ARM; leaving out the others keeps the APK small.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // A fixed key so every build can be installed over the previous one.
    // This is a personal app; for a Play Store release, use your own private key.
    signingConfigs {
        create("personal") {
            storeFile = file("cloudphotos.jks")
            storePassword = "cloudphotos"
            keyAlias = "cloudphotos"
            keyPassword = "cloudphotos"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("personal")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("personal")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    // On-device photo search: what's in each photo, and text in it. Runs on the phone, offline.
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
