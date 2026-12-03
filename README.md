<div align="center">

# motionwall

**Turn any video into a live wallpaper that only plays when you can see it.**

[![Release](https://img.shields.io/github/v/release/Zyvrae/motionwall?include_prereleases&color=62A7EA&label=release)](https://github.com/Zyvrae/motionwall/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-0C1B48)](LICENSE)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-62A7EA)
![APK ~1 MB](https://img.shields.io/badge/APK-~1%20MB-0C1B48)

</div>

<p align="center">
  <img src="docs/screenshots/landing.png" width="200" alt="Landing screen">&nbsp;
  <img src="docs/screenshots/preview.png" width="200" alt="Preview screen">&nbsp;
  <img src="docs/screenshots/editor.png" width="200" alt="Editor screen">&nbsp;
  <img src="docs/screenshots/settings.png" width="200" alt="Settings screen">
</p>
<p align="center">
  <img src="docs/screenshots/drawer.png" width="200" alt="Navigation drawer">&nbsp;
  <img src="docs/screenshots/howitworks.png" width="200" alt="How it works page">
</p>

motionwall is a small, open-source Android app. Pick a clip from your gallery, frame and trim it, and set it as your home-screen wallpaper. The video loops silently while your home screen is showing, and the player is fully released the moment you open an app or turn the screen off, so it costs nothing in the background.

> **Status: v0.5.0 (pre-release).** The app, editor and rendering are done. Setting the video as your actual wallpaper arrives in **v1.0.0**. Until then, "Set as wallpaper" doesn't do anything yet.

## Features

- **Frame it:** pinch to zoom from 0.5× to 5×, drag to position, and snap to centre and edges. Choose Fill, Fit with blur, or Stretch.
- **Trim it:** pick the exact section to loop with a filmstrip, minimum half a second.
- **Tune it:** playback speed from 0.5× to 2×, rotate in 90° steps, sound on or off while previewing.
- **Smart blur fill:** when a video is smaller than the screen, the gap fills with a soft blurred copy of the same video instead of black bars.
- **Full quality:** videos play at their original resolution. Nothing is compressed or re-encoded.
- **Settings:** blur strength, background and wallpaper dimming, default speed, loop mode, home vs home + lock screen, pause on low battery.

## Built to sip battery

| When | What motionwall does |
|---|---|
| Home screen visible | Decodes and plays the video with hardware decoding |
| You open an app or lock the screen | Releases the player completely, using about 2–5 MB |
| In the background | Nothing: no services, no wake locks, no polling |

Edits are stored as a few numbers (zoom, offset, trim points, speed) and applied while the video plays, so your original file is never touched and no copy is saved.

## Install

1. Download the latest APK from [Releases](https://github.com/Zyvrae/motionwall/releases).
2. Open it on your phone and allow installs from that source when Android asks.
3. On Xiaomi, Redmi and POCO phones (HyperOS / MIUI), turn on **Autostart** for motionwall so the wallpaper keeps running.

## Build from source

Requirements: JDK 17+ and the Android SDK (compileSdk 37.2).

```bash
git clone https://github.com/Zyvrae/motionwall.git
cd motionwall
./gradlew assembleDebug        # debug APK → app/build/outputs/apk/debug/
./gradlew testDebugUnitTest    # JVM tests (framing math, splash timing)
```

## How it's made

- **Kotlin**, single module, **Jetpack Compose + Material 3** and nothing else. No image, video or animation libraries.
- **MediaPlayer** for hardware-decoded playback, rendered through a small **OpenGL ES 2** pipeline. One decoder draws the sharp video and the blurred fill.
- **R8 full mode** and resource shrinking keep the release APK around 1 MB.
- Display type is [Space Grotesk](https://fonts.google.com/specimen/Space+Grotesk), bundled under the SIL Open Font License.

## Roadmap

- [x] v0.5.0 — app, editor, rendering pipeline
- [ ] v1.0.0 — live wallpaper service and "Set as wallpaper"
- [ ] Lock-screen playback and double-tap to pause

See [CHANGELOG.md](CHANGELOG.md) for details.

## Contributing

Issues and pull requests are welcome. Branch off `main`, keep one change per pull request, and describe what you changed and how you tested it.

## License

[MIT](LICENSE) © 2026 Trishanth N. Space Grotesk is licensed under the [SIL Open Font License](licenses/SpaceGrotesk-OFL.txt).
