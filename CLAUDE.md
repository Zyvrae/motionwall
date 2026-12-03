# motionwall — project rules for Claude Code

A tiny, open-source Android app that turns any video into a live home-screen
wallpaper. Optimised for battery, RAM, and APK size. **DESIGN.md is the source of
truth for anything visual** (palette, screens, copy, motion). This file is the
engineering contract.

## Goal
Home-screen live video wallpaper: the chosen video plays on the home screen, muted
and looping, pausing/stopping when not visible. Pick → frame/trim → apply, plus a
help page and a settings page.

## Stack (keep it tiny)
- Kotlin, single module, Gradle KTS.
- Jetpack Compose + Material 3 **only**. No Coil/Glide/Lottie/ExoPlayer/FFmpeg or
  any other library. Thumbnails via `MediaMetadataRetriever`; playback via
  `MediaPlayer`; framing + blurred fill via the existing OpenGL ES 2 renderer
  (`edit/GlVideoRenderer.kt`) — one decoder drawn twice.
- One bundled asset only: **Space Grotesk** variable TTF (~52KB, OFL, Latin 300–700).
- minSdk 24. Release: `isMinifyEnabled=true`, `isShrinkResources=true`, R8 full
  mode. Target release APK ~1MB. See BUILD.md.

## Design = v4 "alpine / glacier" + v5 refinements (see DESIGN.md)
- **Glacier-dominant.** Glacier `#62A7EA` is the background field everywhere; Snow
  `#FFFFFF` for floating cards/space; **Navy `#0C1B48` is the accent only** —
  display type, wordmark, primary CTA. Support: Glacier-Light `#9AC8EE`,
  Glacier-Deep `#3E86CC`, Frost `#EAF2FB`, Navy-62 `rgba(12,27,72,.62)`, Hairline
  `rgba(12,27,72,.12)`.
- No navy-dominant backgrounds, no white/cream app bg, no lime, no gradient
  decoration beyond the subtle glacier field gradient, no ALL-CAPS eyebrows, no
  "→" on buttons.
- **No haptics anywhere.** (Removed in v4.)
- Logo = **wordmark only**: "motionwall", Space Grotesk SemiBold, lowercase, −2%
  tracking, navy on glacier. No mark/icon graphic anywhere. Launcher icon = lowercase
  "m" glyph from the same face, navy on a glacier tile.

## Screens (v4)
- **Splash/load:** navy wordmark + "live video wallpapers" tagline on glacier; after a
  **fixed ~900ms timer** (coroutine `delay`, never an animation-completion callback,
  so it works with system animations off) it cross-fades to Landing. No morph;
  reduced-motion → instant.
- **Landing:** scrollable (RAM pill under the Current-wallpaper card); `☰` top-right opens the drawer **from the right** (Home /
  My wallpaper / How it works / Settings / About); hero frame is **display-only**;
  "Choose a video" is the primary picker trigger; "Current wallpaper" preview card
  (thumbnail, name, status, Manage / Change). No How-it-works/Settings cards (v5).
- **Preview:** video hero in the device frame; Change video / Edit / Set as
  wallpaper; back → Landing.
- **Editor:** zoom 0.5×–5×; Frame tab has Fill / Fit with blur / Stretch presets and
  snap-to-centre/edge guides; panel is glacier-tinted, not white.
- **Sound:** editor + preview honour `Edit.muted` (media stream, transient audio
  focus). The live wallpaper service is always muted.
- **How it works:** full scrollable page — steps + tips + short FAQ.
- **Settings:** four groups + Performance — Fit & blur (mode + blur-intensity + dim sliders),
  Wallpaper dimming, Playback (speed / loop whole-vs-trimmed / double-tap),
  Where it plays (home / home+lock / pause-on-low-battery).

## Launch & state (v4 — important)
- App **always opens to Landing** via the splash. **Never** auto-navigate to
  Preview; **never** flash the previously-picked video. Clear transient
  preview/editor state on exit so every open is clean.
- The last video is reachable only via the "Current wallpaper" card / "My
  wallpaper" — a deliberate tap, not automatic.
- The set live-wallpaper persists on the home screen independently of what the app
  opens to.

