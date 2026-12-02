# motionwall — UI/UX Design Brief (v2)

Replaces v1. The lime-on-black / dotted-empty-state direction is **dropped**.
New direction: calm, minimal, glacier-blue / white / navy. Fewer effects, better
colour, more restraint. The app should feel quiet and expensive, not flashy.

## The feeling
Minimal and composed — think iOS Notes / Things 3 calm, in a cool glacier palette.
Lots of white space, soft edges, type does most of the work. No decorative
animation for its own sake. The video is the only vivid thing on screen.

---

## Palette (use ONLY these — no other colours)
- **Canvas / background:** `#F5F9FC` (soft ice-white, a hint of blue)
- **Ink / primary text:** `#12263A` (navy)
- **Navy deep (primary CTA fill):** `#163A5F`, white text on it
- **Glacier (accent / active / highlights):** `#7FB5DD`
- **Glacier soft (chips, surfaces, trim track, selected states):** `#D7E8F4`
- **Hairline / divider:** `#E2ECF3`

Rules: white is the canvas, navy is the ink and the one strong action, glacier is
the supporting accent (sparingly). No pure black, no gradients except one
near-invisible tonal wash if ever needed. Shadows are soft and blue-tinted, never
grey or harsh.

(Optional dark mode later — skip for now, ship the light one.)

---

## Visual language
- Generous negative space. Rounded radii 24–28dp. No hard borders — separate with
  space or a single `#E2ECF3` hairline.
- Type: Inter or system geometric sans. Two or three sizes only: a quiet title, a
  large preview, small labels. Navy ink; glacier only for an active/selected label.
- **No dotted animation. No twinkling dots. No particle fields.** Removed.
- Buttons: soft, pill-shaped. Primary = navy fill + white text. Secondary = frosted
  white (semi-transparent white) with navy text, used over the video.

---

## Screens & flow (fix the dead-end — nav must always work)
Three states, and you can always move between them. No trapping the user.

**1. Landing / empty**
- Clean and still. A centred rounded placeholder viewport (thin `#E2ECF3`
  outline, soft glacier-soft `#D7E8F4` fill), a small play/▶ glyph in glacier, and
  one line in navy: **"Choose a video"**. A short glacier hint under it.
- Tap anywhere on the placeholder → system video picker.
- No motion here except a calm fade when things appear.

**2. Editor** (opens right after a video is picked, and reachable again via "Edit")
- The video fills a working frame. Controls below in a clean glacier panel.
- **Reframe:** pinch to zoom, drag to reposition inside a fixed screen-aspect crop
  frame. The frame shows how it'll sit as a wallpaper.
- **Trim:** a filmstrip with two glacier handles for start/end — sets the loop.
  Show the selected length.
- **More:** playback speed (0.5×–2×), rotate 90°, and a mute toggle (wallpapers
  play muted anyway, but keep the control).
- **Done** (navy pill) → Preview. A back arrow (top-left) → discard, return to
  landing.

**3. Preview**
- The edited video plays live in a tall rounded "device viewport" centred on the
  canvas, looped and muted, cropped exactly as the wallpaper will show it.
- Floating controls over the bottom of the preview, frosted-white pills, auto-hide
  after ~3s, reappear on tap:
  - **Change video** (frosted) → picker → Editor (THIS is the reselect fix)
  - **Edit** (frosted) → reopens Editor on the current video
  - **Set as wallpaper** (navy pill) → system live-wallpaper chooser
- A back arrow (top-left) → landing / empty state (the other dead-end fix).

Golden rule: from any screen the user can always (a) pick a different video,
(b) re-edit, and (c) get back to the start. Never a one-way door.

---

## Editing approach (engineering — keep it tiny & dependency-free)
Do **non-destructive** editing: store the edit as parameters (crop rect, zoom,
offset, trim start/end, speed, rotation) in SharedPreferences, and apply them at
playback — do NOT re-encode or export a new video file. This keeps the APK tiny,
avoids any video library, keeps full source quality, and is instant.
- Trim = seek to start, loop back at end.
- Speed = `MediaPlayer.setPlaybackParams(PlaybackParams().setSpeed())`.
- Crop/zoom/rotate = render the video on a `TextureView` with a transform matrix
  in the app preview; apply the same matrix in the `WallpaperService`'s surface.
- Still Compose + Material3 ONLY. No ExoPlayer, no FFmpeg, no editing libs.

---

## Motion (restrained — this is a calm app now)
- spring() for transitions, but **low/zero bounce** — calm, not bouncy.
- Video swap: soft crossfade, no hard cut.
- Button press: scale to ~0.97 + a light haptic. A confirm haptic on
  "Set as wallpaper".
- Controls fade/slide gently; honour reduced-motion (instant, no fades).
- Nothing loops or shimmers on its own. The video is the only thing that moves.

## Hard rules
- Palette above only. No lime, no black, no dotted animation.
- Nothing blocks the preview. The video is the star.
- Every screen has a way forward AND a way back. No dead-ends.
- 60/120fps smooth. Release APK still targets ~<5MB (v1 hit 824KB — keep it there).
