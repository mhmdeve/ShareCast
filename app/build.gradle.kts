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

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Signed with the debug key so the release APK is installable
            // for testing. For Play Store distribution, create a real
            // keystore, add it as GitHub secrets, and point signingConfig
            // at it instead.
            signingConfig = signingConfigs.getByName("debug")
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
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Video playback (streaming with seek / range requests)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // QR code for the server address
    implementation("com.google.zxing:core:3.5.3")
}