## Editing model (non-destructive — never re-encode)
Store edits as parameters only (scale/zoom 0.5–5×, x/y offset, rotation, trim
start/end, speed, mute, stretch) in SharedPreferences and apply at playback. Fit mode, blur
intensity, background dim and wallpaper dim are app-wide `AppSettings` (Settings
page), also SharedPreferences, and reach the renderer as a `Look`. No new video file is written. Keep framing math in one reusable
place so the wallpaper service matches the preview exactly.
- Trim: seek to start, loop at end (min 0.5s). Speed: `setPlaybackParams`.
- **Blur fill:** below full-cover, draw a full edge-to-edge gaussian-blurred,
  scaled-to-cover (~110%), ~25%-dimmed copy of the same frame behind the sharp one,
  with a soft vignette. Never flat grey bands. Intensity user-controllable.
  Inner edges of the sharp video feather into the blur (rounded corners); the blur
  is clipped to the frame's rounded rect.

## Quality
Decode/render at the video's **native resolution**. No downscaling in preview or
wallpaper. No re-encode. Screen resolution is the only cap. 4K plays full-quality
(more battery).

## Battery & RAM (the whole point)
- `onVisibilityChanged(true)` → create + start. `onVisibilityChanged(false)` →
  **fully `release()`** the player.
- The wallpaper service runs in `android:process=":wallpaper"`. It must NOT read
  SharedPreferences: the app publishes `Edit` + `AppSettings` through
  `wallpaper/SharedConfig` (atomic file write) and the engine reads it on every visible.
  Its state goes back the same way (`WallpaperStatus`).
- No polling: timers only while there's work (trim loop: one post per pass; watchdog:
  1 s only while frames are expected; RAM ticker: 1 s only while Landing/Settings is resumed).
- Idle (hidden) ~2–5MB. Decoding on-screen ~40–100MB is normal/unavoidable; the win
  is full release when hidden. No background work, services, or wake locks while
  hidden.

## Navigation
No dead-ends: from anywhere the user can reselect, re-edit, and go back. Phone back
gesture mirrors on-screen back.

## Status
- ✅ v3 "alpine depth" (navy) build — superseded.
- ✅ **v4 redesign:** glacier-dominant re-skin, splash, scrollable landing +
  drawer, single picker action, Current-wallpaper card, full How-it-works page,
  Settings (4 groups), edge-to-edge blur + vignette, no haptics, always
  opens to Landing. Release APK ~1.01MB.
- ✅ **Splash hang fix + wordmark-only identity:** splash→Landing on a fixed 900ms
  timer + cross-fade (works with animations off); mark removed everywhere; "m"
  launcher icon; pinned wordmark header on Landing.
- ✅ **v5 refinements:** right-side drawer, audible sound toggle, leaner Landing +
  Current-wallpaper card, ~12% smaller UI, glacier-tinted panels, contour motif,
  Stretch-to-fill, snap guides, feathered blur seam.
- ✅ **Phase 2 / v1.0.0:** `VideoWallpaperService` (release-on-hidden, still-frame
  first, always muted) + `wallpaper.xml` + manifest; "Set as wallpaper" →
  `ACTION_CHANGE_LIVE_WALLPAPER` (chooser fallback for HyperOS), or just save when
  already active. Home-only / low-battery / double-tap honoured via `PlayPolicy`.
  HyperOS launchers can use double-tap to lock the screen; documented in Settings and
  How it works.
