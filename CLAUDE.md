# motionwall — notes for Claude

Read `DESIGN.md` (UI/UX brief) and `BUILD.md` (size & build discipline) first.
Both are hard rules.

## Non-negotiables
- Dependencies: Compose BOM, activity-compose, material3, ui, ui-graphics. Nothing else.
- Thumbnails: `MediaMetadataRetriever`. Playback: `MediaPlayer`. No image/video libs.
- Release APK < ~5 MB (currently ~0.8 MB). Vectors only, no bundled fonts.
- One accent (`Lime`, #C3F53C), primary action only. True black background.
- All motion via springs in `ui/Motion.kt` (`calm`, `calmFast`, `lively`);
  they collapse to `snap()` when animator duration scale = 0.

## Layout
- `MainActivity.kt` — edge-to-edge host, system picker (OpenDocument, video/*).
- `ui/MotionwallScreen.kt` — the one screen: viewport, AnimatedContent hero, floating controls.
- `ui/VideoPreview.kt` — TextureView + MediaPlayer, centre-crop, first-frame thumbnail, lifecycle pause.
- `ui/EmptyState.kt` — drifting dot field + breathing glow (single Canvas, frame clock).
- `ui/Motion.kt`, `ui/Theme.kt` — springs/haptics/press-scale, colours/type.

## Toolchain (differs from BUILD.md where AGP 9 requires it)
- AGP 9.5.3, Gradle 9.9.3, Kotlin 2.5.0, Compose BOM 2026.12.00, compileSdk 37.2.
- AGP 9 has built-in Kotlin: do NOT apply `org.jetbrains.kotlin.android` in the app
  module and don't use `kotlinOptions {}`. KGP is declared in the root build only
  to pin the Kotlin version so it matches the Compose compiler plugin.
- Release is signed with the debug keystore for sideloading.

## Status
- Phase 1 (UI): done.
- Phase 2: `VideoWallpaperService` (release MediaPlayer on `onVisibilityChanged(false)`),
  wallpaper.xml, manifest entry, "Set as wallpaper" → `ACTION_CHANGE_LIVE_WALLPAPER`.
