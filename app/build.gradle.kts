plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.soundpay"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.soundpay"
        minSdk = 24
        targetSdk = 34
        versionCode = 23
        versionName = "23"
    }

    // Same signing key for every build, so new APKs install over the old one without uninstalling.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Draws the QR code
    implementation("com.google.zxing:core:3.5.3")
    // Scans the QR code with the phone camera (uses Google Play services, no camera permission needed)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
