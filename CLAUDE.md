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
- Jetpack Compose + Material 3, plus **Media3 ExoPlayer** — `androidx.media3:media3-exoplayer`
  only (no UI, DASH/HLS or extension modules) — the **one** allowed playback library.
  No Coil/Glide/Lottie/FFmpeg or any other library. Thumbnails via `MediaMetadataRetriever`;
  playback via ExoPlayer → `setVideoSurface(renderer input)`; framing + blurred fill via the
  OpenGL ES 2 renderer (`edit/GlVideoRenderer.kt`) — one decoder drawn twice.
- One bundled asset only: **Space Grotesk** variable TTF (~52KB, OFL, Latin 300–700).
- minSdk 24. Release: `isMinifyEnabled=true`, `isShrinkResources=true`, R8 full
  mode. Release APK ~1.5MB (ExoPlayer + Guava after R8). See BUILD.md.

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
- **Landing:** hero = the cached still of the current edit (StillCache, framed/blurred/dimmed
  like the wallpaper) — **no player on Landing**; scrollable ("motionwall · N MB" pill under the Current-wallpaper card); `☰` top-right opens the drawer **from the right** (Home /
  My wallpaper / How it works / Settings / About); hero frame is **display-only**;
  "Choose a video" is the primary picker trigger; "Current wallpaper" preview card
  (thumbnail, name, status, Manage / Change). No How-it-works/Settings cards (v5).
- **Preview:** video hero in the device frame; Change video / Edit / Set as
  wallpaper; back → Landing. In-app players exist only in Preview / Editor: released when
  the screen leaves, decoder released on ON_STOP (resumes at the same position).
- **Editor:** zoom 0.5×–5×; Frame tab has Fill / Fit with blur / Stretch presets and
  snap-to-centre/edge guides; panel is glacier-tinted, not white.
- **Sound:** editor + preview honour `Edit.muted` (media stream, transient audio
  focus). The live wallpaper service is always muted.
- **How it works:** full scrollable page — steps + tips + short FAQ.
- **Settings:** four groups + Performance — Fit & blur (mode + blur-intensity + dim sliders),
  Wallpaper dimming, Playback (speed / loop whole-vs-trimmed / double-tap),
  Where it plays (home / home+lock, lock screen image / pause-on-low-battery).

## Launch & state (v4 — important)
- App **always opens to Landing** via the splash. **Never** auto-navigate to
  Preview; **never** flash the previously-picked video. Clear transient
  preview/editor state on exit so every open is clean.
- The last video is reachable only via the "Current wallpaper" card / "My
  wallpaper" — a deliberate tap, not automatic.
- The set live-wallpaper persists on the home screen independently of what the app
  opens to.

## "Set as wallpaper" & "is active"
- **Is active** = `getWallpaperInfo()` names our component → yes; names ANOTHER component → no;
  null → the NON-preview engine's last `WallpaperStatus.active` (written on create / every status
  write, `active=false` only in onDestroy). No age or pid limit: if ColorOS kills `:wallpaper`, the
  system rebinds it because it's still the wallpaper. Exception: the engine stores
  `getWallpaperId(FLAG_SYSTEM)` (API 24+, no permission) with active=true; if the system's
  current id is known and differs → not set (another wallpaper was set; onDestroy may never
  have reached us). `getWallpaperId` throws / reports none → the rule without ids. pid / heartbeat are only for the
  Performance "running" line. HyperOS / ColorOS don't report live wallpapers through
  WallpaperManager. Always go through `WallpaperApply.isActive` (`WallpaperStatus.isActive` is
  the pure rule).
- Not active → `ACTION_CHANGE_LIVE_WALLPAPER` with our component; `ACTION_LIVE_WALLPAPER_CHOOSER`
  ONLY as the `ActivityNotFoundException` fallback inside `SetFlow`. **No UI path to the list**
  (no "Open wallpaper list" button anywhere). On return, re-check at 0.5 / 1.5 / 3 / 5 s and on
  every ON_RESUME while a set is pending, each logged `Log.w("motionwall", …)`; active → clear at
  once (never sticky). Not active → card "Not set yet" + a "Set as wallpaper" text button (same
  change intent) (`SetFlowTest`, `NoAutoChooserTest`).

