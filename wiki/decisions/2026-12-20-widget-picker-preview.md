# The widget picker's preview: two made-up tiles, drawn by hand

**Status:** Active · **Date:** 2026-12-20 · **Issue:** [#155](https://github.com/shockrifle/loyscan/issues/155)

The launcher's widget picker shows the widget at its default 2×2 size: one column of two made-up cards' initials tiles
on the widget's background, the second cut at the bottom. From Android 12 it is a layout (`previewLayout`), before it a
vector picture (`previewImage`). Both are drawn by hand after the widget; tests hold the tiles' shape and the colours to
the widget's.

## Context

The provider declared no preview, so the picker showed a blank placeholder (an Android 12L tablet, 2026-11-12). A
preview can't reuse the widget's Glance composables: `previewLayout` is a plain RemoteViews layout the launcher inflates
without running the app, and `previewImage` is a drawable. minSdk is 29, so Android 10 and 11 need the picture.

## Options considered

- **What it shows:** one column of two tiles, as the widget at 2×2 (chosen); two columns of four, wider than the default
  size; one tile.
- **What a tile shows:** made-up initials over a short label on a made-up brand colour, like a real tile without a logo
  (chosen); initials alone, which need no translation but look empty. A real store's name or logo is ruled out: the
  repository is public ([[2026-11-23-public-repository]]).
- **Before Android 12:** a vector picture of the same tiles, without text (chosen; text can't be drawn in a vector); a
  PNG rendered from the widget, exact but a binary nothing keeps in step; none, leaving the placeholder there.
- **Two tiles don't fit a 2×2 widget's height** (about 110–180dp; a tile is 102dp tall or more): cut the second at the
  bottom as the widget's own grid does (chosen); one tile; squashed tiles of another shape than the widget's.

## Decision

The owner's choices while planning #155 (2026-12-20), the first option each time. `res/layout/widget_preview.xml` shapes
its tiles with the widget's own tile sizer (`res/layout/widget_tile.xml`'s two transparent pictures) and lets its
column run past the preview's bottom, so a tile is cut, not squashed. The background's colours copy Glance's default
widget background, which is private to Glance. The made-up cards are "GM", Groceries / Élelmiszer, green, and "BN",
Books / Könyvek, purple; their initials are no catalogue store's.

## Why

The preview should look like what the user gets at the size the picker adds it at, and show that it is a list of cards.
A vector is text, reviewable, and needs no rendering step; the old Android versions it serves are few.

## Consequences

- Only the tiles' shape and the colours are held to the widget by tests (`WidgetPreviewTest`); a change to the
  widget's text size, padding or tile face isn't caught there and must be copied by hand ([[widget-preview]]).
- How a launcher shows the preview (its size, its scaling) wasn't checked on a device: [#347](https://github.com/shockrifle/loyscan/issues/347),
  a `needs-field-check` follow-up of #155.
