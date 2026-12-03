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
- Unit tests for the play decision and the release-on-hidden lifecycle

### Changed
- Battery: the decoder and GL/EGL are fully released when the wallpaper is hidden,
  its surface is destroyed or the engine dies. No wake locks, background work or
  receivers while hidden.
- Settings copy explains the lock-screen and low-battery rules and notes that some
  launchers (HyperOS) use double-tap to lock the screen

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
