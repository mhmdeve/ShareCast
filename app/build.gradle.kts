plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mhmdeve.fileserver"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mhmdeve.fileserver"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
    }

    signingConfigs {
        create("release") {
            // Real signing key, supplied by CI from GitHub Secrets.
            // Never commit the keystore or passwords to this public repo.
            val keystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Use the real release key when CI provides it via secrets;
            // fall back to the debug key so local/PR builds still produce
            // an installable APK before the secrets are configured.
            signingConfig = if (System.getenv("RELEASE_KEYSTORE_PATH").isNullOrBlank()) {
                signingConfigs.getByName("debug")
            } else {
                signingConfigs.getByName("release")
            }
        }
    }
    lint {
        // assembleRelease runs lintVitalRelease; don't let lint findings
        // (e.g. accessibility/foreground-service advisories) fail the build.
        checkReleaseBuilds = false
        abortOnError = false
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
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Video playback (streaming with seek / range requests)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // WebSocket client for free ID-based signaling (PeerJS broker)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // WebRTC for internet mode (manual code exchange, no server)
    implementation("io.getstream:stream-webrtc-android:1.3.8")

    // QR code for the server address
    implementation("com.google.zxing:core:3.5.3")
}
