# motionwall — UI/UX Design Brief (v3)

Replaces v2. v2 was too airy/washed-out. New direction: **rich, deep, editorial
— "alpine depth."** A cold premium navy surface where the living video is the only
bright, moving thing. Think a high-end ski/alpine brand app, not a light minimal
notes app.

Keep the **editor as it is** (v2) except for the one zoom change below. This brief
is mostly about the *look*, the landing/preview, a help section, and two
functional fixes.

---

## Design identity
motionwall turns any video into a living wallpaper. Ground the whole look in that:
cold, deep, glacial — the UI is the still frozen surface, the video is the light
and motion inside it. Confident and quiet, lots of dark space, one glowing accent.

---

## Palette — use ONLY these (exact hexes from the reference)
- **Abyss** `#06102A` — deepest ground, app background base
- **Navy** `#0C1B48` — primary surface / raised panels / ink on light
- **Glacier** `#62A7EA` — THE accent. Primary action, active states, the brand
  glow. Spent sparingly, never as a flat fill behind everything.
- **Glacier-200** `#A9CDEE` — secondary/muted accent, secondary active
- **Snow** `#EAF2FB` — primary text on dark
- **Frost** `rgba(234,242,251,0.60)` — secondary text / hints
- **Hairline** `rgba(165,205,238,0.14)` — the only divider

Richness comes from the **two navy layers** (Abyss base + Navy raised) giving real
depth, plus Glacier used boldly in exactly one or two places per screen — not from
gradients or decoration. No pure black, no white backgrounds, no lime.

---

## Typography (this is where the "rich" personality lives)
- **Display:** bundle **Space Grotesk** (variable, ~100KB — pushes APK to ~1MB,
  still tiny). Cold, geometric, modern — perfect for the wordmark and big lines.
  Used for the wordmark and the one hero statement per screen.
- **UI / body:** system sans (Roboto) — keeps size down, stays quiet under the
  display face.
- Do NOT: accent a single word in a different colour, use ALL-CAPS labels, or put
  tracked-out eyebrow labels above headings. Let the display face carry weight
  through size and the two navy layers, not gimmicks.
- Type scale: wordmark / hero statement (large, Space Grotesk) · section title ·
  body · small label. Four sizes, no more.

---

## Screens & flow (nav must always work — keep v2's fixes)

### Landing — make it feel like a *product*, not a placeholder
Left-aligned editorial text block, one centred hero frame. Deep Abyss background.
```
 motionwall                                  (?)     ← small wordmark + help icon
 ┌───────────────────────────────────────────────┐
 │                                                 │
 │             ╭─────────────────╮                 │
 │             │                 │   ← phone-shaped hero frame,
 │             │  device         │     soft Glacier edge-glow on Navy,
 │             │  viewport       │     a quiet looping sample inside
 │             │                 │     (or a frosted "ready" state)
 │             ╰─────────────────╯                 │
 │                                                 │
 │   Live wallpapers.                              │   ← Space Grotesk, Snow
 │   Any video, framed how you want.               │   ← Frost, smaller
 │                                                 │
 │   [  Choose a video  ]                          │   ← Glacier pill, confident
 └───────────────────────────────────────────────┘
```
One memorable element: the glowing glacier-edged device frame. Everything else
quiet. Tap the frame OR the pill → picker.

### Preview
- The edited video plays live in the same phone-shaped device frame, hero-centred
  on Abyss, looped + muted, cropped exactly as the wallpaper will show it.
- Controls float over the bottom of the frame, auto-hide ~3s, frosted-navy pills:
  **Change video** · **Edit** (both secondary) · **Set as wallpaper** (Glacier, primary).
- Back arrow (top-left) → Landing. Help icon (top-right) stays.
- Golden rule stays: from anywhere you can reselect, re-edit, and go back. No
  dead-ends. Phone back gesture mirrors the arrow.

### Editor — UNCHANGED from v2, except:
- **Add zoom-OUT / shrink.** Current zoom is 1×–5×; extend to roughly **0.5×–5×**
  so the user can shrink the video smaller than the frame.
  - When the video is smaller than full-cover, fill the uncovered area with a
    **blurred, scaled-up copy of the same video** behind it (the premium look —
    like portrait videos on IG/YouTube). My recommended default; alternative is a
    solid Navy fill. Say which you want.
  - Re-skin the editor to the v3 palette (Glacier handles/outline, Navy panels,
    Snow text), but keep its layout and controls as they are.

### How-to / help section (NEW)
A clean sheet reached from the `(?)` icon. This genuinely *is* a sequence, so
numbered steps are right here:
```
 How motionwall works

 1  Pick a video        Choose any clip from your gallery.
 2  Frame and trim it   Zoom, move, cut it to the loop you want.
 3  Set as wallpaper    It plays on your home screen, muted.

 Good to know
 • It pauses in apps and fully stops when hidden, to save battery.
 • On this phone, allow motionwall to autostart so it keeps running.
```
Plain, active-voice copy. Navy panels on Abyss, one Glacier numeral per step.
Keep it to one screen — no walls of text.

---

## Two functional requirements (NEW)
1. **Same quality as uploaded.** Decode and display the video at its **native
   resolution** — no downscaling in the preview OR the wallpaper, and no
   re-encode (editing is already non-destructive, so quality is untouched). Only
   the screen's own resolution caps what's visible. For a 4K source, keep the
   quality but it's fine to note it uses more battery.
2. **Shrink/zoom-out** in the editor, with the blurred-fill behind — see Editor
   above.

---

## Motion (restrained — the app is frozen, the video moves)
- One orchestrated moment on landing: the hero frame's glacier glow settles in
  once on open. Nothing else loops or shimmers.
- spring(), low/zero bounce, for screen changes and video swaps (soft crossfade).
- Button press: scale ~0.97 + light haptic; confirm haptic on "Set as wallpaper".
- Honour reduced-motion: instant, no fades, glow static.

## Hard rules
- Exact palette only. Two navy layers for depth. Glacier is precious — one or two
  uses per screen.
- No white/cream backgrounds, no lime, no dotted animation, no gradient decoration,
  no ALL-CAPS eyebrows, no "→" on buttons, no identical stacked cards.
- Every screen: a way forward and a way back. No dead-ends.
- Native-quality playback. 60/120fps. Release APK target still ~1MB (fine with the
  one bundled font), well under 5MB.
