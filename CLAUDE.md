# motionwall — notes for Claude

Read `DESIGN.md` (UI/UX brief) and `BUILD.md` (size & build discipline) first.
Both are hard rules.

## Non-negotiables
- Dependencies: Compose BOM, activity-compose, material3, ui, ui-graphics. Nothing else.
- Thumbnails/filmstrip: `MediaMetadataRetriever`. Playback: `MediaPlayer`. No image/video libs.
- Release APK < ~5 MB (currently ~0.94 MB). Vectors only, no bundled fonts.
- Palette (DESIGN.md v2) lives in `ui/Theme.kt`: Canvas, Ink, NavyDeep, Glacier,
  GlacierSoft, Hairline. Only alpha variants of these. No black, no lime, no gradients.
- Motion: no-bounce springs from `ui/Motion.kt` (`calm`, `quick`); snap when animator
  scale = 0. Nothing animates on its own; only transitions and the video move.
- Editing is non-destructive: an `Edit` (zoom/offset/rotation/trim/speed/mute) is saved
  in SharedPreferences and applied at playback. Never re-encode.
- Navigation has no dead-ends: see the diagram in `ui/App.kt`.

## Layout
- `MainActivity.kt` — edge-to-edge host.
- `edit/Edit.kt` — `Edit` params + `EditStore` (SharedPreferences, persisted URI grants).
- `edit/Framing.kt` — pure framing math (TextureView matrix, clamp, pinch pivot).
  The WallpaperService must reuse it so the wallpaper matches the preview.
- `edit/EditedPlayer.kt` — MediaPlayer applying trim loop / speed / mute + transform.
- `ui/App.kt` — Landing / Editor / Preview state machine, picker, back handling.
- `ui/LandingScreen.kt`, `ui/EditorScreen.kt`, `ui/Filmstrip.kt`, `ui/PreviewScreen.kt`.
- `ui/VideoTexture.kt` — TextureView host + lifecycle-bound player.
- `ui/Components.kt` — TopBar, Pill, Chip, Segmented, drawn glyphs.

## Toolchain (differs from BUILD.md where AGP 9 requires it)
- AGP 9.5.3, Gradle 9.9.3, Kotlin 2.5.0, Compose BOM 2026.12.00, compileSdk 37.2.
- AGP 9 has built-in Kotlin: do NOT apply `org.jetbrains.kotlin.android` in the app
  module and don't use `kotlinOptions {}`. KGP is declared in the root build only
  to pin the Kotlin version so it matches the Compose compiler plugin.
- Release is signed with the debug keystore for sideloading.

## Status
- Phase 1 (UI, v1 design): done, superseded by v2.
- Phase 1b (v2 design, editor, navigation): done.
- Phase 2: `VideoWallpaperService` (release MediaPlayer on `onVisibilityChanged(false)`),
  wallpaper.xml, manifest entry, "Set as wallpaper" → `ACTION_CHANGE_LIVE_WALLPAPER`.
  The wallpaper Surface has no setTransform: framing needs a small GL pass
  (SurfaceTexture → EGL quad with the `Framing` matrix). Trim/speed reuse `EditedPlayer` logic.