- ✅ **v1.0.0 hardening:** self-healing wallpaper (keyguard re-check 200/600/1200/2500 ms +
  USER_PRESENT; decoder restart with 300 ms/1 s/3 s backoff on error, 4 s prepare timeout,
  3 s stall watchdog; EGL surface retry 10×50 ms, lost surface → session rebuilt once), all
  logged as `Log.w("motionwall", …)`. Wallpaper in its own `:wallpaper` process reading
  `SharedConfig` (a file; prefs don't cross processes). Live RAM pill + Settings →
  Performance (VmRSS from /proc, 1 s, only while visible). Card status says why it's still.
  Trim loop is one timer per pass; still blur cached; no per-frame allocations.

## Testing
No emulator in the build container (no KVM). Wallpaper issues on a device:
`adb logcat -s motionwall` shows every recovery step. UI logic that doesn't need a GPU or
codec (e.g. the splash timeline) is covered by Robolectric JVM tests:
`./gradlew testDebugUnitTest` (test-only deps, never in the APK).
Device testing (gestures, portrait rotation through OpenGL, trim loop, blur fill,
playback, the wallpaper itself) is done by the user via sideload. Build the debug
APK to test first, then the shrunk release.

## Layout
- `MainActivity.kt` — edge-to-edge host.
- `edit/Edit.kt` — `Edit` params + `EditStore` (SharedPreferences, persisted URI grants).
- `edit/AppSettings.kt` — `AppSettings` + `SettingsStore`; `Look` (blur, bg dim, wallpaper dim).
- `edit/Framing.kt` — pure framing math (content matrix incl. stretch, gap test, contain/min zoom,
  clamp, pinch, snapping).
- `edit/GlVideoRenderer.kt` — EGL/GLES2: OES video at native res; edge-to-edge blurred fill
  (110% cover, 1/8 FBO, separable gaussian, vignette, rounded clip); feathered seam; wallpaper dim.
- `edit/EditedPlayer.kt` — MediaPlayer → renderer; trim loop, speed, mute, scrubbing; can render
  into a borrowed Surface (wallpaper), show a still, and go still/live (still = decoder released).
- `edit/StillCache.kt` — first trimmed frame, one small JPEG per edit in cacheDir (no black flash).
- `VideoWallpaperService.kt` — the live wallpaper engine; delegates lifecycle to `WallpaperController`.
- `wallpaper/PlayPolicy.kt` — pure "live or still?" decision (lock, battery, saver, user pause).
- `wallpaper/WallpaperController.kt` — pure engine lifecycle: open on visible+surface, release on
  hidden/destroyed, rebuild on config change, double-tap toggle.
- `wallpaper/WallpaperApply.kt` — is-active check + change/chooser intents + card status line.
- `wallpaper/SharedConfig.kt` — app → wallpaper config file (Edit + AppSettings), and
  `WallpaperStatus` (wallpaper → app: Live / Still / Released, reason, user-paused).
- `wallpaper/Recovery.kt` — pure `Backoff`, `StallWatch`, `KeyguardRecheck` + `Scheduler`.
- `diag/Diagnostics.kt` — VmRSS from /proc/<pid>/status for app + wallpaper, heaps, avail RAM.
- `ui/Performance.kt` — `rememberLive` (1 s ticker while resumed), `RamPill`, `PerformanceCard`.
- `res/xml/wallpaper.xml` + `res/drawable/wallpaper_thumb.xml` — picker entry.
- `ui/App.kt` — navigation (always starts at Landing), picker, back, drawer, splash.
- `ui/Splash.kt` — wordmark + tagline overlay; timeline (900ms hold, cross-fade) runs in `App.kt`.
- `ui/LandingScreen.kt` (+ Current wallpaper card), `ui/Drawer.kt`, `ui/PreviewScreen.kt`,
  `ui/EditorScreen.kt`, `ui/Filmstrip.kt`, `ui/HowItWorksScreen.kt`, `ui/SettingsScreen.kt`,
  `ui/AboutScreen.kt`.
- `ui/Components.kt` — TopBar, Pill, Chip, Segmented, Slider, Toggle, Card, DeviceFrame,
  Wordmark, MenuButton, glyphs. `ui/Contours.kt` — the decorative contour motif. `ui/Theme.kt` — palette, field gradient, type. `ui/Motion.kt` — springs.
- `res/font/space_grotesk.ttf` — Latin subset, variable wght 300–700 (OFL, see `licenses/`).
- `res/drawable/ic_launcher_foreground.xml` — the "m" glyph (Space Grotesk 600 outline). Android 12+
  system splash uses `splash_blank` (plain glacier).
- `src/test/.../SplashTest.kt` — Robolectric: splash reaches Landing with animator scale 0 and 1.
- `src/test/.../FramingTest.kt` — snapping, stretch, edit encode/decode back-compat.
- `src/test/.../PlayPolicyTest.kt`, `WallpaperControllerTest.kt` — play decision + card status;
  lifecycle with a fake session (no leaks, no double-create under flapping, rebuild-once).
- `src/test/.../RecoveryTest.kt` — backoff, stall watchdog, keyguard re-check (fake scheduler).
- `src/test/.../SharedStateTest.kt` — config/status encoding, VmRSS parsing.

## Versioning & workflow
- SemVer; `CHANGELOG.md` (Keep a Changelog). v0.5.0 = UI + editor + rendering
  (pre-wallpaper). **v1.0.0 = "Set as wallpaper" working (Phase 2).**
- One feature branch → one PR → squash-merge into `main` → tag.

## Toolchain (differs from BUILD.md where AGP 9 requires it)
- AGP 9.5.3, Gradle 9.9.3, Kotlin 2.5.0, Compose BOM 2026.12.00, compileSdk 37.2.
- AGP 9 has built-in Kotlin: do NOT apply `org.jetbrains.kotlin.android` in the app
  module and don't use `kotlinOptions {}`. KGP is declared in the root build only
  to pin the Kotlin version so it matches the Compose compiler plugin.
- Release is signed with the debug keystore for sideloading.
- Maven Central sometimes rate-limits the container (HTTP 429); just retry the build.
