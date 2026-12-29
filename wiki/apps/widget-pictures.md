# Widget pictures

How the [[card-widget]] turns store logos (#181) and front photos (#185) into bitmaps: `WidgetPictures`
(`app/src/main/java/app/bdaniel/loyscan/widget/WidgetPictures.kt`) decodes the one picture each tile draws, no larger than
the tile needs, and scales all of them down alike when together they would take more than 4 MB.

## Which picture

`WidgetPictures.forTiles(tiles)` gives, by file name, each tile's photo, else its store's logo. The logo of a tile
showing its photo is not read: it would take budget from the pictures that are drawn (review of PR #241). A photo whose
header reads but whose pixels don't is found when decoded, remembered as unreadable, and its tile's logo is read instead.
A missing file, a file that isn't a picture, or an invalid name is left out, so the tile falls back.

## Size

The boxes are worked out from a 216dp-wide card-ratio tile (`LOGO_BOX_TILE_WIDTH` in
`app/src/main/java/app/bdaniel/loyscan/widget/WidgetLayout.kt`), in pixels at the screen's density. One bitmap serves every
layout.

- **A photo** is cut around its middle to the photo box's shape and scaled down, never up, to it: 216 × 136.2dp
  (`widgetPhotoBox`), 594 × 374px at 2.75. The cut matters because a photo kept whole ("use whole photo", [[card-photos]])
  can have any shape, and a tall one fitted whole could have been twice the tile's pixels; the tile crops it anyway.
- **A logo** is fitted whole, scaled down and never up, to the box less the 8dp margins: 200 × 120.2dp
  (`widgetLogoBox`). It is drawn with its store's treatment (#240, [[store-logo]]) on the tile's own colour, which
  Recolour compares with and the Outline's colour follows. An outlined logo is decoded at its size ÷ 1.08, so with its
  ring it still fits the box and the budget.
- **A known limit:** a tile fills its cell (#216), so in a one-column widget near 240dp a logo is drawn up to 7% larger
  than decoded, and in a two-column widget wider than about 445dp (a tablet) pictures get softer still (review of
  PR #241).

## Memory budget

When the pictures shown together would take more than `WIDGET_LOGO_BUDGET_BYTES` (4 MB, ARGB), all are scaled down alike
(`widgetLogoScale`). At 2.75 density a full photo is about 0.89 MB and a full logo up to about 0.73 MB, so from about five
photo tiles the pictures come out softer; the owner kept the shared 4 MB for safety over sharpness (2026-11-26).

**Why a budget:** Android refuses a widget update whose bitmaps exceed 1.5 × the screen's pixels × 4 bytes (about 15 MB
on a 1080 × 2400 phone). The platform's RemoteViews keeps one copy per `Bitmap` object for all the responsive sizes and
collection items, which is why one object per picture is reused (read in the platform and glance-appwidget 1.2.0 sources,
2026-11-24; not measured).

## Reuse between redraws

`WidgetPictures` is an app `@Singleton`
(`app/src/main/java/app/bdaniel/loyscan/widget/glance/WidgetPicturesModule.kt`), so a redraw doesn't decode again. It keeps
only the bitmaps it last handed out, so it never holds more than the budget (review of PR #205: it first kept every
full-size decode for the process's life). A picture is decoded again only when the size it is drawn for or how it is drawn
changes; the brand colour counts only where it changes the drawing, for Recolour and the Outline's colour (review of
PR #247). A picture's file name is never reused, so a kept bitmap is never stale.

## Tests

`widget/WidgetPicturesTest`: real PNGs in a `TemporaryFolder`, with `@GraphicsMode(NATIVE)`. Expected sizes are worked out
by hand (three logos over the budget: √(2/3) of 200 = 163px). Three are less obvious:

- Reuse compares the size a bitmap was drawn *for*, not the bitmap's own, which an outline's ring makes larger
  (`anOutlinedLogo_isReused_andDrawnAgainOnlyWhenItsOutlineColourChanges`).
- `aStoresLogo_isDecodedOnce_forAllItsCards_andLaterCalls` deletes the file between calls, which also shows the stream was
  closed (#88).
- A PNG cut after its header stands for a photo whose size reads but whose pixels don't.

## Not checked on a device

The owner looked at logo tiles on an Android 15 phone and an Android 14 handheld on 2026-11-24. Not seen on a device: photo
tiles (how a photo looks cropped on a square tile, how soft many look under the shared budget), and a widget with many
stores' logos.
