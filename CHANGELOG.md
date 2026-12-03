# Changelog
All notable changes to motionwall are documented here. Format based on
Keep a Changelog; this project follows Semantic Versioning.

## [Unreleased]

## [1.0.0] - 2026-12-03
### Added
- `VideoWallpaperService`: the edited video as a live home-screen wallpaper, drawn by the
  same `EditedPlayer` + `GlVideoRenderer` pipeline (same `Edit` + `Look`) as Preview.
  Always muted.
- "Set as wallpaper": opens the system live-wallpaper screen with motionwall preselected
  (`ACTION_CHANGE_LIVE_WALLPAPER`); the live-wallpaper list (with a hint) only if that
  screen doesn't exist on the phone. If motionwall is already the wallpaper it just saves
  ("Wallpaper updated"). Back from the system screen, it re-checks shortly after (the
  engine starts asynchronously); if motionwall still isn't the wallpaper, the card / Preview
  say so with a small "Open wallpaper list" button. The list is never opened by itself
- Still frame: the first trimmed frame is cached once per edit and drawn instantly
  through the same pipeline on a cold start, then cross-faded to live video
- Seamless resume: before the wallpaper lets go of its player it keeps the last frame
  (half size, ~2.6 MB in memory, kept exactly as read back) and the position; the next
  time it's shown it draws that frame at once, starts the decoder at exactly the same
  spot and cross-fades to it, so the motion continues instead of jumping
- Where it plays (Settings): **Home screen** (default) or **Home and lock**
  - Home screen never touches the lock screen: no writes, no clearing, no work on app
    open or on edit/settings changes. It shows whatever the phone puts there
  - Home and lock: "Set as wallpaper" opens the system wallpaper screen with a hint to
    choose "Home and lock screen" until the lock screen shows motionwall (read-only check,
    `getWallpaperInfo(FLAG_LOCK)` on Android 14+)
  - Optional, explicit and confirmed ("This replaces your current lock-screen
    wallpaper"): "Put a still of this video on the lock screen" (a full-resolution frame
    framed like the wallpaper by the same renderer) and "Choose lock screen image" (a
    photo, centre-cropped). These two taps are the only lock-screen writes
    (`SET_WALLPAPER`)
- Pause on low battery / battery saver (read when becoming visible, no receiver) and
  double-tap to pause
