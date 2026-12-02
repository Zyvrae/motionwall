# motionwall — UI/UX Design Brief (v4)

Full redesign. v3 was navy-dominant and generic — **wrong**. New direction matches
the reference poster: **glacier-blue dominant, white for space, navy only as the
bold accent.** Bright, editorial, alpine, studio-level. Think a premium ski-brand
app (Powder magazine meets Linear/Arc polish), not a dark utility app.

Read this fully — screens changed (splash, scrollable landing + sidebar, full
How-it-works page, Settings). The editor keeps its layout/controls, re-skinned.

---

## Identity
motionwall turns any video into a living wallpaper. The app is a bright glacier
field; the video is the hero "photograph" dropped onto it, like the gondola photo
on the POWDER cover. Big confident navy display type, generous white space, one
strong accent action. Calm and expensive, not busy.

---

## Palette — glacier dominant (exact hexes, nothing else)
- **Glacier** `#62A7EA` — THE background field, used everywhere as the base
- **Glacier-Light** `#9AC8EE` — top of the subtle field gradient / light surfaces
- **Glacier-Deep** `#3E86CC` — bottom of the gradient, pressed states, depth
- **Snow** `#FFFFFF` — floating cards/sheets, breathing space, text on navy
- **Frost** `#EAF2FB` — soft off-white surface alt
- **Navy** `#0C1B48` — display type, wordmark, **primary CTA fill**, key icons
- **Navy-62** `rgba(12,27,72,0.62)` — secondary text on glacier
- **Hairline** `rgba(12,27,72,0.12)` — dividers

Richness comes from: a **very subtle glacier gradient** (Light at top → Deep at
bottom) so the field is never flat, **white cards floating** on it with soft
blue-tinted shadows, and **bold navy type**. Navy is the accent — the wordmark,
headings, and the one primary button per screen. Not a navy app with blue bits;
a glacier app with navy ink.

---

## Logo / mark (NEW — make a simple vector)
A rounded-rect "screen" with a triangle inside that reads as both a **play ▶ and a
mountain ▲** — motion + alpine in one ownable mark. Navy on glacier, or white
knocked out. Pairs with the "motionwall" wordmark in Space Grotesk. Use the mark
on the splash, the drawer header, and the launcher icon.

## Typography
- **Display:** Space Grotesk (already bundled, 52KB) — wordmark, the one big line
  per screen, section titles, step numerals. Big and navy.
- **Body/UI:** system sans. Quiet under the display face.
- Four sizes max. No ALL-CAPS labels, no single-word colour accents, no eyebrow
  labels, no "→" on buttons, no monospace data labels.

---

## Launch sequence (FIX the video-flash + auto-restore)
1. **Splash / loading screen:** glacier field (subtle gradient), the mark +
   big navy "motionwall" wordmark, centred — poster-style. Holds briefly, then the
   wordmark **shrinks and moves up to become the Landing top-bar wordmark** (shared
   element morph). Minimal, rich, ~0.8–1s. Reduced-motion → instant, no morph.
   Doubles as the load screen while the app warms up.
2. **Always opens to Landing.** NEVER auto-navigate to Preview. NEVER flash the
   previously-picked video. Clear transient preview/editor state on exit so every
   open is clean.
3. The last video now lives as a deliberate **"Current wallpaper" card** on Landing
   (and under "My wallpaper" in the drawer) — reachable by a tap, never a pop-up.
4. The actual set live-wallpaper keeps running on the home screen independently —
   that's the product working, and it's separate from what the app opens to.

---

## Screens

