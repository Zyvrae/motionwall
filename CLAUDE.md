# motionwall — project rules for Claude Code

A tiny, open-source Android app that turns any video into a live home-screen
wallpaper. Optimised for battery, RAM, and APK size. See **DESIGN.md** for the
full look/UX — it is the source of truth for anything visual. This file is the
engineering contract.

## Goal
Home-screen live video wallpaper: the chosen video plays on the home screen,
muted and looping, pausing/stopping when not visible. A single-screen app to pick,
frame/trim, and apply a video, plus a how-to sheet.

## Stack (keep it tiny)
- Kotlin, single module, Gradle KTS.
- Jetpack Compose + Material 3 **only**. No Coil/Glide/Lottie/ExoPlayer/FFmpeg or
  any other library. Thumbnails via `MediaMetadataRetriever`; playback via
  `MediaPlayer`; framing via `TextureView` + transform matrix (app) and OpenGL
  (wallpaper service — see Phase 2).
- One bundled font: **Space Grotesk** (variable) for display; system sans for body.
  That's the only asset allowed to grow the APK.
- minSdk 24. Release: `isMinifyEnabled=true`, `isShrinkResources=true`, R8 full
  mode. Target release APK ~1MB (was 936KB before the font). See BUILD.md.

## Design (v3 — "alpine depth")
- Exact palette, nothing else: Abyss `#06102A`, Navy `#0C1B48`, Glacier `#62A7EA`
  (the one accent), Glacier-200 `#A9CDEE`, Snow `#EAF2FB`, Frost
  `rgba(234,242,251,.60)`, Hairline `rgba(165,205,238,.14)`.
- Deep navy-grounded, rich/editorial. No white/cream bg, no lime, no dotted
  animation, no gradient decoration, no ALL-CAPS eyebrows, no "→" on buttons.
- Full layout, screens, and copy are in DESIGN.md.

## Editing model (non-destructive — never re-encode)
Store the edit as parameters only (zoom/scale, x/y offset, rotation, trim
start/end, speed, mute) in SharedPreferences, and apply them at playback. No new
video file is ever written. Keep the framing math in one reusable place so the
wallpaper service matches the preview **exactly**.
- Trim: seek to start, loop at end (min loop 0.5s).
- Speed: `MediaPlayer.setPlaybackParams(...)`. Rotate: 90° steps.
- Zoom: ~0.5×–5×. Below full-cover (shrink), fill the uncovered area with a
  blurred, scaled-up copy of the same video behind it.

## Quality
Decode and render at the video's **native resolution**. No downscaling in the
preview or the wallpaper. Screen resolution is the only cap. Don't re-encode.

## Battery & RAM (the whole point)
- `onVisibilityChanged(true)` → create + start the player.
- `onVisibilityChanged(false)` → **fully `release()`** the player (not just pause).
- Idle (hidden) footprint ~2–5MB. While decoding on-screen ~40–100MB is normal and
  unavoidable (hardware decoder + surface) — a fixed "10MB while playing" is
  impossible; the win is releasing fully when hidden.
- No background work, no services running while hidden, no wake locks.

## Navigation (no dead-ends)
From any screen the user can always: pick a different video, re-edit, and go back
to the landing/empty state. Phone back gesture mirrors the on-screen back.

## Status
- ✅ UI (Landing, Preview), editor (reframe/trim/speed/rotate/mute), non-destructive
  edit model + framing math, nav fixes.
- ✅ v3 re-skin to alpine-depth palette + Space Grotesk, how-to sheet, zoom-out
  (0.5×–5×) + blurred fill, native-quality GL playback. Release APK ~980KB.
- ⬜ **Phase 2:** `VideoWallpaperService` (release-on-hidden), `wallpaper.xml` +
  manifest entry, and wiring "Set as wallpaper" to the system live-wallpaper
  chooser.

## Phase 2 note
The OpenGL step already exists: `edit/GlVideoRenderer` renders any output
`Surface` with the saved framing + blurred fill. The app feeds it a TextureView's
surface; the wallpaper service should feed it `SurfaceHolder.surface` (clear colour
Abyss) and drive a MediaPlayer the same way `EditedPlayer` does. Create both on
`onVisibilityChanged(true)`, release both on `false`.

## Testing
No emulator in the build container (no KVM), so builds are compile-verified only.
Device testing (gestures, trim loop, playback, haptics, the wallpaper itself) is
done by the user via sideload. Build a debug APK to test first, then the shrunk
release.

## Layout
- `MainActivity.kt` — edge-to-edge host.
- `edit/Edit.kt` — `Edit` params + `EditStore` (SharedPreferences, persisted URI grants).
- `edit/Framing.kt` — pure framing math (content matrix, gap test, clamp, pinch pivot).
- `edit/GlVideoRenderer.kt` — EGL/GLES2: OES video at native res + blurred fill (1/8-size
  FBO, separable gaussian). Shared by app and (Phase 2) wallpaper.
- `edit/EditedPlayer.kt` — MediaPlayer → renderer; trim loop, speed, mute, scrubbing.
- `ui/App.kt` — Landing / Editor / Preview state machine, picker, back, help sheet.
- `ui/LandingScreen.kt`, `ui/PreviewScreen.kt`, `ui/EditorScreen.kt`, `ui/Filmstrip.kt`,
  `ui/HelpSheet.kt`.
- `ui/Components.kt` — TopBar, Pill, Chip, Segmented, DeviceFrame (+ glow), glyphs.
- `ui/Theme.kt` — palette + type; `ui/Motion.kt` — springs, press scale, haptics.
- `res/font/space_grotesk.ttf` — Latin subset, variable wght 300–700 (OFL, see `licenses/`).

## Toolchain (differs from BUILD.md where AGP 9 requires it)
- AGP 9.5.3, Gradle 9.9.3, Kotlin 2.5.0, Compose BOM 2026.12.00, compileSdk 37.2.
- AGP 9 has built-in Kotlin: do NOT apply `org.jetbrains.kotlin.android` in the app
  module and don't use `kotlinOptions {}`. KGP is declared in the root build only
  to pin the Kotlin version so it matches the Compose compiler plugin.
- Release is signed with the debug keystore for sideloading.
- Maven Central sometimes rate-limits the container (HTTP 429); just retry the build.