## Editing model (non-destructive — never re-encode)
Store edits as parameters only (scale/zoom 0.5–5×, x/y offset, rotation, trim
start/end, speed, mute, stretch) in SharedPreferences and apply at playback. Fit mode, blur
intensity, background dim and wallpaper dim are app-wide `AppSettings` (Settings
page), also SharedPreferences, and reach the renderer as a `Look`. No new video file is written. Keep framing math in one reusable
place so the wallpaper service matches the preview exactly.
- Trim: `ClippingMediaSource(start, end)` + `REPEAT_MODE_ONE` (min 0.5s); no manual seek
  loop. Scrubbing switches to the unclipped source. Speed: `PlaybackParameters`. Muted /
  wallpaper: `setTrackTypeDisabled(AUDIO)` so audio is never decoded.
- **Blur fill:** below full-cover, draw a full edge-to-edge gaussian-blurred,
  scaled-to-cover (~110%), ~25%-dimmed copy of the same frame behind the sharp one,
  with a soft vignette. Never flat grey bands. Intensity user-controllable.
  Inner edges of the sharp video feather into the blur (rounded corners); the blur
  is clipped to the frame's rounded rect.

## Quality
Decode/render at the video's **native resolution**. No downscaling in preview or
wallpaper. No re-encode. Screen resolution is the only cap. 4K plays full-quality
(more battery).

## Priorities (current)
The **home screen must be flawless**: no lag, glitch, flash, freeze or stall. The lock
screen is best-effort. Keep it simple: prefer removing code to adding it. Release APK up to
2 MB is fine.

