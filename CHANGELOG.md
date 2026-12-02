# Changelog
All notable changes to motionwall are documented here. Format based on
Keep a Changelog; this project follows Semantic Versioning.

## [Unreleased]
### Planned
- VideoWallpaperService: apply the edited video as a live home-screen wallpaper
- Wire "Set as wallpaper" to the system live-wallpaper chooser
- Full decoder release when the wallpaper is hidden (battery)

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
