# motionwall — BUILD.md (hand to CC)

Size & build discipline. These are **hard rules**, not suggestions.
Versions: let CC resolve the **latest stable** Compose BOM / AGP / Kotlin at build
time — don't pin old ones. Structure below is what matters.

---

## gradle.properties
```properties
android.useAndroidX=true
android.enableR8.fullMode=true
org.gradle.jvmargs=-Xmx2g
kotlin.code.style=official
```
> R8 full mode is default in recent AGP, but keep the line explicit so a
> downgrade can't silently turn it off.

---

## app/build.gradle.kts
```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose") // Compose compiler plugin (K2)
}

android {
    namespace = "com.motionwall"
    compileSdk = 35 // or latest installed

    defaultConfig {
        applicationId = "com.motionwall"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true        // R8: strip unused code
            isShrinkResources = true      // strip unused resources
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures { compose = true }

    // one density set — don't ship every drawable bucket
    // (vectors scale, so prefer vector drawables over PNGs entirely)

    kotlinOptions { jvmTarget = "17" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // THE ENTIRE ALLOWED LIST — nothing else gets added
    val composeBom = platform("androidx.compose:compose-bom:+") // CC pins latest stable
    implementation(composeBom)

    implementation("androidx.activity:activity-compose:+")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    // ui-tooling-preview + debugImplementation ui-tooling are dev-only, fine

    // NO Coil, NO Glide, NO Lottie, NO Accompanist, NO Retrofit, NO Room.
    // Thumbnails: android.media.MediaMetadataRetriever (framework, zero deps).
    // Video playback: android.media.MediaPlayer (framework, zero deps).
}
```
> Replace `+` with the resolved stable versions once CC picks them — don't ship
> a dynamic `+` in the final build.

---

## proguard-rules.pro
```proguard
# Compose + framework handle themselves. Keep ONLY the WallpaperService
# entry point, which the system instantiates by name from the manifest.
-keep class com.motionwall.VideoWallpaperService { *; }
```
Nothing else should need keeping. If R8 strips something real, add a narrow
`-keep` for that one class — never a broad `-keep class com.motionwall.** { *; }`.

---

## Build order (so you don't chase ghosts)
1. `./gradlew assembleDebug` → sideload → **confirm the live wallpaper actually
   runs** (home-screen plays, release-on-hidden works) before optimizing.
2. `./gradlew assembleRelease` → this is the real size. Debug APKs are 2–3×
   bigger and meaningless for the target.
3. Check size: the release APK is at
   `app/build/outputs/apk/release/app-release.apk`.

## If it's bigger than ~5MB
```bash
./gradlew :app:dependencies   # find anything that isn't Compose/Material3
```
Cut it. Usual culprits: a transitive lib pulled in by a convenience dependency,
bundled fonts (use a system geometric sans instead), or PNG drawables (switch to
vector). An unsigned release APK won't install — sign it (debug keystore is fine
for personal sideloading).

## Reality check on RAM
~2–5MB when the wallpaper is hidden (MediaPlayer released). ~40–100MB while a
video is actually decoding on-screen — that's the hardware decoder + surface, and
it's normal and unavoidable. The win is releasing fully on `onVisibilityChanged(false)`,
not a magic idle number.