- Frame pacing: every video frame is presented at the time ExoPlayer scheduled it for
  (`eglPresentationTimeANDROID` with the frame's timestamp) instead of whenever the GL
  thread got to it, so frames land on even vsyncs; plus, on Android 11+, the wallpaper
  surface asks for the video's frame rate (`Surface.setFrameRate`, fixed source)
- Edits and settings reload on the wallpaper's next visible; no re-apply needed
- Wallpaper picker entry: thumbnail, description, settings → app
- Live RAM display: the headline is motionwall's own memory, app + wallpaper process
  together ("motionwall · 92 MB" pill on Landing, "motionwall uses 92 MB" in Settings →
  Performance) with a breakdown (app, wallpaper, Java heap, native heap), the wallpaper's
  state (Live / Still / Paused / Released) and the phone's free RAM as a small line.
  Measured as PSS from /proc/<pid>/smaps_rollup (falls back to VmRSS), so shared pages
  aren't counted twice; once a second, only while that screen is open
- The Current-wallpaper card says why the wallpaper is still ("Paused · battery
  saver", "Paused · low battery", "Paused · double-tap the home screen to play") or
  where it plays ("Playing on your home screen", "Playing on your home and lock
  screen", "… · tap Set as wallpaper to add the lock screen")
- Unit tests for the play decision, the lifecycle (grace-period release, cancel on a
  quick return, resume hand-off, a 500-step show/hide storm), clip/resume math,
  retry/backoff, stall detection, PSS/VmRSS parsing and the shared config, and the
  lock-screen rule (with Home screen, opening the app and changing settings never write
  to the lock screen; only the confirmed action does), "is active" (system or a live engine,
  stale pid, old status files) and Set as wallpaper (never opens the list by itself), the
  decoder filter, the thermal decision, the resolution/fps note, and the memory/status plumbing
  (status encoding, pid/heartbeat liveness, CPU parsing, approximate-figure flags)

### Changed
- Playback is Media3 ExoPlayer (core module only) instead of MediaPlayer, feeding the
  same OpenGL renderer. Trim loop = `ClippingMediaSource` + repeat-one (near-seamless;
  the manual seek loop is gone), speed = `PlaybackParameters`, and when muted or in the
  wallpaper the audio track is disabled so audio isn't decoded at all (the wallpaper's
  player has no audio renderer at all). Buffers sized for local files (2–4 s, at most
  16 MB) instead of ExoPlayer's streaming defaults (up to 50 s / ~130 MB)
- Battery: hidden → paused at once, then decoder and GL/EGL fully released 1.5 s later
  (a quick return just resumes). Surface destroyed or engine dead → released at once.
  No wake locks, background work or receivers while hidden.
- All GL work for every renderer runs on one shared thread, in order, so a new session
  can never overlap one that is still letting go of the surface
- Nothing is ever shown without content: no buffer is presented until a still or a
  video frame is ready, and the wallpaper's clear colour is black
- Settings copy explains where it plays and the low-battery rule and notes that some
  launchers (HyperOS) use double-tap to lock the screen
- The wallpaper runs in its own process (`:wallpaper`), so it never holds the app's UI
  in memory and the app can be closed fully. The app publishes the edit + settings to a
  small file (written atomically) that the wallpaper reads each time it's shown.
- Renderer: redraws only when something changed; the still frame's blurred fill is
  computed once and reused (same quality); no per-frame allocations or uniform lookups

- Heat, without lowering quality:
  - Hardware decoding only: a decoder selector drops the platform's software decoders
    (`OMX.google.*`, `c2.android.*`) whenever a hardware decoder exists for the format (software
    stays only as the last resort). Settings → Performance shows the decoder and "Hardware" or
    "Software"
  - Live blur fill: the blurred background is refreshed at most ~30 times a second (every 2nd frame
    of a 60 fps clip); the sharp video still updates every frame. Its buffer stays at 1/8 size
    (unchanged), and it's still skipped entirely when the video covers the screen
  - "Pause when the phone gets hot" (Settings, on by default, Android 10+): while the wallpaper is
    visible it listens to the thermal status; SEVERE or worse → the still, until it's back to
    MODERATE. Card: "Paused · cooling down"
  - Preview / Editor note when a clip is heavier than the phone's own screen or above 30 fps, e.g.
    "This video is 4K, but your screen is 720p. It will look the same in 720p and use far less
    battery and heat." The video is never changed
  - Performance → Last wallpaper session: resolution, frame rate, decoder, length and motionwall's
    average CPU (from /proc/self/stat at the session's start and end; no polling)

### Fixed
- RAM display on ColorOS (showed 209 MB): smaps_rollup is blocked there, and the VmRSS fallback
  counts shared framework / GPU-driver pages in full. Now each process measures its own real
  memory (PSS, `Debug.getMemoryInfo`): the app every 2 s while Landing/Settings is open, the
  wallpaper on show/hide, state changes and every 10 s while playing, written to its status
  file (with its peak while playing). Labelled "Real memory (PSS)"; any figure that still had to
  use a fallback is marked "approx." with a plain note
- "Wallpaper: Not running" on ColorOS (getRunningAppProcesses hides the process): running = the
  status file's pid is our `:wallpaper` process in /proc, or a heartbeat from the last 25 s
- "Not set as your wallpaper yet" while motionwall WAS the wallpaper (HyperOS, where
  `WallpaperManager.getWallpaperInfo()` doesn't report it): "is active" now also trusts
  the engine itself. A real (non-preview) engine records active + its process id in the
  wallpaper status file on create and on every visibility change, and inactive on destroy;
  the app counts that only while that `:wallpaper` process is alive (so a killed process
  can't leave a stale "active"). Used everywhere: card status, Set as wallpaper, Where it plays
- After setting the wallpaper the app opened the default live-wallpaper list: the
  "came back within 1.5 s" heuristic and the automatic list launch are gone
- RAM: the Landing hero decoded the video live in the app process (the pill read
  "motionwall · 241 MB" on a device). Landing now shows the cached still of the edit
  (the first trimmed frame, ~1 MB, framed, blurred-filled and dimmed like the wallpaper)
  with no player at all; the Current-wallpaper card reuses it. Video plays in the app only
  in Preview and the Editor; their player is released when you leave the screen, and its
  decoder is released while the app is in the background (it picks up at the same spot).
  Every in-app player uses the same small local-file buffers as the wallpaper (2–4 s, ≤16 MB)
- Blue flash on screen-on, a delay and "cut" on unlock, stuck after rapid on/off, a
  stuck lock screen and choppy playback (device test): fixed by the resume frame, the
  grace-period release, the single GL thread, no empty presents, ExoPlayer and
  frame pacing above. The keyguard-based "still while locked" logic is gone:
  the engine plays wherever the system shows it
- Stall watchdog no longer restarts variable-frame-rate clips (e.g. screen recordings)
  that legitimately go seconds without a new frame: it watches frames and the clock
- The handed-over resume frame is no longer kept alive next to the new session
- The wallpaper heals itself, and logs each recovery (`adb logcat -s motionwall`):
  - Decoder errors are no longer swallowed: the player is released and restarted where
    it was with backoff (300 ms, 1 s, 3 s; reset after a frame). Also restarted when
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