### Landing — scrollable, with a sidebar, ONE action
Top bar: `☰` (opens drawer) · motionwall wordmark. Glacier field, scrollable body:
```
 ☰   motionwall
 ┌─────────────────────────────────────────┐
 │              ╭───────────────╮            │   ← phone-frame hero on glacier,
 │              │   video /      │           │     white/navy edge, soft shadow.
 │              │   sample       │           │     DISPLAY ONLY — not a picker.
 │              ╰───────────────╯            │
 └─────────────────────────────────────────┘
   Live wallpapers.                              ← big navy Space Grotesk
   Any video, framed how you want.               ← Navy-62

   [  Choose a video  ]                          ← navy pill, THE only picker trigger
 ‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥‥  (scroll)
   Current wallpaper                             ← white card, thumbnail + "Manage"
   ┌───────────────────────────────────────┐
   │ [thumb]  my-clip.mp4        Manage →   │
   └───────────────────────────────────────┘
   How it works                                  ← white card → full page
   Settings                                      ← white card → Settings
```
- **Only the "Choose a video" button opens the picker.** The hero frame is
  display-only (shows the current wallpaper muted, or a still mark if none). Fixes
  the "two places to click" problem.
- Content runs below the fold → genuinely scrollable.

### Sidebar / drawer
Slides from the left over a dimmed glacier scrim. Mark + wordmark header, then:
**Home · My wallpaper · How it works · Settings · About.** Navy items on glacier,
current item marked with a navy bar. Clean, not a stock Material drawer.

### Preview
Glacier field, the phone-frame device viewport as hero, video looped + muted,
cropped as the wallpaper will show. Floating controls auto-hide ~3s:
**Change video** · **Edit** (Snow pills, navy text) · **Set as wallpaper** (navy
pill, white text). Back `‹` → Landing. **No haptics anywhere.**

### Editor — layout/controls UNCHANGED, re-skinned glacier + smarter blur
- Re-skin to the v4 palette (navy handles/outline on glacier, white panels).
- Keep reframe / trim / speed / rotate / mute as they are. Zoom **0.5×–5×**.
- No haptics.

### How it works — FULL page (not the little sheet), detailed + scrollable
White cards on glacier, navy headings. Richer than v3:
- The 3 steps, each expanded with a sentence or two and a small visual.
- **Tips:** keep loops short (5–15s) for battery; portrait vs landscape framing;
  very high-res uses more battery; **enable Autostart for motionwall** on HyperOS
  so it keeps running (one line on where); it pauses in apps and stops when hidden.
- **Short FAQ:** Why does it stop inside apps? Does it drain battery? Can I use any
  video? Why muted? Plain active-voice answers.

### Settings — ALL FOUR groups
White rows/cards on glacier, navy labels, Glacier-Deep controls:
- **Fit & blur:** Fit mode (Fill/crop · Fit with blur) · Blur intensity slider ·
  Background dim slider.
- **Wallpaper dimming:** an overlay/brightness slider so the video sits darker
  behind home-screen icons (icons stay readable).
- **Playback:** default speed · loop whole video vs trimmed section · double-tap to
  pause toggle.
- **Where it plays:** Home only · Home + lock screen · Pause on low battery toggle.

---

## Smarter blur fill (fix the grey bands)
When a video is shrunk below full-cover, the background must be a proper blurred
extension of the SAME video — never flat grey:
- Heavily gaussian-blur (GL) a scaled-to-**cover** copy (≈110%) of the live video
  frame, dim it ~25%, draw it edge-to-edge behind the sharp foreground.
- The grey band = the blur layer isn't covering the full frame; fix so it always
  fills completely and samples real video pixels.
- Add a soft inner vignette so the blurred field melts into the frame edge.
- Blur intensity is user-controllable (ties to Settings → Fit & blur).

---

## Motion (restrained, studio-level)
- One orchestrated moment: the splash wordmark morphing into the header. Nothing
  else loops or shimmers.
- spring(), low/zero bounce, for screen changes, drawer, and video crossfade.
- **No haptics.** Honour reduced-motion (instant, no morph, no fades).

## Hard rules
- Glacier-dominant palette only. Navy is the accent, not the ground.
- One primary action per screen. No duplicate tap-targets.
- Always open to Landing; never flash the old video; no dead-ends.
- Native-resolution playback, no downscaling, no re-encode (non-destructive edits).
- 60/120fps. Release APK ~1MB (fine with the one bundled font).