## Battery & RAM (the whole point)
- "Always release", invisibly (`WallpaperController`, all on the engine's main thread):
  - Hidden → **pause at once**; **fully release** player + GL/EGL `GRACE_MS` (1.5 s) later.
    Shown again inside that window → just resume (no rebuild). Surface destroyed / engine
    destroyed → release at once.
  - Before releasing: keep the last frame (`snapshot()`: glReadPixels, half-res ARGB kept
    bottom-up as read, ~2.6 MB, in memory) + the position. Next show: draw that frame
    full-screen, start ExoPlayer at EXACTLY the position (no key-frame snapping: the frame
    covers the catch-up), cross-fade to live on the first decoded frame. The controller
    drops its reference once handed over.
    The `StillCache` first-trim still is only for a true cold start (or a changed edit).
  - **Never present a frame without content**: no `eglSwapBuffers` until a still, resume
    frame or video frame is there. Wallpaper clear colour is **black**, never glacier.
  - All GL for every renderer runs on **one** shared thread (`edit/GlThread`), FIFO, with
    `makeCurrent()` before any GL — overlapping sessions are impossible.
  - Frame pacing: each video frame is presented with `eglPresentationTimeANDROID(frame
    timestamp)` (= ExoPlayer's vsync-aligned release time). API 30+:
    `Surface.setFrameRate(videoFps × speed, FIXED_SOURCE)` on the wallpaper surface
    (ExoPlayer's own frame-rate strategy is OFF). Render only on new frames; no per-frame
    allocations.
  - ExoPlayer for local files: `DefaultLoadControl` 2–4 s / ≤16 MB (not the streaming
    defaults). The wallpaper's player has NO audio renderer; in-app, muted = audio track off.
  - Stall watchdog progress = frames + playback position (VFR clips can go seconds without
    a frame).
- **Where it plays** (Settings): "Home screen only" (default) / "Home and lock screen", honoured
  engine-side by `PlayPolicy` (`homeOnly && locked → Locked` still). Kept minimal:
  - Home screen only: `isKeyguardLocked` read at visible + ONE re-check 300 ms later (no polling,
    no ladder). Locked → resume frame / still, NO decoder. A USER_PRESENT + SCREEN_OFF receiver
    is registered only while visible AND locked; USER_PRESENT → live from the exact saved
    position with the cross-fade (same session, no rebuild).
  - Home and lock screen: plays wherever the system shows it. No "choose Home and lock" hint.
  - Hidden still = pause at once + release after 1.5 s. The app window is opaque (no
    `windowShowWallpaper`), so the app never keeps the wallpaper visible.
  - **Lock screen writes = opt-in only, never automatic.** Neither mode writes the lock screen:
    no setBitmap, no clear, no work on app open or on edit/settings changes
    (`LockScreenRuleTest` enforces it).
  - The ONLY lock-screen writes are two explicit, confirmed Settings taps through
    `LockScreenWriter`: "Put a still of this video on the lock screen" (screen-size frame
    rendered by the same renderer) and "Choose lock screen image" (photo, centre-cropped).
- The wallpaper service runs in `android:process=":wallpaper"`. It must NOT read
  SharedPreferences: the app publishes `Edit` + `AppSettings` through
  `wallpaper/SharedConfig` (atomic file write) and the engine reads it on every visible.
  Its state goes back the same way (`WallpaperStatus`).
- No polling: timers only while there's work (grace release: one post; watchdog:
  1 s only while frames are expected; RAM ticker: 2 s only while Landing/Settings is resumed;
  wallpaper heartbeat: 10 s only while live).
- RAM shown to the user is motionwall's own real memory (PSS), app + wallpaper, each measured
  by its own process with `Debug.getMemoryInfo` (works on every OEM; ColorOS blocks smaps_rollup):
  app every 2 s while Landing/Settings is resumed; wallpaper on show/hide, state changes and every
  10 s while live (heartbeat), written to `WallpaperStatus` with its peak. Wallpaper "running" =
  status pid is our `:wallpaper` in /proc OR heartbeat < 25 s (never getRunningAppProcesses).
  Fallbacks (smaps_rollup, then VmRSS) are marked "approx." with a plain note; precise → no note.
- Heat: `Decoders.hardwareFirst` drops software decoders (OMX.google.*, c2.android.*) when a
  hardware one exists; live blur refreshed ≤ ~30 Hz (`LIVE_BLUR_MIN_NS`); thermal listener only
  while visible, SEVERE+ → still until MODERATE (`PlayPolicy.hot`, "Pause when the phone gets
  hot", default on); `VideoNote` in Preview/Editor compares against the phone's real screen
  (never changes the video); last-session stats (res, fps, decoder, avg CPU from /proc/self/stat
  start/end, no polling).
- Hidden, after the grace period: decoder, GL/EGL and buffers gone; the process is at its idle
  baseline plus the ~2.6 MB resume frame. Decoding on-screen ~40–100MB (1080p–4K) is normal; the win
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
- ✅ **v1.0.0 playback + lifecycle rework** (device test: blue flash, unlock cut, stuck after
  rapid on/off, choppy, stuck lock screen): Media3 ExoPlayer (clipping + repeat-one, audio
  track disabled when muted); 1.5 s grace release with resume frame + position and
  cross-fade; no empty presents, black clear; one shared GL thread; `setFrameRate` on API 30+;
  keyguard logic removed; RAM headline = motionwall total (PSS). Release APK ~1.5MB.
- ✅ **ColorOS heat + RAM:** self-measured PSS in both processes, pid/heartbeat liveness,
  "approx." notes; hardware-only decoding, ≤30 Hz live blur, thermal pause, resolution/fps note
  vs the real screen, last-session stats.
- ✅ **HyperOS fixes:** "is active" from the engine itself (status file + pid); no automatic
  live-wallpaper list after Set as wallpaper; Landing hero is a still (no player in the app on
  Landing), in-app decoder released in the background.
- ✅ **Home-screen hardening + opt-in lock screen:** frame pacing via presentation timestamps;
  exact resume seek; local-file buffers; no audio renderer in the wallpaper; VFR-safe stall
  watchdog; full-precision resume frame. Lock screen never touched automatically (auto
  sync removed); two explicit, confirmed actions only. Release APK ~1.55MB.
- ✅ **ColorOS RAM + "is active" + Where it plays:** wallpaper re-measures PSS on every open and
  full release (+ a 2 s settle re-measure), so the pill shows the idle figure once Released;
  Performance shows the app's breakdown (`getMemoryStats`: Java / native / graphics / code / other).
  In-app players use 1–2 s / ≤8 MB buffers (wallpaper keeps 2–4 s / ≤16 MB); filmstrip thumbnails
  are small RGB_565 and recycled on dispose; `eglReleaseThread` on teardown. "Is active" trusts
  the engine's last status until its onDestroy (or the system names another wallpaper); re-checks at
  0.5/1.5/3/5 s + ON_RESUME. "Open wallpaper list" removed. Home screen only = still while the
  keyguard is up, live on USER_PRESENT from the exact position.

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
  (110% cover, 1/8 FBO, separable gaussian, vignette, rounded clip); feathered seam; wallpaper dim;
  resume "cover" frame + cross-fade; `snapshot()`; never presents without content.
- `edit/GlThread.kt` — the one process-wide GL thread all renderers share.
- `edit/Clip.kt` — pure trim → clip math and where a resumed session starts inside it.
- `edit/EditedPlayer.kt` — ExoPlayer → renderer; clipped loop, speed, mute (audio track off),
  scrubbing; can render into a borrowed Surface (wallpaper), show a still / resume frame, go
  still/live (still = decoder released); error/stall recovery with backoff; reports frame rate.
- `edit/StillCache.kt` — first trimmed frame, one small JPEG per edit in cacheDir (no black flash).
- `VideoWallpaperService.kt` — the live wallpaper engine; delegates lifecycle to `WallpaperController`.
- `wallpaper/PlayPolicy.kt` — pure "live or still?" decision (battery, saver, user pause; no lock
  rule) + card status from `Placement` (home only / home + lock / lock not us).
- `wallpaper/WallpaperController.kt` — pure engine lifecycle: open on visible+surface, pause on
  hidden + release after the grace period, resume hand-off, rebuild on config change, double-tap.
- `wallpaper/LockScreen.kt` — `LockScreenWriter` (the only lock-screen writes: explicit, confirmed
  "still of this video" / "chosen photo").
- `wallpaper/WallpaperApply.kt` — `isActive` (system OR live engine) + change/chooser intents + card
  status line + `HandlerScheduler`.
- `wallpaper/SetFlow.kt` — pure Set-as-wallpaper flow: change intent, list only if it's missing,
  re-checks at 0.5/1.5/3/5 s + on resume (logged), never sticky, never opens the list otherwise.
- `wallpaper/SharedConfig.kt` — app → wallpaper config file (Edit + AppSettings), and
  `WallpaperStatus` (wallpaper → app: Live / Still / Paused / Released, reason, user-paused).
- `wallpaper/Recovery.kt` — pure `Backoff`, `StallWatch` + `Scheduler`.
- `edit/Decoders.kt` — hardware-first `MediaCodecSelector`, software-name test, `isHardware`.
- `edit/VideoNote.kt` — pure "heavier than your screen / above 30 fps" note.
- `diag/Diagnostics.kt` — app PSS (Debug), wallpaper PSS from its status (smaps_rollup / VmRSS
  fallbacks flagged approx.), liveness, decoder, last session, CPU-tick parsing, heaps, device RAM.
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
  lifecycle with a fake session + `FakeScheduler` (grace release, quick-return cancel, resume
  hand-off, show/hide storm, no leaks/double-create, rebuild-once). `ClipTest` — clip/resume math.
- `src/test/.../RecoveryTest.kt` — backoff, stall watchdog.
- `src/test/.../SharedStateTest.kt` — config/status encoding, PSS/VmRSS parsing, motionwall total.
- `src/test/.../HeatTest.kt` — decoder filter, resolution/fps note; `PlayPolicyTest` thermal
  hysteresis; `SharedStateTest` status fields, liveness, CPU parsing, approx flags;
  `DiagnosticsReadTest` (Robolectric) status file → Performance figures.
- `src/test/.../SetFlowTest.kt`, `NoAutoChooserTest.kt` — Set as wallpaper never opens the list;
  late engine start still counts; resume re-checks, not sticky; list only on ActivityNotFound;
  "Not set yet" card offers "Set as wallpaper" (change intent), never a list button.
- `src/test/.../LockScreenRuleTest.kt` — Robolectric: motionwall active + Home screen → app open and
  settings changes never write the lock screen; only the confirmed action does (fake writer).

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
