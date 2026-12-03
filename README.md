<div align="center">

# motionwall

**Turn any video into a live wallpaper that only plays when you can see it.**

[![Release](https://img.shields.io/github/v/release/Zyvrae/motionwall?include_prereleases&color=62A7EA&label=release)](https://github.com/Zyvrae/motionwall/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-0C1B48)](LICENSE)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-62A7EA)
![APK ~1.5 MB](https://img.shields.io/badge/APK-~1.5%20MB-0C1B48)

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

motionwall is a small, open-source Android app. Pick a clip from your gallery, frame and trim it, and set it as your home-screen wallpaper. The video loops silently while your home screen is showing, it pauses the moment you open an app or turn the screen off and lets go of the player completely a second and a half later, so it costs nothing in the background. Coming back, it picks up where it left off, with no flash and no jump.

> **Status: v1.0.0.** Pick, frame, trim and set your video as a live wallpaper.

## Features

- **Frame it:** pinch to zoom from 0.5× to 5×, drag to position, and snap to centre and edges. Choose Fill, Fit with blur, or Stretch.
- **Trim it:** pick the exact section to loop with a filmstrip, minimum half a second.
- **Tune it:** playback speed from 0.5× to 2×, rotate in 90° steps, sound on or off while previewing.
- **Smart blur fill:** when a video is smaller than the screen, the gap fills with a soft blurred copy of the same video instead of black bars.
- **Full quality:** videos play at their original resolution. Nothing is compressed or re-encoded.
- **Smooth:** hardware decoding through Media3 ExoPlayer; trimmed loops repeat without a hitch, and on Android 11+ the screen's refresh rate follows the video's frame rate (smoother on 90/120 Hz phones, and cheaper).
- **Where it plays:** home screen only (the lock screen gets a still picture: a frame of your video framed the same way, or a photo you choose), or home and lock screen.
- **Settings:** blur strength, background and wallpaper dimming, default speed, loop mode, where it plays, pause on low battery, double-tap to pause.
- **See what it costs:** a live pill on the home page ("motionwall · 92 MB": the app and the wallpaper together) and a Performance section in Settings with the breakdown (app, wallpaper, Java and native heap), the wallpaper's state and, in small print, your phone's free RAM. Numbers refresh every second, only while you're looking at them.

## Built to sip battery

| When | What motionwall does |
|---|---|
| Home screen visible | Decodes and plays the video with hardware decoding |
| You open an app or turn the screen off | Pauses at once, then releases the player and GPU completely 1.5 s later (about 2–5 MB). It keeps one small picture of the last frame so coming back is seamless |
| In the background | Nothing: no services, no wake locks, no polling |

The wallpaper runs in its **own process**, separate from the app. It never carries the app's screens in memory, and the app itself can be closed completely while your wallpaper keeps playing.

Edits are stored as a few numbers (zoom, offset, trim points, speed) and applied while the video plays, so your original file is never touched and no copy is saved.

## Where it plays

Android shows one live wallpaper engine on both the home and lock screens unless the lock screen has a wallpaper of its own. motionwall uses that:

- **Home screen** (default): motionwall gives the lock screen its own still image, so the video only plays on your home screen. By default that image is a frame of your video, framed exactly like the wallpaper (blur fill and dimming included); Settings → Where it plays → **Choose lock screen image** lets you use any photo instead.
- **Home and lock**: motionwall removes that still image so the lock screen shows the live wallpaper too. If your phone keeps something else there, it opens the system wallpaper screen: tap **Set wallpaper** and choose **Home and lock screen**.

The Current-wallpaper card tells you where it's playing right now.

## Install

1. Download the latest APK from [Releases](https://github.com/Zyvrae/motionwall/releases).
2. Open it on your phone and allow installs from that source when Android asks.
3. On Xiaomi, Redmi and POCO phones (HyperOS / MIUI), turn on **Autostart** for motionwall so the wallpaper keeps running.

## FAQ

**Why is my wallpaper not moving?** It shows a still frame on purpose when:

- **Battery saver is on**, or the battery is at 15% or less and not charging (Settings → Pause on low battery).
- **You double-tapped to pause** (if Double-tap to pause is on). Double-tap again to play.

The Current-wallpaper card on the home page tells you which one applies. On HyperOS, the launcher may also use double-tap to lock the screen.

**Why is my lock screen a still picture?** That's Where it plays → Home screen (the default). Switch to Home and lock to play it there too, or choose your own lock screen image.

**Troubleshooting:** every self-repair (decoder restart, stall, surface rebuild) is logged. With USB debugging on, run `adb logcat -s motionwall` and include the output in your issue.

## Build from source

Requirements: JDK 17+ and the Android SDK (compileSdk 37.2).

```bash
git clone https://github.com/Zyvrae/motionwall.git
cd motionwall
./gradlew assembleDebug        # debug APK → app/build/outputs/apk/debug/
./gradlew testDebugUnitTest    # JVM tests (framing, splash, play policy, lifecycle, recovery)
```

## How it's made

- **Kotlin**, single module, **Jetpack Compose + Material 3**, plus **Media3 ExoPlayer** (core only) for playback. No image or animation libraries.
- ExoPlayer decodes in hardware into a small **OpenGL ES 2** pipeline. One decoder draws the sharp video and the blurred fill.
- **R8 full mode** and resource shrinking keep the release APK around 1.5 MB.
- Display type is [Space Grotesk](https://fonts.google.com/specimen/Space+Grotesk), bundled under the SIL Open Font License.

## Roadmap

- [x] v0.5.0 — app, editor, rendering pipeline
- [x] v1.0.0 — live wallpaper service and "Set as wallpaper", ExoPlayer playback, seamless resume, home-only / home-and-lock, double-tap to pause, live RAM display

See [CHANGELOG.md](CHANGELOG.md) for details.

## Contributing

Issues and pull requests are welcome. Branch off `main`, keep one change per pull request, and describe what you changed and how you tested it.

## License

[MIT](LICENSE) © 2026 Trishanth N. Space Grotesk is licensed under the [SIL Open Font License](licenses/SpaceGrotesk-OFL.txt).
