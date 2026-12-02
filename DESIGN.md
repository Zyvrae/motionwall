# motionwall — UI/UX Design Brief

## The feeling
Premium, minimal, "the app IS the wallpaper." The calm of Things 3, the
edge-to-edge confidence of Arc, the buttery motion of Telegram. One screen,
almost no chrome, everything revolving around a live, breathing video preview.
NOT generic Material: no stock cards, no default FAB, no grey outlined boxes.

## Tech (premium feel + small size)
- Jetpack Compose + Material 3. Single Activity, single screen.
- Dependencies: Compose + Material3 ONLY. No Coil/Glide/etc.
  (video thumbnails via MediaMetadataRetriever — no library).
- Keep it tiny: R8 full mode, resource shrinking, isMinifyEnabled=true.
  Release APK target < ~5MB.

## Visual language
- OLED-true-black background (#000). Content floats on it.
- ONE accent colour only (electric lime #C3F53C or your pick), used sparingly —
  the primary action and nothing else.
- Generous negative space. Big rounded radii (28–32dp). No hard borders.
- Type: Inter or a geometric sans. Two sizes: a quiet title, a large preview.

## The one screen
- **Hero:** the selected video plays LIVE, in a tall rounded "device viewport"
  centred on black, looping + muted — a real preview of the wallpaper.
- **Empty state (no video yet):** a softly animated placeholder (slow gradient
  shimmer or a drifting dot field) with one line: "Choose a video" — inviting,
  not a grey box.
- **Actions (float over the preview, auto-hide after a beat):**
  - subtle "Change video" (ghost/text button)
  - primary "Set as wallpaper" — an elegant accent pill, not a FAB.

## Motion (what sells it — real springs, never linear)
- Everything animates with spring(): calm (low bounce) for layout, a touch of
  bounce for the primary button.
- Chosen video scale-and-fades into the preview (shared-element style).
- Swapping videos = smooth crossfade, never a hard cut.
- Button press: scale to ~0.96 + subtle haptic. Haptic on "Set as wallpaper".
- Controls fade/slide in on tap, fade out when idle.
- Honour reduced-motion / animator scale = 0.

## Hard rules
- No stock Material cards, no default FAB, no grey outlined inputs.
- Nothing blocks the preview. The video is always the star.
- 60/120fps smooth — no jank on any transition.
