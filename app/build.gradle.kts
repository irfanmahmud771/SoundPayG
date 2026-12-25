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
        versionCode = 33
        versionName = "33"
    }

    // Same signing key for every build, so new APKs install over the old one without uninstalling.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Release key: read from GitHub secrets (never stored in the repo). Without them the build
        // falls back to the old key so updates still install.
        create("release") {
            val path = System.getenv("KEYSTORE_FILE")
            if (!path.isNullOrEmpty() && file(path).exists()) {
                storeFile = file(path)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            } else {
                storeFile = file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinks and renames the code, so the APK is harder to read.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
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
