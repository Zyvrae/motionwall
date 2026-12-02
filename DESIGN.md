# motionwall — UI/UX Design Brief (v5)

> **v5 = targeted refinements on v4** (folded in below, marked "v5"): drawer from
> the right, editor/preview honour the sound toggle, leaner Landing with a real
> Current-wallpaper card, ~12% smaller UI, less white, one contour-line motif,
> Stretch-to-fill, snap guides, feathered blur seam. Everything else is v4.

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

## Logo = wordmark only
There is **no separate mark or icon graphic.** The identity is the **"motionwall"
wordmark**: Space Grotesk, lowercase, SemiBold (600), tight tracking (−2%), navy
`#0C1B48` on glacier (white only when knocked out of a video/dark frame).
- **Splash:** large, centred, with a small "live video wallpapers" tagline in Navy-62.
- **Landing header:** wordmark top-left at a confident size (25sp, v5), generous padding,
  `☰` on the right, pinned while the page scrolls (gains a soft lift + hairline once
  content slides under it). Designed, not a stock app bar.
- **Drawer header + About:** the wordmark, no icon.
- **Launcher icon:** typographic. A lowercase **"m"** cut from the same Space Grotesk
  SemiBold, navy on a glacier tile (adaptive icon; same glyph as the monochrome
  themed icon). Derived from the wordmark, not a separate graphic.
- The Android 12+ system splash shows a plain glacier field (no icon), so it hands
  straight over to the in-app wordmark splash.

## Typography
- **Display:** Space Grotesk (already bundled, 52KB) — wordmark, the one big line
  per screen, section titles, step numerals. Big and navy.
- **Body/UI:** system sans. Quiet under the display face.
- Four sizes max. No ALL-CAPS labels, no single-word colour accents, no eyebrow
  labels, no "→" on buttons, no monospace data labels.

---

## Launch sequence (FIX the video-flash + auto-restore)
1. **Splash / loading screen:** glacier field (subtle gradient), big navy
   "motionwall" wordmark centred with the "live video wallpapers" tagline under it.
   Holds for a **fixed ~900ms**, then **cross-fades** (dissolves) to Landing. No morph.
   The hand-off is driven by a fixed-time timer, **never** by an animation finishing,
   so it always advances, even with system animations off (scale 0) or throttled
   (HyperOS). Reduced-motion → same timing, the fade becomes an instant cut.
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
Pinned header: motionwall wordmark (top-left) · `☰` (opens drawer). Glacier field, scrollable body:
```
 motionwall                              ☰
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
   Current wallpaper                             ← v5: a real preview card (white)
   ┌───────────────────────────────────────┐
   │ ╭─────╮  Your wallpaper                 │   phone-shaped rounded thumbnail,
   │ │thumb│  my-clip                        │   name (display face),
   │ │     │  Trimmed · Fit with blur · 0.75× │   one-line status,
   │ ╰─────╯  [Manage] [Change]              │   two clear actions
   └───────────────────────────────────────┘
```
- **v5:** the "How it works" and "Settings" cards are gone from the Landing body;
  both stay in the drawer. Landing body = hero + headline + Choose a video +
  Current wallpaper. **Change** on the card is the one other way to the picker.
- **Only the "Choose a video" button opens the picker.** The hero frame is
  display-only (shows the current wallpaper muted, or the wordmark in white if none). Fixes
  the "two places to click" problem.
- Content runs below the fold → genuinely scrollable.

### Sidebar / drawer
**Slides in from the RIGHT (v5)**, the same side as `☰`, over a dimmed glacier scrim. Wordmark header (no icon), then:
**Home · My wallpaper · How it works · Settings · About.** Navy items on glacier,
current item marked with a navy bar. Clean, not a stock Material drawer.

### Preview
Glacier field, the phone-frame device viewport as hero, video looped,
cropped as the wallpaper will show. **v5: honours the edit's sound toggle** (sound on
→ you hear it here; the live wallpaper itself is always silent). Floating controls auto-hide ~3s:
**Change video** · **Edit** (Snow pills, navy text) · **Set as wallpaper** (navy
pill, white text). Back `‹` → Landing. **No haptics anywhere.**

### Editor — layout/controls UNCHANGED, re-skinned glacier + smarter blur
- Re-skin to the v4 palette (navy handles/outline on glacier). **v5:** the control
  panel is glacier-tinted glass, not a big white block.
- Keep reframe / trim / speed / rotate / mute as they are. Zoom **0.5×–5×**.
- **v5 sound:** the Sound on / Muted toggle is audible in the editor and preview.
- **v5 fit presets** on the Frame tab: **Fill · Fit with blur · Stretch**. Stretch
  fills the frame ignoring aspect ratio (per-video, non-destructive). Pinching a
  stretched video drops back to free framing.
- **v5 alignment:** dragging snaps the video's centre to the frame's centre lines,
  its edges to the frame edges, and the zoom to 1× / whole-video-fits. A light
  thirds grid and bright snap guides show only while a finger is down.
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
Glacier-tinted cards on glacier (v5), navy labels, navy controls:
- **Fit & blur:** Fit mode (Fill · Fit with blur · Stretch) · Blur intensity slider ·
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
- **v5 smooth seam:** no hard straight cut between sharp video and blur. Every
  edge of the sharp video that sits inside the frame feathers into the blur over a
  soft falloff (~7.5% of the frame's short side); where two feathered edges meet,
  the corner is rounded. Edges on the frame boundary stay crisp. The blurred
  region is clipped to the frame's rounded corners.

---

## v5 sizing, balance & decoration
- **Scale ~12% smaller** than v4: hero 34sp, title 19sp, body 15sp, label 13sp;
  pills 48dp (36dp compact), chips 34dp, segmented 38dp, page gutter 20dp, card
  radius 20dp. Header wordmark 25sp, splash 46sp.
- **Less white.** Pure white only for true content surfaces (Current-wallpaper
  card, device bezel, pills over video). Large panels (editor controls, settings
  groups, help cards) are **glacier-tinted glass**: Snow at ~38% over the field
  with a light edge. Navy carries more structure: selected chips, segmented
  thumbs, slider fills and toggles are navy.
- **One decorative motif:** soft topographic contour lines (two "peaks", nested
  gently irregular rings), Snow at ~10% opacity, behind the splash, the Landing
  header/hero field and the drawer. Never over video or content. Interpreted as
  elegant organic line-art rather than literal flowers; easy to swap.

---

## Motion (restrained, studio-level)
- One quiet moment: the splash wordmark dissolving into Landing on a fixed timer.
  Nothing else loops or shimmers.
- spring(), low/zero bounce, for screen changes, drawer, and video crossfade.
- **No haptics.** Honour reduced-motion (instant, no fades).

## Hard rules
- Glacier-dominant palette only. Navy is the accent, not the ground.
- One primary action per screen. No duplicate tap-targets.
- Always open to Landing; never flash the old video; no dead-ends.
- Native-resolution playback, no downscaling, no re-encode (non-destructive edits).
- 60/120fps. Release APK ~1MB (fine with the one bundled font).
