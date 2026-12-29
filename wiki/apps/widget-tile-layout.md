# Widget tile layout

How the [[card-widget]] lays out its tiles: one column below 240dp of widget width and two from 240dp; a tile is square
up to 120dp of width, then 120dp tall, then at the card's ratio from about 190dp. The tile's shape comes from its real
width, whatever layout the launcher shows; only the columns come from the layout. Why:
[[2026-11-25-widget-tile-height-from-its-real-width]] (#216) and [[2026-12-16-widget-tile-shape-from-its-real-width]]
(#236).

Code: `app/src/main/java/app/bdaniel/loyscan/widget/WidgetLayout.kt`, `app/src/main/res/layout/widget_tile.xml`, and the
grid in `CardWidgetContent` (`app/src/main/java/app/bdaniel/loyscan/widget/CardWidgetContent.kt`).

## Columns

The widget is laid out for two sizes (`SizeMode.Responsive(WIDGET_SIZES)`), 110 and 240dp wide and each 40dp high, so the
width alone decides. From Android 12 the home screen picks the widest that fits the widget's real width.

- **Not `SizeMode.Exact`**, which lays out the sizes the launcher reports. On a phone with Nova launcher (2026-11-12) it
  reported 131×432dp and a landscape 263dp-wide size for a widget about 131×386dp; none fit, Android showed the
  smallest, the landscape layout, and its fixed-width tile was cut to half.
- **A launcher can still show a layout made for another width:** the Android 12L launcher on a tablet kept a 410dp
  layout after the widget was resized to ~215dp (2026-11-12). Tiles fill their cells and take their real width's shape,
  so nothing is cut or stretched, but such a widget can show two columns where one fits.

## Tile shape

Each tile is `widget_tile.xml`, a `RelativeLayout` embedded with Glance's `AndroidRemoteViews`, since Glance has no
`aspectRatio` and its `Image` doesn't set `adjustViewBounds`. Its sizer stacks two transparent `ImageView`s as wide as
the cell with `adjustViewBounds`: one at the card's ratio (`res/drawable/widget_tile_card.xml`), one square and at most
120dp tall (`widget_tile_square.xml`). The sizer is as tall as the taller. The face, which Glance fills
(`containerViewId`), is aligned to the sizer's top and bottom, so a logo or photo can't make the tile taller.

`widgetTileSize` computes the same size in code, for the tests and `widgetHeightForOneTile`; the 120dp is written in both
places.

## Corners and spacing

- **Spacing:** the widget's edge and the gap between tiles are both 4dp (`WIDGET_SPACING`, #182). Glance has no grid
  spacing, so 2dp pads the grid and 2dp each tile (`WIDGET_HALF_SPACING`).
- **Corners:** from Android 12 the widget rounds its own background with `WIDGET_CORNER_RADIUS` (12dp,
  `app/src/main/java/app/bdaniel/loyscan/ui/theme/Shapes.kt`), and a tile's corners are that less the 4dp edge, 8dp,
  so they nest concentrically (#182). Before Android 12 both are square: Glance's `cornerRadius` does nothing there.
- **Why the widget rounds its background itself:** the launcher otherwise rounds it with a radius the app can't read.
  Launcher3 skips its own rounding when the background view already clips to its outline, and Nova did the same on the
  phone below; a launcher that forces its own radius would still show unnested corners.
- **Why a fixed 12dp, not the platform's radius:** on an Android 15 phone with Nova (2026-11-24)
  `system_app_widget_background_radius` was 28dp while Nova drew the background at about 22dp, so tiles derived from
  the platform value didn't match it. Rounding the background with that 28dp did match, but made the small tiles look
  like pills.

## Resizing

`minResizeHeight` is 110dp (`app/src/main/res/xml/card_widget_info.xml`): one square tile and its edges at the 110dp
minimum width. Android has no per-width minimum, so a one-column widget from 128 to 198dp wide, whose tile is 120dp tall and
needs 128dp, cuts its tile when resized to 110dp; the owner kept 110dp ([[2026-12-16-widget-tile-shape-from-its-real-width]]).

A launcher makes a widget a whole number of its own cells, so a widget can't be narrower than one cell. On the Android 14
handheld one cell is 160dp, so its tiles are never square.

## Seen on devices

- **2026-11-12 (#108):** one column at ~131dp and two at ~278dp, tiles uncut.
- **2026-11-24 (#182):** the 12dp background, 8dp tiles and 4dp spacing looked right on an Android 15 phone with Nova and an
  Android 14 handheld.
- **2026-11-25 (#216),** from `uiautomator dump`: Nova on the Android 15 phone at 82dp wide (it allows less than
  `minResizeWidth`; Android showed the 110dp layout) drew square 74.9dp tiles, one column at 131 and 180dp, two at 278dp;
  the Android 14 handheld was checked at its narrowest, 160dp, and an Android 11 emulator (Launcher3, the
  pre-Android-12 grid through a `RemoteViewsService`) at its narrowest, 130dp. No tile was taller than wide, and on the Nova
  phone a tapped tile still opened its card.

**Not checked on a device:** #236's shape, 120dp tall from 120 to 190dp of width (in the 2026-11-25 check those were
still card-shaped); two columns of square tiles (240–252dp), which the render tests cover; square tiles before Android 12.

## Tests

- `widget/CardWidgetRenderTest` — the tiles as a home screen lays them out: the real RemoteViews for a layout width,
  inflated at a real width that may differ from it (`widget/WidgetRender.kt`, [[tdd]]), each tile's size read from its
  view. Android 12+ only. Which widths it sweeps, and which change makes each test fail:
  [[2026-12-01-faster-widget-render-test]]. One of its four tiles is a photo tile with a tall bitmap, so a photo that
  made its tile taller would fail it. It draws what it measured into `app/build/outputs/widget-renders/`.
- `widget/WidgetLayoutTest` — columns, tile size, corner radii and the logo and photo boxes against values worked out by
  hand; for every width from 110 to 480dp, the layout a launcher picks has that width's columns.
- `widget/CardWidgetInfoTest` — `minResizeHeight` fits one tile at `minResizeWidth`, read from the provider XML.
- `widget/glance/CardWidgetTest` pins `sizeMode` to `SizeMode.Responsive(WIDGET_SIZES)`, which the render tests assume.
