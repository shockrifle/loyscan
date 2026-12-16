# Widget tiles get their shape from their real width too

**Status:** Active · amends [[2026-11-25-widget-tile-height-from-its-real-width]] (the tile's shape, the layout sizes) ·
**Date:** 2026-12-16 · **Issue:** [#236](https://github.com/shockrifle/loyscan/issues/236)

A widget tile is square up to 120dp of width, then 120dp tall until the card's ratio is taller than that (from 190.3dp,
120 × 85.60 / 53.98), then at the card's ratio. Its real width decides it, whatever layout the launcher shows; the
layout picks only the columns.

## Context

Since #216 a tile's height followed its real width, but its shape, square or card, was picked from the width of the
layout the launcher showed. A launcher that shows a layout made for a wider widget gave low card tiles under 120dp (the
128dp layout in a 115dp widget: 107 × 67dp), the case #216 set out to fix. The switch was also a jump: a 119dp tile was
119dp tall, a 120dp one 76dp.

## Options considered

1. **The layout's width picks the shape** (#216): right only where the launcher picks the layout for the widget's real
   width.
2. **Two stacked sizers in one layout** (chosen): the taller one gives the height, so no code picks a shape.

## Decision

In `app/src/main/res/layout/widget_tile.xml` the sizer is a `FrameLayout` of two `ImageView`s, each as wide as the cell
with `adjustViewBounds`: the card-ratio picture, and the square one with `maxHeight` 120dp. The `FrameLayout` is as tall
as the taller. The face stays aligned to the sizer's top and bottom, outside it. `WIDGET_SIZES` is 110dp (one column) and
240dp (two columns).

`minResizeHeight` stays 110dp (the owner's choice, 2026-12-16; below).

## Why

- A `RemoteViews` layout can't compute, but a `FrameLayout` already takes the larger of its children's heights and an
  `ImageView` the smaller of its scaled height and `maxHeight`. Together they give max(min(width, 120dp), width ÷ the
  card's ratio) at the width the launcher really gives.
- The height has no jump: at 120dp the square is 120dp tall, and at 190.3dp the card is.
- `CardWidgetRenderTest` measures it on the real RemoteViews, for both layouts at every width of its sweep.

## Consequences

- Tiles 120 to 190dp wide are taller than before (a 152dp tile: 120dp, was 96dp), so fewer rows fit in the same widget.
- A 120dp tile needs a widget 128dp high. A one-column widget about 128 to 170dp wide, resized to the 110dp minimum,
  now cuts the bottom of its tile; its card tile fitted before. The owner kept 110dp over raising it to 128dp:
  the widget can be made taller, and the narrowest one can still be as low as before. `CardWidgetInfoTest` checks only
  that a tile fits at the 110dp minimum width, as its test's name says; `WidgetLayoutTest` pins the 128dp.
- The 120dp is written twice: `maxHeight` in the layout, which the home screen uses, and `SQUARE_TILES_UP_TO` in
  `app/src/main/java/com/bdaniel/loyscan/widget/WidgetLayout.kt`, behind `widgetTileSize`. The render test guards the
  first (at a phone's density, a 121dp cap fails it), `WidgetLayoutTest` the second.
- The columns can still be another width's, where a launcher shows a layout made for it.
- Not checked on a device yet, nor before Android 12, where the render test doesn't run.
