# Removing a logo's plain background

**Status:** Active (amended 2026-12-07, slice 2: the "already transparent" rule dropped) · **Date:** 2026-12-07 · **Issue:** [#252](https://github.com/shockrifle/loyscan/issues/252)

Many logos found online sit on a white (or other plain) box, which shows as a box on the tile's brand colour, and
the #240 treatments ([[2026-11-26-logo-treatments]]) only look right on a transparent logo: the Outline rings the whole
box. **Remove background** cuts the box away and saves the result as a new logo file. The owner settled the choices
below on 2026-12-07, before planning (`/refine`). [[store-logo]] describes the behaviour.

## Context

A treatment is a column applied to the decoded logo at draw time; the logo file is never changed by one. Setting a
new logo (`StoreRepository.setLogo`) deletes the file it replaces and sets the treatment the contrast check chose.

## Options considered

- **Where the result lives.** (a) A new logo file, saved as a crop is, the original kept as a staged copy so it can be
  undone until the screen is left; (b) a "background removed" column applied at draw time, undoable at any time but
  needing a schema change and the cache keys, widget, backup and archive to follow; (c) both files kept for good.
- **Applied at once with Undo, or previewed first.** The tolerance slider the owner asked for needs a live preview, so
  the cut opens a panel with Cancel and Apply, and Apply can still be undone.
- **A fixed tolerance or a slider.** A slider, from the owner, for logos a fixed value cuts too much or too little.
- **Where the edge is.** The picture's own edge is transparent for a logo framed zoomed out in the crop, with clear
  bars around its white box. Filling through clear pixels from that edge would also treat the outer colour of a logo
  that is already transparent as its background. Slice 1 guarded against that with a rule (more than half of the box
  edge clear: nothing to cut, the action disabled); the owner dropped the rule in slice 2 (below).

## Decision

- (a): the cut is a new logo file. Treatments stay columns, and the logo file is still never changed by one.
- The cut is a pure function over the logo's pixels (`backgroundCut` in `app/src/main/java/com/bdaniel/loyscan/ui/LogoBackground.kt`):
  - **The edge** is that of the box around the non-clear pixels. Only an all-clear picture has nothing to cut: a logo
    already on transparency is cut all the same (slice 2, below).
  - **The background colour** is the most common colour among the edge's opaque pixels, even without a majority. The
    owner chose to cut anyway rather than refuse a logo with no dominant colour (a photo crop): Undo is there.
  - **The fill** takes the pixels within the tolerance (CIE76 ΔE in CIELAB, as Recolour measures) connected to the
    edge through such pixels or clear ones, so a white letter inside the logo stays.
  - **The soft edge**: a pixel next to the cut, within tolerance + 10, keeps opacity rising linearly with its distance.
    Its colour is un-mixed (the background's share taken out), so no pale fringe stays on a dark tile. Only that one
    ring ramps, so a pale shape inside the band keeps its middle (plan critic, before the code).
- The slider runs from ΔE 0 to 40 and starts at 10. That removes a white box with compression noise and keeps light
  greys; Recolour's 25 would eat them.
- Applying it re-runs the #240 contrast check, as for a new logo: the treatment becomes the check's choice, without an
  Outline. Undo restores the picture and the treatment it had.

## Why

- A new file keeps the draw path, the widget, the backup and the schema as they are: the file *is* the logo. Undo
  until the screen is left is all the issue asked for. The column (b) would have been a schema migration and six
  surfaces for an undo that lasts forever.
- The box edge makes the one case the issue was written for, a wordmark framed zoomed out, work.

## Amendment: slice 2 (2026-12-07)

The owner chose, while the new-store form's slot was refined, to drop the "more than half of the box edge clear" rule
on both screens: **Remove background** is enabled whenever there is a logo, and the cut runs on any logo it can read.
The reason was not recorded beyond the owner's choice. A logo that can't be read, or is all clear, opens the panel
with no preview and Apply disabled.

- **Consequence, accepted by the owner:** on a logo already on transparency the background colour is the logo's own
  edge colour (the only opaque one on its box edge), so a single-colour logo is cut to nothing at the default
  tolerance. The owner chose to let that be applied (Undo brings it back) rather than disable Apply for an empty cut;
  `LogoBackgroundTest.aSingleColourLogoOnTransparency_isCutToNothing` and
  `StoreLogoViewModelTest.aLogoAlreadyOnTransparency_isCutToNothing_andThatCanBeApplied` pin it.
- **The new-store form** (#188) offers the same panel. Its held logo is a temporary file the form owns, so Apply keeps
  that file itself as the original for Undo (`undoLogo` in the form's saved state) instead of a staged copy; Create
  deletes it once the store is saved with the cut. [[store-logo]] has the rules.

## Consequences

- Once the screen is left, the original is gone; to get it back, the user picks the picture again.
- The new-store form's logo slot has the same panel (slice 2, amendment above).
