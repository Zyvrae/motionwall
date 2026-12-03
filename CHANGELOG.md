# Changelog
All notable changes to motionwall are documented here. Format based on
Keep a Changelog; this project follows Semantic Versioning.

## [Unreleased]

## [1.0.0] - 2026-12-03
### Added
- `VideoWallpaperService`: the edited video as a live home-screen wallpaper, drawn by the
  same `EditedPlayer` + `GlVideoRenderer` pipeline (same `Edit` + `Look`) as Preview.
  Always muted.
- "Set as wallpaper": opens the system live-wallpaper screen with motionwall preselected,
  falls back to the live-wallpaper list (with a hint) where that's ignored (e.g. HyperOS);
  if motionwall is already the wallpaper it just saves ("Wallpaper updated").
- Still frame: the first trimmed frame is cached once per edit and drawn instantly
  through the same pipeline, then swapped for live video, so there's no black flash
- Service-only settings now work: home only (still while locked, no decoding),
  pause on low battery / battery saver (read when becoming visible, no receiver),
  double-tap to pause
- Edits and settings reload on the wallpaper's next visible; no re-apply needed
- Wallpaper picker entry: thumbnail, description, settings → app
- Live RAM display: a small pill on Landing ("RAM · app … · wallpaper …") and a
  Performance group in Settings (app and wallpaper RAM, Java and native heap,
  wallpaper state Live / Still / Released, the phone's available RAM). Measured from
  /proc/<pid>/status (VmRSS) once a second, only while that screen is open
- The Current-wallpaper card says why the wallpaper is still: "Paused · battery
  saver", "Paused · low battery", "Home only · lock screen shows a still frame"
- Unit tests for the play decision, the release-on-hidden lifecycle, retry/backoff,
  stall detection, the keyguard re-check schedule, VmRSS parsing and the shared config

### Changed
- Battery: the decoder and GL/EGL are fully released when the wallpaper is hidden,
  its surface is destroyed or the engine dies. No wake locks, background work or
  receivers while hidden.
- Settings copy explains the lock-screen and low-battery rules and notes that some
  launchers (HyperOS) use double-tap to lock the screen
- The wallpaper runs in its own process (`:wallpaper`), so it never holds the app's UI
  in memory and the app can be closed fully. The app publishes the edit + settings to a
  small file (written atomically) that the wallpaper reads each time it's shown.
- Trim loop: one timer per pass, due at the trim end ((end − position) / speed) and
  re-armed after each seek, instead of a 30 ms poll for as long as the player existed;
  never armed for untrimmed videos
- Renderer: redraws only when something changed; the still frame's blurred fill is
  computed once and reused (same quality); no per-frame allocations or uniform lookups

### Fixed
- "Sometimes stuck when the screen turns on": the wallpaper now heals itself, and logs
  each recovery (`adb logcat -s motionwall`):
  - Keyguard handoff: while still only because of the lock screen, the decision is
    re-run at 200 / 600 / 1200 / 2500 ms as well as on unlock, so a missed unlock
    broadcast (HyperOS can flap visibility mid-unlock) can't leave it frozen
  - Decoder errors are no longer swallowed: the player is released and restarted from the
    trim start with backoff (300 ms, 1 s, 3 s; reset after a frame). Also restarted when
    prepare takes over 4 s or no new frame arrives for 3 s while playing
  - EGL: creating the window surface is retried (10 × 50 ms) while a previous owner lets
    go of it; a lost surface (bad surface / native window, context lost) rebuilds the
    session once. Renderer setup never fails silently

## [0.5.0] - 2026-12-02
### Added
- Single-activity Compose app: splash, Landing (scrollable + right drawer), Preview
- Non-destructive editor: reframe (zoom 0.5–5×, drag, alignment guides), trim,
  speed, rotate, stretch-to-fill, mute
- OpenGL ES 2 rendering pipeline; native-resolution playback
- Feathered blurred fill behind shrunk videos
- Glacier/navy "alpine" design system; Space Grotesk wordmark identity
- Settings: fit & blur, wallpaper dimming, playback, where-it-plays
- How it works page; About page

### Notes
- Release APK ~1.0 MB (Compose + Material3 only, R8 full mode, resource shrinking)
- Live-wallpaper service not yet implemented — "Set as wallpaper" is inert until v1.0.0
