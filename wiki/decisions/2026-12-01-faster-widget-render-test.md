# CardWidgetRenderTest renders fewer widths, through the platform's collection adapter

**Status:** Active (switch points and tests updated for #236, 2026-12-16) · **Date:** 2026-12-01 · **Issue:** #265

`widget/CardWidgetRenderTest` sweeps the widget's switch points and a 30dp grid instead of every 5th (and, at a
phone's density, every 3rd) width. It shares the suite's default Robolectric sandbox instead of pinning SDK 34.
`widget/WidgetRender.kt` applies the widget inside an `AppWidgetHostView`, so the platform's own collection adapter lays
out the tiles. In a full `testDebugUnitTest` run the class went from about 69 s ([[2026-12-01-no-parallel-test-forks]])
to about 16 s.

## Context

The class was the longest in the suite, and with no parallel forks one long class sets a floor under the test step
and under CI's `unit-tests` job, the one that sets CI's wall time ([[ci]]). #265 asked for under 25 s without weakening
any test: for each test, a change to the widget's code must still make it fail.

## Measurements

As of 2026-12-01, with four layouts. #236 renamed some of these tests and left two layouts.

Dev machine, 2026-12-01, class run alone (`./gradlew testDebugUnitTest --tests …CardWidgetRenderTest --rerun`),
JUnit XML times:

| Test | Before | After |
|---|---|---|
| `atAPhonesDensity_tilesAreSquareBelow120dp_andCardTilesFrom120dp` (runs first: carries the start-up) | 20.7 s (124 widths) | 14.7–15.8 s (28 widths) |
| `aLauncherPickingTheLayoutForTheWidgetsWidth_showsSquareTilesBelow120dp_andCardTilesFrom120dp` | 18.8 s (75 widths) | 1.6 s (22 widths) |
| `anyLayoutShownAtAnyWidth_neverDrawsATileTallerThanItIsWide` | 18.7 s (4 layouts × 75 widths) | 7.5–7.9 s (4 × 22) |
| the six fixed-width tests | 0.07–0.25 s each | 0.08–0.44 s each |
| **class, alone** | 58–66 s | 26–27 s |
| **class, inside a full suite run** (two runs) | about 69 s | 15.7–16.3 s |

- **The SDK 34 sandbox:** an empty `@Config(sdk = [34])` NATIVE-graphics class takes 4.6 s alone. Every other NATIVE
  class runs on the default SDK, so SDK 34 was a second sandbox only this class used.
- **Fixed cost:** one 2-render test run alone takes about 11 s: the sandbox, Robolectric's native graphics runtime,
  the app's `onCreate` (Hilt), the first Glance compose, and Kover instrumenting each class as it loads. In a suite run
  other classes have paid most of it, which is why the in-suite figure is the one #265's 25 s is measured against
  (the owner's choice, 2026-12-01).
- **Where a render goes:** a JFR profile of the any-layout sweep had about 82% of the test thread in `GridView` laying out
  its items, each `getView` inflating a tile's RemoteViews. A render (`WidgetRender.show`) costs about 40–60 ms at 1x.
  Saving a PNG costs about 50 ms, and reading the tiles' bounds almost nothing.

## Options considered

- **Keep each `WidgetRender`'s inflated views per layout and re-measure them at each width.** Its tiles matched fresh
  renders at all 600 (layout, width, height) points tried, but it saved only about 20%: `AbsListView.onSizeChanged`
  marks the grid's data changed, so a new width rebinds every tile anyway (as a resize does on a device). It would add
  a trap (a `RenderedWidget` read after its views were re-measured at another width), so not taken.
- **Every width, faster renders:** nothing found that makes one render much cheaper without leaving the real views.
- **Fewer widths, chosen at the switch points** (taken).

## Decision

- `WidgetRender` applies the RemoteViews inside an `AppWidgetHostView`. The platform sets the grid's collection adapter
  only there (`SetRemoteCollectionItemListAdapterAction`; under the `FrameLayout` used before it logged "setRemoteAdapter
  can only be used for AppWidgets" and left the adapter `null`, so the harness built one by reflection). It was a
  correctness fix more than a speed-up: the tiles now come from the platform's `RemoteCollectionItemsAdapter`. It also
  needs one measure and layout pass instead of two. `WidgetRender` checks for Android 12+, since the class no longer
  pins an SDK.
- The sweeps show `CardWidgetRenderTest`'s `SWEEP`, plus `PHONE_ROUNDING_WIDTHS` at 2.75. `SWEEP` is both sides of each
  switch point (127/128, 239/240, 251/252, and since #236 198/199 and 392/393), 110, 160, 300 and 480, and every 30dp
  from 110. `PHONE_ROUNDING_WIDTHS` is 126–129, 238–241 and 250–253, and since #236 197–200 and 391–394. The old step-5 sweep didn't contain 128, 239 or 251.
- PNGs are drawn from the 1x sweep only: both sweeps wrote the same file names, so which picture survived depended on
  the test order.

## Why

- Between two switch points a tile's width is linear in the widget's width, and so is its height (#236), so a
  wrong size shows anywhere in a band and a wrong shape or switch shows at the switch point. The sampled widths cover
  every band and both sides of every switch.
- Each test still fails when what it covers breaks (one change at a time to production code, the whole class run each
  time; the rows marked #236 on 2026-12-16, the others on 2026-12-01):

| Test | Change that makes it fail |
|---|---|
| `aLayoutShownInAWidgetOfItsOwnWidth_hasCardTilesFillingTheirCells_inOneColumn` | the grid's padding `WIDGET_HALF_SPACING` → `WIDGET_SPACING` in `CardWidgetContent` |
| `aLayoutShownInAWidgetOfItsOwnWidth_hasCardTilesFillingTheirCells_inTwoColumns` | the card-ratio picture removed from `widget_tile.xml` (#236) |
| `aLayoutShownInANarrowerWidget_fillsTheRealWidth` | the tile's `Box` given the layout's tile width (`width(widgetTileSize(width).width + …)`) instead of `fillMaxWidth()` |
| `aLayoutShownInANarrowerWidget_getsItsHeightFromTheRealWidth` | the sizer's height set from the layout's width (`setViewLayoutHeight(R.id.widget_tile_sizer, widgetTileSize(LocalSize.current.width).height…)`), the bug #216 first shipped (#236) |
| `anyLayoutShownAtAnyWidth_shapesItsTilesByTheirRealWidth` | either picture removed from `widget_tile.xml` (#236) |
| `aTilesHeight_hasNoJump_whereItsShapeChanges` | the shape picked from the layout's width, as before #236 (119 → 75dp at 127/128dp) |
| `atAPhonesDensity_tilesAreShapedByTheirRealWidth` | the square picture's `maxHeight` 120dp → 121dp; it alone fails, since 1dp is within the 1x tests' tolerance (#236) |
| `anyLayoutShownAtAnyWidth_neverDrawsATileTallerThanItIsWide` | the sizer's height from the layout's width, as above (the 240dp layout at 110dp: 114dp tall, 50dp wide; again in #236) |
| `aLayoutMadeForAnotherWidth_givesTheRealWidthsShape` | either picture removed from `widget_tile.xml` (#236) |
| `theNarrowestWidget_atItsLowestHeight_showsOneWholeSquareTile` | the grid's vertical padding 2dp → 6dp: only its last assertion fails (bottom 110dp, at most 107) |

- A tile height set on the tile's `Box` or on the `AndroidRemoteViews` modifier changed nothing measured: the tile's
  height comes from the sizer pictures in `res/layout/widget_tile.xml` ([[widget-tile-layout]]), so the mutation that matters
  is the sizer's.

## Consequences

- The switch-point literals in `PNG_WIDTHS` move with `TWO_COLUMNS_FROM` and the square picture's `maxHeight` in
  `widget_tile.xml`; they are not derived from them, so a moved switch point still fails at the old widths first.
- A wrong size that shows only between two sampled widths of a band, and not at its ends, is no longer caught. Nothing
  in the layout code makes a tile's size depend on the width other than linearly between two switch points.
- Revisit if a new switch point is added (a third column, another shape).
