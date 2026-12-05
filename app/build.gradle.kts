plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose") // Compose compiler plugin (K2)
    // No kotlin-android plugin: AGP 9 has built-in Kotlin support.
}

android {
    namespace = "com.motionwall"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.motionwall"
        minSdk = 24
        targetSdk = 37
        versionCode = 6
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Debug keystore so the release APK installs for personal sideloading.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }

    // We ship no translations; keep only default strings from any dependency.
    androidResources { localeFilters += listOf("en") }

    // Robolectric UI tests (JVM, no emulator). Test-only: nothing here ships in the APK.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
    }
}

dependencies {
    // THE ENTIRE ALLOWED LIST — nothing else gets added
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    // Playback: Media3 ExoPlayer core only (no UI, no DASH/HLS/extension modules).
    implementation("androidx.media3:media3-exoplayer:1.11.1")

    // Test-only (JVM unit tests via Robolectric). Never packaged into the APK.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")

    // NO Coil, NO Glide, NO Lottie, NO Accompanist, NO Retrofit, NO Room.
    // Thumbnails: android.media.MediaMetadataRetriever. Playback: Media3 ExoPlayer (above) only.
}
